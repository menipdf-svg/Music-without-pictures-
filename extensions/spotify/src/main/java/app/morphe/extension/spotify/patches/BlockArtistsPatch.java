package app.morphe.extension.spotify.patches;

import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSession;
import android.os.Handler;
import android.os.Looper;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Skips songs by blocked artists (or by artists that are not on the allowed list).
 * <p>
 * Spotify reports every new song to the system with {@link MediaSession#setMetadata(MediaMetadata)}.
 * The patch redirects that call here, and when the artist is not allowed the song is skipped
 * through the same media session, as if the next button had been pressed.
 * The first moments of a blocked song may be heard before it is skipped.
 */
@SuppressWarnings("unused")
public final class BlockArtistsPatch {

    /**
     * Changed by the patch to the list the user entered.
     */
    private static String getBlockedArtists() {
        return "";
    }

    /**
     * Changed by the patch to the list the user entered.
     */
    private static String getAllowedArtists() {
        return "";
    }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static volatile List<String> blocked;
    private static volatile List<String> allowed;

    private static String lastKey = "";
    private static long lastKeyTime;
    private static long burstStart;
    private static int burstSkips;

    /**
     * Injection point. Replaces {@link MediaSession#setMetadata(MediaMetadata)}.
     */
    public static void setMetadata(MediaSession session, MediaMetadata metadata) {
        session.setMetadata(metadata);

        try {
            if (metadata != null && shouldSkip(metadata)) skip(session);
        } catch (Throwable ignored) {
            // The song just keeps playing.
        }
    }

    private static boolean shouldSkip(MediaMetadata metadata) {
        if (blocked == null) {
            blocked = parseList(getBlockedArtists());
            allowed = parseList(getAllowedArtists());
        }
        if (blocked.isEmpty() && allowed.isEmpty()) return false;

        String artist = metadata.getString(MediaMetadata.METADATA_KEY_ARTIST);
        String albumArtist = metadata.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST);
        String title = metadata.getString(MediaMetadata.METADATA_KEY_TITLE);

        // Without an artist there is nothing to decide on (ads, loading).
        String artists = normalize((artist == null ? "" : artist) + " , " + (albumArtist == null ? "" : albumArtist));
        if (artists.trim().isEmpty()) return false;

        boolean skip = false;
        for (String name : blocked) {
            if (contains(artists, name)) {
                skip = true;
                break;
            }
        }
        if (!skip && !allowed.isEmpty()) {
            skip = true;
            for (String name : allowed) {
                if (contains(artists, name)) {
                    skip = false;
                    break;
                }
            }
        }
        if (!skip) return false;

        // The same song is reported more than once.
        long now = System.currentTimeMillis();
        String key = artists + "|" + title;
        if (key.equals(lastKey) && now - lastKeyTime < 3000) return false;
        lastKey = key;
        lastKeyTime = now;

        // If every song is blocked, stop after a few skips in a row instead of looping.
        if (now - burstStart > 15000) {
            burstStart = now;
            burstSkips = 0;
        }
        return ++burstSkips <= 8;
    }

    private static void skip(MediaSession session) {
        final MediaController.TransportControls controls = session.getController().getTransportControls();
        MAIN.post(() -> {
            try {
                controls.skipToNext();
            } catch (Throwable ignored) {
            }
        });
    }

    private static List<String> parseList(String text) {
        List<String> result = new ArrayList<>();
        if (text == null) return result;
        for (String part : text.split("[,;|\\n\\r]+")) {
            String name = normalize(part).trim();
            if (!name.isEmpty()) result.add(name);
        }
        return result;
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

    /**
     * Whether the (normalized) artists contain the (normalized) name as whole words.
     */
    private static boolean contains(String artists, String name) {
        return artists.contains(" " + name + " ");
    }
}
