package com.limelight.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.util.LruCache;
import android.view.View;

/**
 * Renders the Velvet Local Cursor directly on top of the StreamView inside streamViewport,
 * tracking exact StreamView layout, portrait keyboard resize, and StreamZoomController transforms.
 */
public class LocalCursorView extends View {
    private static final int MAX_CURSOR_DIM = 96;
    private static final int SHAPE_CACHE_CAPACITY = 32;

    private static final class CachedCursor {
        final Bitmap bitmap;
        final int hotspotX;
        final int hotspotY;

        CachedCursor(Bitmap bitmap, int hotspotX, int hotspotY) {
            this.bitmap = bitmap;
            this.hotspotX = hotspotX;
            this.hotspotY = hotspotY;
        }
    }

    private final Paint bitmapPaint;
    private final Paint fallbackFillPaint;
    private final Paint fallbackStrokePaint;
    private final Paint fallbackShadowPaint;
    private final Path fallbackArrowPath;
    private final RectF dstRect = new RectF();
    private final LruCache<Integer, CachedCursor> shapeCache = new LruCache<>(SHAPE_CACHE_CAPACITY);
    private final float density;

    private View streamView;
    private int videoWidth = 1280;
    private int videoHeight = 720;

    private double normX = 0.5;
    private double normY = 0.5;
    private boolean localCursorEnabled = false;
    private boolean hostCursorVisible = true;
    private CachedCursor currentCursor = null;

    public LocalCursorView(Context context) {
        this(context, null, 0);
    }

    public LocalCursorView(Context context, AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public LocalCursorView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);

        this.density = getResources().getDisplayMetrics().density;

        setClickable(false);
        setFocusable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);

        bitmapPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);

        fallbackFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        fallbackFillPaint.setStyle(Paint.Style.FILL);
        fallbackFillPaint.setColor(Color.WHITE);

        fallbackStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        fallbackStrokePaint.setStyle(Paint.Style.STROKE);
        fallbackStrokePaint.setStrokeWidth(Math.max(1.5f, 1.25f * density));
        fallbackStrokePaint.setStrokeJoin(Paint.Join.ROUND);
        fallbackStrokePaint.setColor(Color.argb(235, 16, 16, 24));

        fallbackShadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        fallbackShadowPaint.setStyle(Paint.Style.FILL);
        fallbackShadowPaint.setColor(Color.argb(90, 0, 0, 0));

        fallbackArrowPath = buildFallbackArrowPath(density);
    }

    private static Path buildFallbackArrowPath(float density) {
        // Crisp 20dp pointer arrow with exact hotspot tip at (0, 0)
        float s = Math.max(1.0f, density);
        Path path = new Path();
        path.moveTo(0f, 0f);
        path.lineTo(0f, 18.5f * s);
        path.lineTo(4.6f * s, 14.3f * s);
        path.lineTo(7.9f * s, 21.0f * s);
        path.lineTo(10.6f * s, 19.7f * s);
        path.lineTo(7.3f * s, 13.0f * s);
        path.lineTo(13.2f * s, 12.6f * s);
        path.close();
        return path;
    }

    public void attachStreamView(View streamView) {
        this.streamView = streamView;
        if (localCursorEnabled) {
            invalidate();
        }
    }

    public void setVideoResolution(int width, int height) {
        if (width > 0 && height > 0) {
            this.videoWidth = width;
            this.videoHeight = height;
            if (localCursorEnabled) {
                invalidate();
            }
        }
    }

    public void setLocalCursorEnabled(boolean enabled) {
        this.localCursorEnabled = enabled;
        setVisibility(enabled ? VISIBLE : GONE);
        if (enabled) {
            invalidate();
        }
    }

    public boolean isLocalCursorEnabled() {
        return localCursorEnabled;
    }

    public double getNormalizedX() {
        return normX;
    }

    public double getNormalizedY() {
        return normY;
    }

    public void setNormalizedPosition(double x, double y) {
        double clampedX = clamp01(x);
        double clampedY = clamp01(y);
        if (clampedX != normX || clampedY != normY) {
            normX = clampedX;
            normY = clampedY;
            if (localCursorEnabled && hostCursorVisible) {
                invalidate();
            }
        }
    }

    public void moveNormalizedBy(double dx, double dy) {
        setNormalizedPosition(normX + dx, normY + dy);
    }

    public void updateCursorShape(boolean visible, int width, int height,
                                  int hotspotX, int hotspotY, int shapeHash,
                                  byte[] rgbaData) {
        hostCursorVisible = visible;
        if (!visible) {
            if (localCursorEnabled) {
                invalidate();
            }
            return;
        }

        if (rgbaData != null && width > 0 && height > 0 &&
                width <= MAX_CURSOR_DIM && height <= MAX_CURSOR_DIM) {
            int pixelCount = width * height;
            if (rgbaData.length >= pixelCount * 4) {
                int[] argbPixels = new int[pixelCount];
                int src = 0;
                for (int i = 0; i < pixelCount; i++) {
                    int r = rgbaData[src++] & 0xFF;
                    int g = rgbaData[src++] & 0xFF;
                    int b = rgbaData[src++] & 0xFF;
                    int a = rgbaData[src++] & 0xFF;
                    argbPixels[i] = (a << 24) | (r << 16) | (g << 8) | b;
                }
                Bitmap bitmap = Bitmap.createBitmap(argbPixels, width, height, Bitmap.Config.ARGB_8888);
                CachedCursor cached = new CachedCursor(bitmap, hotspotX, hotspotY);
                shapeCache.put(shapeHash, cached);
                currentCursor = cached;
            }
        } else {
            CachedCursor cached = shapeCache.get(shapeHash);
            if (cached != null) {
                if (cached.hotspotX != hotspotX || cached.hotspotY != hotspotY) {
                    currentCursor = new CachedCursor(cached.bitmap, hotspotX, hotspotY);
                } else {
                    currentCursor = cached;
                }
            }
        }

        if (localCursorEnabled) {
            invalidate();
        }
    }

    public void resetSessionState() {
        localCursorEnabled = false;
        hostCursorVisible = true;
        currentCursor = null;
        shapeCache.evictAll();
        normX = 0.5;
        normY = 0.5;
        setVisibility(GONE);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);

        if (!localCursorEnabled || !hostCursorVisible || streamView == null) {
            return;
        }

        int vw = streamView.getWidth();
        int vh = streamView.getHeight();
        if (vw <= 0 || vh <= 0) {
            return;
        }

        float pivotX = streamView.getPivotX();
        float pivotY = streamView.getPivotY();
        float scaleX = streamView.getScaleX();
        float scaleY = streamView.getScaleY();
        float localX = (float) (normX * vw);
        float localY = (float) (normY * vh);

        // Map StreamView-local normalized point into streamViewport (LocalCursorView) coordinates,
        // accounting for StreamView layout position and StreamZoomController scale/translation.
        float screenX = streamView.getLeft() + streamView.getTranslationX() + pivotX + (localX - pivotX) * scaleX;
        float screenY = streamView.getTop() + streamView.getTranslationY() + pivotY + (localY - pivotY) * scaleY;

        CachedCursor cursor = currentCursor;
        if (cursor != null && cursor.bitmap != null && !cursor.bitmap.isRecycled()) {
            int bmpW = cursor.bitmap.getWidth();
            int bmpH = cursor.bitmap.getHeight();
            float videoScale = (videoWidth > 0 && videoHeight > 0)
                    ? Math.min((vw * scaleX) / (float) videoWidth, (vh * scaleY) / (float) videoHeight)
                    : 1.0f;
            float minScale = Math.min(1.0f, (18f * density) / Math.max(16f, Math.max(bmpW, bmpH)));
            float drawScale = Math.max(videoScale, minScale);

            float drawLeft = screenX - cursor.hotspotX * drawScale;
            float drawTop = screenY - cursor.hotspotY * drawScale;
            dstRect.set(drawLeft, drawTop, drawLeft + bmpW * drawScale, drawTop + bmpH * drawScale);
            canvas.drawBitmap(cursor.bitmap, null, dstRect, bitmapPaint);
        } else {
            canvas.save();
            canvas.translate(screenX, screenY);
            canvas.save();
            canvas.translate(1.2f * density, 1.8f * density);
            canvas.drawPath(fallbackArrowPath, fallbackShadowPaint);
            canvas.restore();
            canvas.drawPath(fallbackArrowPath, fallbackFillPaint);
            canvas.drawPath(fallbackArrowPath, fallbackStrokePaint);
            canvas.restore();
        }
    }

    private static double clamp01(double value) {
        if (value < 0.0) {
            return 0.0;
        }
        if (value > 1.0) {
            return 1.0;
        }
        return value;
    }
}
