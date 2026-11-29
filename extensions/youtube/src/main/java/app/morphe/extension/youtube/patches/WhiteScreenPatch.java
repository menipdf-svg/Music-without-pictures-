package app.morphe.extension.youtube.patches;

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
import android.view.ViewParent;
import android.widget.ImageView;

import androidx.annotation.Nullable;

import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

import app.morphe.extension.shared.Logger;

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
     * A white 16:9 PNG with a play icon in the middle, stored in this repository.
     * Thumbnails reach the screen through paths the decode hooks do not see, so every image URL is changed to this one.
     */
    private static final String WHITE_IMAGE_URL =
            "https://raw.githubusercontent.com/menipdf-svg/Music-without-pictures-/main/assets/white-screen/placeholder.png";

    /**
     * The play icon on a white background (96x96 PNG), drawn in the middle of a video.
     */
    private static final String ICON_BASE64 =
            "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";

    @Nullable
    private static Bitmap iconBitmap;

    @Nullable
    private static synchronized Bitmap getIconBitmap() {
        if (iconBitmap == null) {
            try {
                byte[] bytes = Base64.decode(ICON_BASE64, Base64.DEFAULT);
                iconBitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
            } catch (Exception ex) {
                Logger.printException(() -> "Could not decode the play icon", ex);
            }
        }
        return iconBitmap;
    }

    /**
     * White background with the play icon in the middle, for the video area.
     */
    private static final class PlaceholderDrawable extends Drawable {
        private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
        private final Rect iconBounds = new Rect();

        @Override
        public void draw(Canvas canvas) {
            Rect bounds = getBounds();
            canvas.drawColor(Color.WHITE);

            Bitmap icon = getIconBitmap();
            if (icon == null || bounds.isEmpty()) return;

            int size = Math.max(1, Math.min(bounds.width(), bounds.height()) / 4);
            int left = bounds.centerX() - size / 2;
            int top = bounds.centerY() - size / 2;
            iconBounds.set(left, top, left + size, top + size);
            canvas.drawBitmap(icon, null, iconBounds, paint);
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
     * Injection point. Called off the main thread and by multiple threads at the same time.
     *
     * @param originalURL Every image URL the app loads.
     */
    public static String overrideImageURL(String originalURL) {
        if (!WHITE_SCREEN_ENABLED || originalURL == null || originalURL.isEmpty()) {
            return originalURL;
        }

        return WHITE_IMAGE_URL;
    }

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

            Logger.printDebug(() -> "Covered video view: " + videoView.getClass().getName());
        } catch (Exception ex) {
            Logger.printException(() -> "onVideoViewCreated failure", ex);
        }
    }

    /**
     * The parent of a video view is the player area. A white background there
     * also hides the black bars around a video that does not fill the player.
     */
    private static void whitenParent(View videoView) {
        try {
            ViewParent parent = videoView.getParent();
            if (!(parent instanceof View parentView) || parentView.getId() == android.R.id.content) {
                return;
            }

            Drawable background = parentView.getBackground();
            if (background instanceof ColorDrawable colorDrawable
                    && colorDrawable.getColor() == Color.WHITE) {
                return;
            }

            parentView.setBackgroundColor(Color.WHITE);
        } catch (Exception ex) {
            Logger.printException(() -> "whitenParent failure", ex);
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
}
