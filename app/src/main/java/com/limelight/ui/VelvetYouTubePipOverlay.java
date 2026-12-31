package com.limelight.ui;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;

import com.limelight.R;
import com.limelight.bridge.VelvetAppId;
import com.limelight.bridge.VelvetBridgeModels;

import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.TimeUnit;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/**
 * In-Moonlight floating PiP video window for YouTube.
 * Sized strictly to the PiP box (never MATCH_PARENT) so touches outside pass straight through
 * to the live Moonlight stream.
 */
public final class VelvetYouTubePipOverlay extends FrameLayout {
    public interface Listener {
        void onCommand(VelvetAppId appId, String command);
        void onReopenYouTube();
        void onDismissPip();
        void onKeyframeRequested();
    }

    private static final int YT_RED = 0xFFFF0033;
    private static final long AUTO_HIDE_CONTROLS_MS = 3500L;
    private static final String PREFS_NAME = "velvet_yt_prefs";
    private static final String KEY_PIP_WIDTH_DP = "pip_width_dp";

    private final Listener listener;
    private final SharedPreferences prefs;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Rect safeInsets = new Rect();
    private final int touchSlop;
    private final ScaleGestureDetector scaleGestureDetector;
    private final OkHttpClient imageClient = new OkHttpClient.Builder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .build();

    private final ImageView artworkView;
    private final ImageView videoFrameView;
    private final VelvetH264VideoView h264View;
    private final View progressTrack;
    private final View progressFill;
    private final FrameLayout controlsOverlay;
    private final ImageButton playPauseBtn;

    private VelvetBridgeModels.MediaPlaybackState currentMedia;
    private String loadedArtworkUrl;
    private boolean showing;
    private boolean hasUserPositioned;
    private boolean controlsVisible;
    private boolean dragging;
    private boolean scaling;
    private int scaleStartW;
    private float resizeDownX;
    private float resizeDownY;
    private int resizeStartW;
    private float downRawX;
    private float downRawY;
    private float startTransX;
    private float startTransY;
    private int currentPipW;
    private int currentPipH;

    private final Runnable hideControlsRunnable = () -> setControlsVisible(false);

    private final Runnable tickRunnable = new Runnable() {
        @Override
        public void run() {
            if (showing && currentMedia != null && currentMedia.isPlaying()) {
                updateProgressBar();
                handler.postDelayed(this, 500L);
            }
        }
    };

    public VelvetYouTubePipOverlay(Context context, Listener listener) {
        super(context);
        this.listener = listener;
        this.prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        this.touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        this.scaleGestureDetector = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScaleBegin(ScaleGestureDetector detector) {
                scaling = true;
                dragging = false;
                scaleStartW = currentPipW > 0 ? currentPipW : getWidth();
                handler.removeCallbacks(hideControlsRunnable);
                return true;
            }

            @Override
            public boolean onScale(ScaleGestureDetector detector) {
                int targetW = Math.round(scaleStartW * detector.getScaleFactor());
                applyPipWidthPx(targetW, false);
                return true;
            }

            @Override
            public void onScaleEnd(ScaleGestureDetector detector) {
                scaling = false;
                applyPipWidthPx(currentPipW, true);
                if (controlsVisible) {
                    scheduleAutoHide();
                }
            }
        });

        setVisibility(GONE);
        setBackground(roundedShape(0xFF000000, Color.TRANSPARENT, 14));
        setClipToOutline(true);
        setElevation(dp(8));

        artworkView = new ImageView(context);
        artworkView.setScaleType(ImageView.ScaleType.CENTER_CROP);
        artworkView.setImageResource(R.drawable.ic_velvet_app_youtube);
        artworkView.setPadding(dp(24), dp(24), dp(24), dp(24));
        addView(artworkView, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        videoFrameView = new ImageView(context);
        videoFrameView.setScaleType(ImageView.ScaleType.CENTER_CROP);
        videoFrameView.setBackgroundColor(Color.BLACK);
        videoFrameView.setVisibility(GONE);
        addView(videoFrameView, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        h264View = new VelvetH264VideoView(context, VelvetH264VideoView.ScaleMode.CENTER_CROP, new VelvetH264VideoView.Listener() {
            @Override
            public void onFirstFrameRendered() {
                videoFrameView.setVisibility(GONE);
                artworkView.setVisibility(INVISIBLE);
            }

            @Override
            public void onSurfaceReady() {
                if (showing && VelvetYouTubePipOverlay.this.listener != null) {
                    VelvetYouTubePipOverlay.this.listener.onKeyframeRequested();
                }
            }
        });
        h264View.setVisibility(GONE);
        addView(h264View, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        // Controls overlay (toggled on tap)
        controlsOverlay = new FrameLayout(context);
        controlsOverlay.setBackgroundColor(0x88000000);
        controlsOverlay.setVisibility(GONE);

        ImageButton reopenBtn = makePipIconButton(R.drawable.ic_velvet_window, R.string.bridge_yt_cd_reopen_yt, 32, 7);
        reopenBtn.setOnClickListener(v -> {
            if (listener != null) listener.onReopenYouTube();
        });
        LayoutParams reopenLp = new LayoutParams(dp(32), dp(32), Gravity.TOP | Gravity.START);
        reopenLp.setMargins(dp(6), dp(6), 0, 0);
        controlsOverlay.addView(reopenBtn, reopenLp);

        ImageButton closeBtn = makePipIconButton(R.drawable.ic_velvet_close, R.string.bridge_cd_close, 32, 7);
        closeBtn.setOnClickListener(v -> {
            if (listener != null) listener.onDismissPip();
        });
        LayoutParams closeLp = new LayoutParams(dp(32), dp(32), Gravity.TOP | Gravity.END);
        closeLp.setMargins(0, dp(6), dp(6), 0);
        controlsOverlay.addView(closeBtn, closeLp);

        LinearLayout centerRow = new LinearLayout(context);
        centerRow.setOrientation(LinearLayout.HORIZONTAL);
        centerRow.setGravity(Gravity.CENTER);

        ImageButton prevBtn = makePipIconButton(R.drawable.ic_velvet_skip_prev, R.string.bridge_cd_prev, 34, 7);
        prevBtn.setOnClickListener(v -> {
            sendCmd("previous");
            scheduleAutoHide();
        });

        playPauseBtn = makePipIconButton(R.drawable.ic_velvet_play, R.string.bridge_cd_play, 40, 8);
        playPauseBtn.setBackground(new RippleDrawable(
                ColorStateList.valueOf(0x44FFFFFF),
                roundedShape(0xAA000000, Color.TRANSPARENT, 999),
                roundedShape(Color.WHITE, Color.TRANSPARENT, 999)));
        playPauseBtn.setOnClickListener(v -> {
            sendCmd("toggle");
            scheduleAutoHide();
        });

        ImageButton nextBtn = makePipIconButton(R.drawable.ic_velvet_skip_next, R.string.bridge_cd_next, 34, 7);
        nextBtn.setOnClickListener(v -> {
            sendCmd("next");
            scheduleAutoHide();
        });

        centerRow.addView(prevBtn, new LinearLayout.LayoutParams(dp(34), dp(34)));
        LinearLayout.LayoutParams ppLp = new LinearLayout.LayoutParams(dp(40), dp(40));
        ppLp.setMargins(dp(10), 0, dp(10), 0);
        centerRow.addView(playPauseBtn, ppLp);
        centerRow.addView(nextBtn, new LinearLayout.LayoutParams(dp(34), dp(34)));

        controlsOverlay.addView(centerRow, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        // 1-finger bottom-right resize drag handle
        ImageView resizeHandle = new ImageView(context);
        resizeHandle.setImageResource(R.drawable.ic_velvet_resize);
        resizeHandle.setColorFilter(Color.WHITE);
        resizeHandle.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        resizeHandle.setPadding(dp(7), dp(7), dp(7), dp(7));
        resizeHandle.setBackground(roundedShape(0x88000000, 0x44FFFFFF, 999));
        resizeHandle.setOnTouchListener((v, event) -> {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                    requestDisallowInterceptTouchEvent(true);
                    resizeDownX = event.getRawX();
                    resizeDownY = event.getRawY();
                    resizeStartW = currentPipW > 0 ? currentPipW : getWidth();
                    handler.removeCallbacks(hideControlsRunnable);
                    return true;
                case MotionEvent.ACTION_MOVE:
                    int delta = Math.round((event.getRawX() - resizeDownX) * 0.75f
                            + (event.getRawY() - resizeDownY) * 0.75f);
                    applyPipWidthPx(resizeStartW + delta, false);
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    applyPipWidthPx(currentPipW, true);
                    scheduleAutoHide();
                    return true;
                default:
                    return false;
            }
        });
        LayoutParams rhLp = new LayoutParams(dp(30), dp(30), Gravity.BOTTOM | Gravity.END);
        rhLp.setMargins(0, 0, dp(5), dp(6));
        controlsOverlay.addView(resizeHandle, rhLp);

        addView(controlsOverlay, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        // Thin YouTube Red progress bar along bottom edge
        FrameLayout progressContainer = new FrameLayout(context);
        progressTrack = new View(context);
        progressTrack.setBackgroundColor(0x55FFFFFF);
        progressContainer.addView(progressTrack, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        progressFill = new View(context);
        progressFill.setBackgroundColor(YT_RED);
        progressContainer.addView(progressFill, new LayoutParams(0, LayoutParams.MATCH_PARENT, Gravity.START));

        addView(progressContainer, new LayoutParams(LayoutParams.MATCH_PARENT, Math.max(dp(2), Math.round(2.5f * density())), Gravity.BOTTOM));

        // Subtle crisp border drawn on top of video frame
        View borderView = new View(context);
        borderView.setBackground(roundedShape(Color.TRANSPARENT, 0x33FFFFFF, 14));
        addView(borderView, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
    }

    public boolean isShowing() {
        return showing;
    }

    public void show(VelvetBridgeModels.MediaPlaybackState state, Bitmap artwork, Bitmap lastFrame) {
        showing = true;
        updateDimensionsForParent();
        if (lastFrame != null) {
            videoFrameView.setImageBitmap(lastFrame);
            videoFrameView.setVisibility(VISIBLE);
        } else {
            videoFrameView.setVisibility(GONE);
        }
        artworkView.setVisibility(VISIBLE);
        h264View.setVisibility(VISIBLE);
        applyMediaState(state, artwork);
        setControlsVisible(false);
        setVisibility(VISIBLE);
        post(() -> {
            if (!showing) return;
            updateDimensionsForParent();
            if (!hasUserPositioned) {
                placeDefaultBottomRight();
            } else {
                clampPositionToParent();
            }
            updateProgressBar();
        });
        startTickingIfNeeded();
    }

    public void dismiss() {
        showing = false;
        h264View.releaseDecoder();
        h264View.setVisibility(GONE);
        artworkView.setVisibility(VISIBLE);
        handler.removeCallbacks(hideControlsRunnable);
        handler.removeCallbacks(tickRunnable);
        setControlsVisible(false);
        setVisibility(GONE);
    }

    public void applyH264Packet(byte[] packet, int offset, int length, int width, int height, boolean keyFrame) {
        if (!showing) {
            return;
        }
        if (h264View.getVisibility() != VISIBLE) {
            handler.post(() -> {
                if (showing && h264View.getVisibility() != VISIBLE) {
                    h264View.setVisibility(VISIBLE);
                }
            });
        }
        h264View.feedPacket(packet, offset, length, width, height, keyFrame);
    }

    public void applyVideoFrame(Bitmap frame) {
        if (!showing || frame == null) {
            return;
        }
        videoFrameView.setImageBitmap(frame);
        if (videoFrameView.getVisibility() != VISIBLE) {
            videoFrameView.setVisibility(VISIBLE);
        }
    }

    public void applyMediaState(VelvetBridgeModels.MediaPlaybackState state, Bitmap artwork) {
        if (state == null || state.appId != VelvetAppId.YOUTUBE) {
            return;
        }
        currentMedia = state;

        boolean playing = state.isPlaying();
        playPauseBtn.setImageResource(playing ? R.drawable.ic_velvet_pause : R.drawable.ic_velvet_play);
        playPauseBtn.setContentDescription(getContext().getString(
                playing ? R.string.bridge_cd_pause : R.string.bridge_cd_play));

        if (artwork != null) {
            loadedArtworkUrl = null;
            artworkView.setImageBitmap(artwork);
            artworkView.setPadding(0, 0, 0, 0);
        } else if (state.artworkUrl != null && !state.artworkUrl.isEmpty()
                && !state.artworkUrl.equals(loadedArtworkUrl)) {
            loadArtworkUrl(state.artworkUrl);
        }

        updateProgressBar();
        if (controlsVisible) {
            scheduleAutoHide();
        }
        startTickingIfNeeded();
    }

    public void onParentConfigurationChanged() {
        if (!showing) {
            return;
        }
        post(() -> {
            if (!showing) return;
            updateDimensionsForParent();
            if (!hasUserPositioned) {
                placeDefaultBottomRight();
            } else {
                clampPositionToParent();
            }
            updateProgressBar();
        });
    }

    @Override
    public WindowInsets onApplyWindowInsets(WindowInsets windowInsets) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Insets edges = windowInsets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            safeInsets.set(edges.left, edges.top, edges.right, edges.bottom);
        } else {
            safeInsets.set(windowInsets.getSystemWindowInsetLeft(), windowInsets.getSystemWindowInsetTop(),
                    windowInsets.getSystemWindowInsetRight(), windowInsets.getSystemWindowInsetBottom());
        }
        if (showing) {
            post(this::clampPositionToParent);
        }
        return windowInsets;
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent ev) {
        if (ev.getPointerCount() > 1) {
            scaleGestureDetector.onTouchEvent(ev);
            return true;
        }
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downRawX = ev.getRawX();
                downRawY = ev.getRawY();
                startTransX = getTranslationX();
                startTransY = getTranslationY();
                dragging = false;
                return false;
            case MotionEvent.ACTION_MOVE:
                float dx = ev.getRawX() - downRawX;
                float dy = ev.getRawY() - downRawY;
                if (Math.hypot(dx, dy) > touchSlop) {
                    dragging = true;
                    return true;
                }
                return false;
            default:
                return false;
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        scaleGestureDetector.onTouchEvent(ev);
        if (scaling || ev.getPointerCount() > 1) {
            return true;
        }
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downRawX = ev.getRawX();
                downRawY = ev.getRawY();
                startTransX = getTranslationX();
                startTransY = getTranslationY();
                dragging = false;
                return true;
            case MotionEvent.ACTION_MOVE:
                float dx = ev.getRawX() - downRawX;
                float dy = ev.getRawY() - downRawY;
                if (!dragging && Math.hypot(dx, dy) > touchSlop) {
                    dragging = true;
                }
                if (dragging) {
                    hasUserPositioned = true;
                    setTranslationX(startTransX + dx);
                    setTranslationY(startTransY + dy);
                    clampPositionToParent();
                }
                return true;
            case MotionEvent.ACTION_UP:
                if (!dragging) {
                    setControlsVisible(!controlsVisible);
                }
                dragging = false;
                return true;
            case MotionEvent.ACTION_CANCEL:
                dragging = false;
                return true;
            default:
                return super.onTouchEvent(ev);
        }
    }

    private void setControlsVisible(boolean visible) {
        controlsVisible = visible;
        controlsOverlay.setVisibility(visible ? VISIBLE : GONE);
        handler.removeCallbacks(hideControlsRunnable);
        if (visible) {
            scheduleAutoHide();
        }
    }

    private void scheduleAutoHide() {
        handler.removeCallbacks(hideControlsRunnable);
        if (currentMedia != null && currentMedia.isPlaying()) {
            handler.postDelayed(hideControlsRunnable, AUTO_HIDE_CONTROLS_MS);
        }
    }

    private void sendCmd(String cmd) {
        if (listener != null) {
            listener.onCommand(VelvetAppId.YOUTUBE, cmd);
        }
    }

    private void startTickingIfNeeded() {
        handler.removeCallbacks(tickRunnable);
        if (showing && currentMedia != null && currentMedia.isPlaying()) {
            handler.postDelayed(tickRunnable, 500L);
        }
    }

    private void updateProgressBar() {
        int barW = currentPipW > 0 ? currentPipW : getWidth();
        if (barW <= 0 || currentMedia == null || currentMedia.durationMs <= 0L) {
            setProgressWidth(0);
            return;
        }
        long est = currentMedia.estimatePositionMs(System.currentTimeMillis());
        double ratio = Math.max(0.0, Math.min(1.0, (double) est / (double) currentMedia.durationMs));
        setProgressWidth((int) Math.round(barW * ratio));
    }

    private void setProgressWidth(int px) {
        ViewGroup.LayoutParams lp = progressFill.getLayoutParams();
        if (lp != null && lp.width != px) {
            lp.width = px;
            progressFill.setLayoutParams(lp);
        }
    }

    private void updateDimensionsForParent() {
        View parent = (View) getParent();
        int pw = parent != null && parent.getWidth() > 0 ? parent.getWidth() : getResources().getDisplayMetrics().widthPixels;
        int ph = parent != null && parent.getHeight() > 0 ? parent.getHeight() : getResources().getDisplayMetrics().heightPixels;
        boolean landscape = pw > ph;
        int savedDp = prefs.getInt(KEY_PIP_WIDTH_DP, -1);
        int defaultDp = landscape ? 220 : 196;
        int desiredPx = dp(savedDp > 0 ? savedDp : defaultDp);
        applyPipWidthPx(desiredPx, false);
    }

    private void applyPipWidthPx(int desiredWidthPx, boolean persist) {
        View parent = (View) getParent();
        int pw = parent != null && parent.getWidth() > 0 ? parent.getWidth() : getResources().getDisplayMetrics().widthPixels;
        int ph = parent != null && parent.getHeight() > 0 ? parent.getHeight() : getResources().getDisplayMetrics().heightPixels;

        int minW = dp(150);
        int maxW = Math.max(dp(200), Math.min(dp(420), Math.round(pw * 0.78f)));
        int clampedW = Math.max(minW, Math.min(maxW, desiredWidthPx));
        int clampedH = Math.round(clampedW * 9f / 16f);

        int maxH = Math.round(ph * 0.65f);
        if (maxH > 0 && clampedH > maxH) {
            clampedH = maxH;
            clampedW = Math.max(minW, Math.round(clampedH * 16f / 9f));
        }

        currentPipW = clampedW;
        currentPipH = clampedH;

        ViewGroup.LayoutParams lp = getLayoutParams();
        if (lp instanceof FrameLayout.LayoutParams) {
            FrameLayout.LayoutParams flp = (FrameLayout.LayoutParams) lp;
            flp.width = currentPipW;
            flp.height = currentPipH;
            flp.gravity = Gravity.TOP | Gravity.START;
            setLayoutParams(flp);
        }
        clampPositionToParent();
        updateProgressBar();

        if (persist) {
            int widthDp = Math.round(currentPipW / density());
            prefs.edit().putInt(KEY_PIP_WIDTH_DP, widthDp).apply();
        }
    }

    private void placeDefaultBottomRight() {
        View parent = (View) getParent();
        if (parent == null || parent.getWidth() <= 0 || parent.getHeight() <= 0) {
            return;
        }
        int margin = dp(16);
        float tx = parent.getWidth() - safeInsets.right - margin - currentPipW;
        float ty = parent.getHeight() - safeInsets.bottom - margin - currentPipH;
        setTranslationX(tx);
        setTranslationY(ty);
        clampPositionToParent();
    }

    private void clampPositionToParent() {
        View parent = (View) getParent();
        if (parent == null || parent.getWidth() <= 0 || parent.getHeight() <= 0) {
            return;
        }
        int minPad = dp(8);
        float minX = safeInsets.left + minPad;
        float maxX = Math.max(minX, parent.getWidth() - safeInsets.right - minPad - currentPipW);
        float minY = safeInsets.top + minPad;
        float maxY = Math.max(minY, parent.getHeight() - safeInsets.bottom - minPad - currentPipH);

        float clampedX = Math.max(minX, Math.min(maxX, getTranslationX()));
        float clampedY = Math.max(minY, Math.min(maxY, getTranslationY()));
        setTranslationX(clampedX);
        setTranslationY(clampedY);
    }

    private void loadArtworkUrl(String url) {
        loadedArtworkUrl = url;
        Request req = new Request.Builder()
                .url(url)
                .header("User-Agent", "Mozilla/5.0")
                .header("Accept", "image/jpeg, image/png, image/webp")
                .build();
        imageClient.newCall(req).enqueue(new Callback() {
            @Override
            public void onFailure(Call call, IOException e) { }

            @Override
            public void onResponse(Call call, Response response) throws IOException {
                try (Response resp = response) {
                    if (!resp.isSuccessful() || resp.body() == null) return;
                    try (InputStream is = resp.body().byteStream()) {
                        Bitmap bmp = BitmapFactory.decodeStream(is);
                        if (bmp == null) return;
                        handler.post(() -> {
                            if (url.equals(loadedArtworkUrl)) {
                                artworkView.setImageBitmap(bmp);
                                artworkView.setPadding(0, 0, 0, 0);
                            }
                        });
                    }
                }
            }
        });
    }

    private ImageButton makePipIconButton(int iconRes, int cdRes, int sizeDp, int padDp) {
        ImageButton btn = new ImageButton(getContext());
        btn.setImageResource(iconRes);
        btn.setColorFilter(Color.WHITE);
        btn.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        btn.setPadding(dp(padDp), dp(padDp), dp(padDp), dp(padDp));
        btn.setContentDescription(getContext().getString(cdRes));
        btn.setBackground(new RippleDrawable(
                ColorStateList.valueOf(0x44FFFFFF),
                roundedShape(0x66000000, Color.TRANSPARENT, 999),
                roundedShape(Color.WHITE, Color.TRANSPARENT, 999)));
        btn.setMinimumWidth(dp(sizeDp));
        btn.setMinimumHeight(dp(sizeDp));
        return btn;
    }

    private GradientDrawable roundedShape(int fill, int stroke, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(radiusDp));
        if (stroke != Color.TRANSPARENT) {
            d.setStroke(dp(1), stroke);
        }
        return d;
    }

    private float density() {
        return getResources().getDisplayMetrics().density;
    }

    private int dp(int value) {
        return Math.round(value * density());
    }
}
