package app.morphe.extension.music.patches;

import android.app.Application;
import android.content.Context;
import android.media.AudioManager;
import android.os.SystemClock;
import android.view.KeyEvent;

import app.morphe.extension.music.settings.Settings;
import app.morphe.extension.shared.Utils;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Skips songs by blocked artists (or by artists that are not on the allowed list).
 * <p>
 * Two injection points:
 * {@link #prefetch(String)} is called early for every song the app is about to load, and finds out
 * the artist of the song (the channel name from the public YouTube oEmbed service) so that the answer
 * is ready in time. {@link #onVideoChanged(String)} is called when a song becomes the current one,
 * and skips it with the next button of the media session if the artist is not allowed.
 * If the artist can't be found (no network, unknown video), the song plays.
 */
@SuppressWarnings("unused")
public final class BlockArtistsPatch {

    private static volatile String blockedRaw;
    private static volatile String allowedRaw;
    private static volatile List<String> blocked = new ArrayList<>();
    private static volatile List<String> allowed = new ArrayList<>();

    /**
     * Video id to whether the song is not allowed. Only found answers are stored.
     */
    private static final Map<String, Boolean> verdicts = new ConcurrentHashMap<>();
    private static final Set<String> lookupsInFlight = ConcurrentHashMap.newKeySet();

    private static volatile String currentVideoId = "";
    private static long burstStart;
    private static int burstSkips;

    /**
     * The lists are read from the app settings every time, so a change takes effect at once.
     */
    private static boolean enabled() {
        if (!Settings.BLOCK_ARTISTS_ENABLED.get()) return false;

        String b = Settings.BLOCKED_ARTISTS.get();
        String a = Settings.ALLOWED_ARTISTS.get();
        if (!b.equals(blockedRaw) || !a.equals(allowedRaw)) {
            blocked = parseList(b);
            allowed = parseList(a);
            blockedRaw = b;
            allowedRaw = a;
            // Earlier answers were made with the old lists.
            verdicts.clear();
        }
        return !blocked.isEmpty() || !allowed.isEmpty();
    }

    /**
     * Injection point. Called with the id of every song the app is about to load.
     */
    public static void prefetch(String videoId) {
        try {
            if (videoId == null || videoId.isEmpty() || !enabled()) return;
            lookupAsync(videoId);
        } catch (Throwable ignored) {
        }
    }

    /**
     * Injection point. Called with the id of the song that is now the current one.
     */
    public static void onVideoChanged(String videoId) {
        try {
            if (videoId == null || videoId.isEmpty()) return;
            if (!enabled()) {
                debug("off or lists empty");
                return;
            }
            currentVideoId = videoId;

            Boolean verdict = verdicts.get(videoId);
            if (verdict != null) {
                if (verdict) skip(videoId);
                return;
            }
            lookupAsync(videoId);
        } catch (Throwable ignored) {
        }
    }

    /**
     * Temporary, for the test build: shows what the patch sees.
     */
    private static void debug(String message) {
        try {
            Utils.showToastShort("Block artists: " + message);
        } catch (Throwable ignored) {
        }
    }

    private static void lookupAsync(final String videoId) {
        if (verdicts.containsKey(videoId) || !lookupsInFlight.add(videoId)) return;

        Thread thread = new Thread(() -> {
            try {
                String text = fetchArtistText(videoId);
                if (text == null) {
                    debug("lookup failed");
                    return;
                }

                boolean notAllowed = isNotAllowed(text);
                debug((notAllowed ? "skip: " : "play: ") + text.trim());
                verdicts.put(videoId, notAllowed);

                // The song may have become the current one while it was looked up.
                if (notAllowed && videoId.equals(currentVideoId)) skip(videoId);
            } catch (Throwable ignored) {
            } finally {
                lookupsInFlight.remove(videoId);
            }
        }, "BlockArtists");
        thread.setDaemon(true);
        thread.start();
    }

    /**
     * The channel name and title of the video, which hold the artist.
     */
    private static String fetchArtistText(String videoId) throws Exception {
        String watchUrl = "https://www.youtube.com/watch?v=" + videoId;
        URL url = new URL("https://www.youtube.com/oembed?format=json&url=" + URLEncoder.encode(watchUrl, "UTF-8"));

        HttpURLConnection connection = (HttpURLConnection) url.openConnection();
        connection.setConnectTimeout(2500);
        connection.setReadTimeout(2500);
        try {
            if (connection.getResponseCode() != 200) return null;

            StringBuilder body = new StringBuilder();
            try (InputStream in = connection.getInputStream();
                 BufferedReader reader = new BufferedReader(new InputStreamReader(in, "UTF-8"))) {
                char[] buffer = new char[2048];
                int count;
                while ((count = reader.read(buffer)) > 0) body.append(buffer, 0, count);
            }

            JSONObject json = new JSONObject(body.toString());
            return normalize(json.optString("author_name", "") + " , " + json.optString("title", "")
                    + " , " + json.optString("author_url", ""));
        } finally {
            connection.disconnect();
        }
    }

    private static boolean isNotAllowed(String normalizedText) {
        for (String name : blocked) {
            if (normalizedText.contains(" " + name + " ")) return true;
        }
        if (!allowed.isEmpty()) {
            for (String name : allowed) {
                if (normalizedText.contains(" " + name + " ")) return false;
            }
            return true;
        }
        return false;
    }

    private static void skip(String videoId) {
        // If every song is blocked, stop after a few skips in a row instead of looping.
        synchronized (BlockArtistsPatch.class) {
            long now = System.currentTimeMillis();
            if (now - burstStart > 15000) {
                burstStart = now;
                burstSkips = 0;
            }
            if (++burstSkips > 8) return;
        }

        Context context = getContext();
        if (context == null) return;
        if (context.getSystemService(Context.AUDIO_SERVICE) instanceof AudioManager audioManager) {
            long now = SystemClock.uptimeMillis();
            audioManager.dispatchMediaKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_NEXT, 0));
            audioManager.dispatchMediaKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_NEXT, 0));
        }
    }

    private static Context getContext() {
        try {
            Class<?> activityThread = Class.forName("android.app.ActivityThread");
            Application application = (Application) activityThread.getMethod("currentApplication").invoke(null);
            return application;
        } catch (Throwable ex) {
            return null;
        }
    }

    /**
     * Channel link to the channel's display name, once it was looked up.
     */
    private static final Map<String, String> linkNames = new ConcurrentHashMap<>();
    private static final Set<String> linksInFlight = ConcurrentHashMap.newKeySet();
    private static final java.util.regex.Pattern CHANNEL_PATH =
            java.util.regex.Pattern.compile("youtube\\.com/(@[^/?#\\s]+|channel/[^/?#\\s]+)", java.util.regex.Pattern.CASE_INSENSITIVE);
    private static final java.util.regex.Pattern OG_TITLE =
            java.util.regex.Pattern.compile("<meta property=\"og:title\" content=\"([^\"]+)\"");

    private static List<String> parseList(String text) {
        List<String> result = new ArrayList<>();
        if (text == null) return result;
        for (String part : text.split("[,;|\\n\\r]+")) {
            java.util.regex.Matcher matcher = CHANNEL_PATH.matcher(part);
            if (matcher.find()) {
                // A channel link, e.g. https://music.youtube.com/@billieeilish
                String path = matcher.group(1);
                String handle = normalize(path.replace("channel/", "")).trim();
                if (!handle.isEmpty()) result.add(handle);
                String name = linkNames.get(path);
                if (name != null) {
                    String normalized = normalize(name).trim();
                    if (!normalized.isEmpty()) result.add(normalized);
                } else {
                    resolveLinkAsync(path);
                }
                continue;
            }
            String name = normalize(part).trim();
            if (!name.isEmpty()) result.add(name);
        }
        return result;
    }

    /**
     * Finds the display name of a channel link, so that songs can be matched by artist name.
     */
    private static void resolveLinkAsync(final String path) {
        if (!linksInFlight.add(path)) return;
        Thread thread = new Thread(() -> {
            try {
                URL url = new URL("https://www.youtube.com/" + path);
                HttpURLConnection connection = (HttpURLConnection) url.openConnection();
                connection.setConnectTimeout(4000);
                connection.setReadTimeout(4000);
                connection.setRequestProperty("Accept-Language", "en");
                try {
                    if (connection.getResponseCode() != 200) return;
                    StringBuilder body = new StringBuilder();
                    try (InputStream in = connection.getInputStream();
                         BufferedReader reader = new BufferedReader(new InputStreamReader(in, "UTF-8"))) {
                        char[] buffer = new char[4096];
                        int count;
                        while ((count = reader.read(buffer)) > 0 && body.length() < 400000) {
                            body.append(buffer, 0, count);
                        }
                    }
                    java.util.regex.Matcher matcher = OG_TITLE.matcher(body);
                    if (matcher.find()) {
                        String title = matcher.group(1).replace("&amp;", "&").replace("&#39;", "'").replace("&quot;", "\"");
                        linkNames.put(path, title);
                        // Read the lists again, now that the name is known.
                        blockedRaw = null;
                        allowedRaw = null;
                    }
                } finally {
                    connection.disconnect();
                }
            } catch (Throwable ignored) {
            } finally {
                linksInFlight.remove(path);
            }
        }, "BlockArtistsLink");
        thread.setDaemon(true);
        thread.start();
    }

    /**
     * Lower case, punctuation and separators turned into single spaces, so that
     * "Artist A, Artist B" and "artist a & artist b" can be searched by name.
     */
    private static String normalize(String text) {
        StringBuilder out = new StringBuilder(text.length() + 2);
        out.append(' ');
        boolean space = true;
        for (char c : text.toLowerCase(Locale.ROOT).toCharArray()) {
            if (Character.isLetterOrDigit(c)) {
                out.append(c);
                space = false;
            } else if (!space) {
                out.append(' ');
                space = true;
            }
        }
        if (!space) out.append(' ');
        return out.toString();
    }
}
