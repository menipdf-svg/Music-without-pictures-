package app.morphe.extension.applemusic.whitescreen;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.util.Base64;
import android.view.SurfaceView;
import android.view.TextureView;
import android.view.View;
import android.widget.ImageView;
import android.view.ViewParent;

import java.io.IOException;
import java.net.InetAddress;
import java.net.URL;
import java.net.URLConnection;
import java.net.UnknownHostException;

import androidx.annotation.Nullable;

import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;


/**
 * Shows a plain white background instead of every video and every image.
 * Audio and everything else keep working as usual.
 * <p>
 * Videos are drawn by a {@link SurfaceView} or a {@link TextureView}. The patch calls
 * {@link #onVideoViewCreated(View)} right after every one of them is constructed:
 * <ul>
 *   <li>A SurfaceView shows its video in a separate surface below the app window, so a white
 *       drawable in the view overlay (drawn in the window, over the hole the view punches) hides it.</li>
 *   <li>A TextureView draws its video as a layer of the window. Its layer paint gets a color filter
 *       that turns every pixel white.</li>
 *   <li>The parent of the video view (the player area) gets a white background,
 *       so the bars around a video that does not fill the player are white too.</li>
 * </ul>
 * Images are replaced by URL with a white image.
 */
@SuppressWarnings("unused")
public final class WhiteScreenPatch {

    /**
     * Always on. There is no setting for it.
     */
    private static final boolean WHITE_SCREEN_ENABLED = true;

    /**
     * A music note (256x256 PNG, transparent background), drawn in the middle of a video.
     */
    private static final int PLACEHOLDER_COLOR = 0xFF545454;

    private static final String ICON_BASE64 =
            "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";

    @Nullable
    private static Bitmap iconBitmap;

    @Nullable
    private static Bitmap lastScaledIcon;
    private static int lastScaledSize;

    /**
     * Shrinks the icon in steps of at most half, so the edges stay smooth and no pixels show.
     */
    private static synchronized Bitmap getScaledIcon(Bitmap icon, int size) {
        try {
            if (lastScaledIcon != null && lastScaledSize == size) return lastScaledIcon;

            Bitmap current = icon;
            while (current.getWidth() / 2 > size) {
                current = Bitmap.createScaledBitmap(current, current.getWidth() / 2, current.getHeight() / 2, true);
            }
            if (current.getWidth() != size) {
                current = Bitmap.createScaledBitmap(current, size, size, true);
            }
            lastScaledIcon = current;
            lastScaledSize = size;
            return current;
        } catch (Throwable ex) {
            return icon;
        }
    }

    @Nullable
    private static synchronized Bitmap getIconBitmap() {
        if (iconBitmap == null) {
            try {
                byte[] bytes = Base64.decode(ICON_BASE64, Base64.DEFAULT);
                iconBitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
            } catch (Exception ex) {
                
            }
        }
        return iconBitmap;
    }

    /**
     * White background with the play icon in the middle, for the video area.
     */
    private static final class PlaceholderDrawable extends Drawable {
        private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        private final Rect iconBounds = new Rect();

        @Override
        public void draw(Canvas canvas) {
            Rect bounds = getBounds();
            canvas.drawColor(PLACEHOLDER_COLOR);

            Bitmap icon = getIconBitmap();
            if (icon == null || bounds.isEmpty()) return;

            int size = Math.max(1, Math.min(bounds.width(), bounds.height()) / 3);
            int left = bounds.centerX() - size / 2;
            int top = bounds.centerY() - size / 2;
            iconBounds.set(left, top, left + size, top + size);
            Bitmap scaled = getScaledIcon(icon, size);
            canvas.drawBitmap(scaled, null, iconBounds, paint);
        }

        @Override
        public void setAlpha(int alpha) {
        }

        @Override
        public void setColorFilter(@Nullable ColorFilter colorFilter) {
        }

        @Override
        public int getOpacity() {
            return PixelFormat.OPAQUE;
        }
    }

    /**
     * Turns every color white and keeps the alpha.
     */
    private static final ColorMatrixColorFilter WHITE_COLOR_FILTER = new ColorMatrixColorFilter(new float[]{
            0, 0, 0, 0, 255,
            0, 0, 0, 0, 255,
            0, 0, 0, 0, 255,
            0, 0, 0, 1, 0,
    });

    /**
     * Video views that already got the white cover.
     */
    private static final Set<View> coveredVideoViews =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));


    /**
     * Injection point. Called right after a {@link SurfaceView} or a {@link TextureView}
     * constructor returns, for every instance of any class.
     */
    public static void onVideoViewCreated(@Nullable View videoView) {
        if (!WHITE_SCREEN_ENABLED || videoView == null) {
            return;
        }

        try {
            if (!coveredVideoViews.add(videoView)) {
                return;
            }

            final Drawable whiteCover;
            if (videoView instanceof TextureView textureView) {
                // A TextureView does not draw its overlay, but it draws its layer with this paint.
                Paint whitePaint = new Paint();
                whitePaint.setColorFilter(WHITE_COLOR_FILTER);
                textureView.setLayerPaint(whitePaint);
                whiteCover = null;
            } else {
                whiteCover = new PlaceholderDrawable();
                whiteCover.setBounds(0, 0, Math.max(0, videoView.getWidth()), Math.max(0, videoView.getHeight()));
                videoView.getOverlay().add(whiteCover);
            }

            videoView.addOnLayoutChangeListener((view, left, top, right, bottom,
                                                 oldLeft, oldTop, oldRight, oldBottom) -> {
                if (whiteCover != null) {
                    whiteCover.setBounds(0, 0, right - left, bottom - top);
                }
                whitenParent(view);
            });

            videoView.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                @Override
                public void onViewAttachedToWindow(View view) {
                    whitenParent(view);
                }

                @Override
                public void onViewDetachedFromWindow(View view) {
                }
            });

            if (videoView.isAttachedToWindow()) {
                whitenParent(videoView);
            }

            
        } catch (Exception ex) {
            
        }
    }

    /**
     * The parent of a video view is the player area. A white background there
     * also hides the black bars around a video that does not fill the player.
     */
    private static void whitenParent(View videoView) {
        try {
            // Only the square player area. Other containers stay as they are.
            ViewParent parent = videoView.getParent();
            if (!(parent instanceof View parentView)) return;

            int width = parentView.getWidth();
            int height = parentView.getHeight();
            if (width < 600 || height < width * 0.7f || height > width * 1.3f) return;

            Drawable background = parentView.getBackground();
            if (background instanceof ColorDrawable colorDrawable
                    && colorDrawable.getColor() == PLACEHOLDER_COLOR) {
                return;
            }

            parentView.setBackgroundColor(PLACEHOLDER_COLOR);
        } catch (Exception ex) {
            
        }
    }

    /**
     * Injection point. Replaces {@link SurfaceView#setZOrderMediaOverlay(boolean)}.
     * A SurfaceView above the window cannot be covered, so it always stays below it.
     */
    public static void setZOrderMediaOverlay(SurfaceView surfaceView, boolean isMediaOverlay) {
        surfaceView.setZOrderMediaOverlay(!WHITE_SCREEN_ENABLED && isMediaOverlay);
    }

    /**
     * Injection point. Replaces {@link SurfaceView#setZOrderOnTop(boolean)}.
     * A SurfaceView above the window cannot be covered, so it always stays below it.
     */
    public static void setZOrderOnTop(SurfaceView surfaceView, boolean onTop) {
        surfaceView.setZOrderOnTop(!WHITE_SCREEN_ENABLED && onTop);
    }

    /**
     * Images smaller than this (in pixels) are icons and stay as they are.
     */
    private static final int MIN_IMAGE_SIZE = 100;

    /**
     * Injection point. Replaces {@link ImageView#setImageDrawable(Drawable)}.
     * Large pictures (covers, thumbnails, artist photos) show the placeholder, small icons stay.
     */
    public static void setImageDrawable(ImageView imageView, @Nullable Drawable drawable) {
        if (WHITE_SCREEN_ENABLED && drawable != null && drawable instanceof BitmapDrawable
                && drawable.getIntrinsicWidth() >= MIN_IMAGE_SIZE
                && drawable.getIntrinsicHeight() >= MIN_IMAGE_SIZE) {
            drawable = new PlaceholderDrawable();
        }
        imageView.setImageDrawable(drawable);
    }

    /**
     * Injection point. Replaces {@link ImageView#setImageBitmap(Bitmap)}.
     */
    public static void setImageBitmap(ImageView imageView, @Nullable Bitmap bitmap) {
        if (WHITE_SCREEN_ENABLED && bitmap != null
                && bitmap.getWidth() >= MIN_IMAGE_SIZE && bitmap.getHeight() >= MIN_IMAGE_SIZE) {
            imageView.setImageDrawable(new PlaceholderDrawable());
            return;
        }
        imageView.setImageBitmap(bitmap);
    }

    /**
     * Injection point. Called with every bitmap the app decodes (covers, thumbnails, photos).
     * Large ones become a small placeholder of the same shape, so the pictures never show.
     */
    @Nullable
    public static Bitmap replaceBitmap(@Nullable Bitmap bitmap) {
        try {
            if (!WHITE_SCREEN_ENABLED || bitmap == null) return bitmap;
            int width = bitmap.getWidth();
            int height = bitmap.getHeight();
            // Icons and thin backgrounds stay, only picture-shaped bitmaps are replaced.
            if (width < 48 || height < 48) return bitmap;
            float ratio = (float) Math.max(width, height) / Math.min(width, height);
            if (ratio > 2.2f) return bitmap;

            float scale = 360f / Math.max(width, height);
            int newWidth = Math.max(1, Math.round(width * scale));
            int newHeight = Math.max(1, Math.round(height * scale));

            Bitmap result = Bitmap.createBitmap(newWidth, newHeight, Bitmap.Config.RGB_565);
            Canvas canvas = new Canvas(result);
            PlaceholderDrawable drawable = new PlaceholderDrawable();
            drawable.setBounds(0, 0, newWidth, newHeight);
            drawable.draw(canvas);
            return result;
        } catch (Throwable ex) {
            return bitmap;
        }
    }

    /**
     * Injection point. Called with every drawable decoded by ImageDecoder.
     */
    @Nullable
    public static Drawable replaceDrawable(@Nullable Drawable drawable) {
        try {
            if (!WHITE_SCREEN_ENABLED || !(drawable instanceof BitmapDrawable bitmapDrawable)) return drawable;
            Bitmap replaced = replaceBitmap(bitmapDrawable.getBitmap());
            if (replaced == bitmapDrawable.getBitmap()) return drawable;
            return new BitmapDrawable(null, replaced);
        } catch (Throwable ex) {
            return drawable;
        }
    }

    /**
     * Servers the pictures are loaded from. A request to them fails like a server that cannot be reached.
     */
    private static boolean isImageHost(@Nullable String host) {
        if (host == null) return false;
        String lower = host.toLowerCase(java.util.Locale.ROOT);
        // Only the picture servers (is1-ssl, is2-ssl, isq11, a1 ...). s.mzstatic.com (playback
        // certificates) and apps.mzstatic.com (consent pages) must keep working.
        return lower.matches("(is[a-z0-9]*(-ssl)?|a[0-9]+)\\.mzstatic\\.com");
    }

    /**
     * Injection point. Replaces {@link InetAddress#getAllByName(String)}.
     */
    public static InetAddress[] getAllByName(String host) throws UnknownHostException {
        if (WHITE_SCREEN_ENABLED && isImageHost(host)) {
            throw new UnknownHostException("Unable to resolve host \"" + host + "\"");
        }
        return InetAddress.getAllByName(host);
    }

    /**
     * Injection point. Replaces {@link URL#openConnection()}.
     */
    public static URLConnection openConnection(URL url) throws IOException {
        if (WHITE_SCREEN_ENABLED && isImageHost(url.getHost())) {
            throw new UnknownHostException("Unable to resolve host \"" + url.getHost() + "\"");
        }
        return url.openConnection();
    }
}
