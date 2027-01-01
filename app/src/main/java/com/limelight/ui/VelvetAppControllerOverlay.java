package com.limelight.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.LruCache;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import com.limelight.R;
import com.limelight.bridge.VelvetAppId;
import com.limelight.bridge.VelvetBridgeModels;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/**
 * Native Velvet Material 3 remote controller for YouTube, Spotify and YouTube Music running on the PC.
 * Features live video preview, YouTube Music Song/Video toggle, unified Explore+Search with
 * Playlists/Channels/Artists drill-down, compact & fullscreen portrait/landscape modes, spectator support,
 * and isolated per-app WASAPI volume.
 */
public final class VelvetAppControllerOverlay extends FrameLayout {
    public interface Listener {
        void onCommand(VelvetAppId appId, String command);
        void onCommand(VelvetAppId appId, String command, long value);
        void onCommand(VelvetAppId appId, String command, boolean value);
        void onCommand(VelvetAppId appId, String command, String value);
        void onWindowAction(VelvetAppId appId, String action);
        void onOpenInstallPage(VelvetAppId appId);
        void onRecheckApps();
        void onBrowse(VelvetAppId appId, String section);
        void onSearch(VelvetAppId appId, String query);
        void onOpenContainer(VelvetAppId appId, VelvetBridgeModels.MediaItem item);
        void onPlayItem(VelvetAppId appId, VelvetBridgeModels.MediaItem item);
        void onVideoSubscribe(VelvetAppId appId, int maxWidth, int fps);
        void onVideoUnsubscribe();
        void onVideoKeyframeRequest(VelvetAppId appId);
        void onEnterYouTubePip(Bitmap lastVideoFrame);
        void onYouTubeVisibilityChanged(boolean visible);
        void onExpandedChanged(boolean expanded);
        void onSearchFocusChanged(boolean focused);
        void onClosed();
    }

    private static final int TAB_NOW = 0;
    private static final int TAB_EXPLORE = 1;
    private static final int TAB_QUEUE = 2;

    private static final String[] EXPLORE_SECTIONS = {"home", "playlists", "channels"};

    private static final class BrowseNode {
        final String section;
        final String query;
        final VelvetBridgeModels.MediaItem containerItem;

        BrowseNode(String section, String query, VelvetBridgeModels.MediaItem containerItem) {
            this.section = section;
            this.query = query;
            this.containerItem = containerItem;
        }
    }

    private final Listener listener;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Rect safeInsets = new Rect();
    private final LruCache<String, Bitmap> thumbnailCache = new LruCache<>(64);
    private final OkHttpClient imageClient = new OkHttpClient.Builder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .build();

    private final int bgDark;
    private final int surfaceColor;
    private final int surfaceHighColor;
    private final int primaryColor;
    private final int primaryContainerColor;
    private final int onPrimaryTextColor;
    private final int textColor;
    private final int textSecondaryColor;
    private final int outlineColor;
    private final int rippleColor;

    private final Typeface mediumTypeface = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    private final Typeface monoTypeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL);

    private final View scrimView;
    private final LinearLayout card;
    private final LinearLayout header;
    private final ImageView headerAppIcon;
    private final TextView headerAppName;
    private final TextView headerStatus;
    private final ImageButton windowToggleBtn;
    private final ImageButton expandBtn;
    private final ImageButton closeBtn;

    private final LinearLayout installContainer;
    private final TextView installTitle;
    private final TextView installHint;
    private final Button installOpenBtn;
    private final Button installRecheckBtn;

    private final LinearLayout controllerRoot;
    private final LinearLayout bodySplit;
    private final LinearLayout playerColumn;
    private final LinearLayout contentColumn;

    private final LinearLayout modeToggleRow;
    private final TextView modeMusicBtn;
    private final TextView modeVideoBtn;

    private final FrameLayout mediaFrame;
    private final ImageView artworkView;
    private final ImageView videoFrameView;

    private final TextView trackTitle;
    private final TextView trackArtist;
    private final TextView positionText;
    private final TextView durationText;
    private final SeekBar progressBar;
    private final Button skipAdButton;
    private final ImageButton shuffleBtn;
    private final ImageButton prevBtn;
    private final ImageButton playPauseBtn;
    private final ImageButton nextBtn;
    private final ImageButton repeatBtn;
    private final ImageButton likeBtn;
    private final ImageButton muteBtn;
    private final SeekBar volumeBar;
    private final TextView volumeValueText;

    private final LinearLayout tabBar;
    private final TextView[] tabButtons = new TextView[3];
    private final LinearLayout exploreControls;
    private final EditText searchInput;
    private final ImageButton clearSearchBtn;
    private final Button searchBtn;
    private final LinearLayout filterChipsRow;
    private final TextView[] filterChips = new TextView[3];

    private final LinearLayout containerHeaderCard;
    private final ImageButton containerBackBtn;
    private final ImageView containerThumb;
    private final TextView containerTitle;
    private final TextView containerSubtitle;
    private final Button containerPlayAllBtn;

    private final TextView itemsNote;
    private final ScrollView itemsScroll;
    private final LinearLayout itemsList;
    private final VelvetYouTubeView youtubeView;
    private final VelvetYouTubeMusicView ytMusicView;

    private VelvetAppId currentAppId;
    private VelvetBridgeModels.RemoteAppInfo currentAppInfo;
    private VelvetBridgeModels.MediaPlaybackState currentMedia;
    private VelvetBridgeModels.ContainerHeader activeContainer;
    private final Deque<BrowseNode> browseStack = new ArrayDeque<>();
    private String activeExploreSection = "home";
    private String activeVideoMode = "music";
    private boolean canSwitchVideoMode;
    private boolean videoSubscribed;
    private VelvetAppId subscribedVideoApp;
    private int subscribedVideoMaxW;
    private int subscribedVideoFps;
    private boolean hasLiveVideoFrame;
    private boolean expanded;
    private boolean youtubeVideoFullscreen;
    private boolean seeking;
    private boolean adjustingVolume;
    private boolean splitTwoColumnsNow;
    private int activeTab = TAB_NOW;
    private int lastWidth;
    private int lastHeight;

    private final Runnable tickRunnable = new Runnable() {
        @Override
        public void run() {
            if (getVisibility() == VISIBLE && currentMedia != null && currentMedia.isPlaying() && !seeking) {
                long est = currentMedia.estimatePositionMs(System.currentTimeMillis());
                positionText.setText(formatTime(est));
                if (currentMedia.durationMs > 0L) {
                    int permille = (int) Math.min(1000L, Math.round((est * 1000.0) / currentMedia.durationMs));
                    progressBar.setProgress(permille);
                }
                handler.postDelayed(this, 500L);
            }
        }
    };

    public VelvetAppControllerOverlay(Context context, Listener listener) {
        super(context);
        this.listener = listener;

        bgDark = ContextCompat.getColor(context, R.color.velvet_background);
        surfaceColor = ContextCompat.getColor(context, R.color.velvet_surface_container);
        surfaceHighColor = ContextCompat.getColor(context, R.color.velvet_surface_container_high);
        primaryColor = ContextCompat.getColor(context, R.color.velvet_primary);
        primaryContainerColor = ContextCompat.getColor(context, R.color.velvet_primary_container);
        onPrimaryTextColor = ContextCompat.getColor(context, R.color.velvet_on_primary_container);
        textColor = ContextCompat.getColor(context, R.color.velvet_overlay_text);
        textSecondaryColor = ContextCompat.getColor(context, R.color.velvet_keyboard_text_secondary);
        outlineColor = ContextCompat.getColor(context, R.color.velvet_outline_variant);
        rippleColor = ContextCompat.getColor(context, R.color.velvet_keyboard_ripple);

        setVisibility(GONE);
        setClickable(true);
        setFocusable(true);

        scrimView = new View(context);
        scrimView.setBackgroundColor(0x99000000);
        scrimView.setOnClickListener(v -> {
            if (!expanded) {
                dismiss();
            }
        });
        addView(scrimView, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setClickable(true);
        card.setBackground(roundedShape(surfaceColor, outlineColor, 24));
        card.setPadding(dp(16), dp(10), dp(16), dp(12));
        addView(card, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        // Header
        header = new LinearLayout(context);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        headerAppIcon = new ImageView(context);
        header.addView(headerAppIcon, new LinearLayout.LayoutParams(dp(26), dp(26)));

        LinearLayout headerText = new LinearLayout(context);
        headerText.setOrientation(LinearLayout.VERTICAL);
        headerAppName = makeText(15.5f, textColor, true);
        headerStatus = makeText(11.5f, textSecondaryColor, false);
        headerStatus.setMaxLines(1);
        headerStatus.setEllipsize(TextUtils.TruncateAt.END);
        headerText.addView(headerAppName);
        headerText.addView(headerStatus);
        LinearLayout.LayoutParams headerTextParams = new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        headerTextParams.setMarginStart(dp(10));
        header.addView(headerText, headerTextParams);

        windowToggleBtn = makeIconButton(R.drawable.ic_velvet_window, R.string.bridge_cd_window_show, textColor);
        windowToggleBtn.setOnClickListener(v -> {
            if (currentAppId != null) {
                boolean visible = currentAppInfo != null && currentAppInfo.windowVisible;
                listener.onWindowAction(currentAppId, visible ? "hide" : "show");
            }
        });
        header.addView(windowToggleBtn, new LinearLayout.LayoutParams(dp(42), dp(42)));

        expandBtn = makeIconButton(R.drawable.ic_velvet_expand, R.string.bridge_cd_expand, textColor);
        expandBtn.setOnClickListener(v -> setExpanded(!expanded));
        header.addView(expandBtn, new LinearLayout.LayoutParams(dp(42), dp(42)));

        closeBtn = makeIconButton(R.drawable.ic_velvet_close, R.string.bridge_cd_close, textColor);
        closeBtn.setOnClickListener(v -> dismiss());
        header.addView(closeBtn, new LinearLayout.LayoutParams(dp(42), dp(42)));

        card.addView(header, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        // Not-installed view
        installContainer = new LinearLayout(context);
        installContainer.setOrientation(LinearLayout.VERTICAL);
        installContainer.setGravity(Gravity.CENTER_HORIZONTAL);
        installContainer.setPadding(dp(8), dp(24), dp(8), dp(16));
        installContainer.setVisibility(GONE);

        installTitle = makeText(17f, textColor, true);
        installTitle.setGravity(Gravity.CENTER);
        installContainer.addView(installTitle);

        installHint = makeText(13.5f, textSecondaryColor, false);
        installHint.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams hintParams = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        hintParams.topMargin = dp(8);
        installContainer.addView(installHint, hintParams);

        installOpenBtn = makeButton(R.string.bridge_install_open_pc, primaryColor, 0xFFFFF5F6);
        installOpenBtn.setOnClickListener(v -> {
            if (currentAppId != null) {
                listener.onOpenInstallPage(currentAppId);
            }
        });
        LinearLayout.LayoutParams openParams = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(48));
        openParams.topMargin = dp(18);
        installContainer.addView(installOpenBtn, openParams);

        installRecheckBtn = makeButton(R.string.bridge_install_recheck, surfaceHighColor, textColor);
        installRecheckBtn.setOnClickListener(v -> listener.onRecheckApps());
        LinearLayout.LayoutParams recheckParams = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(48));
        recheckParams.topMargin = dp(8);
        installContainer.addView(installRecheckBtn, recheckParams);

        card.addView(installContainer, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        // Installed controller root
        controllerRoot = new LinearLayout(context);
        controllerRoot.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams rootParams = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f);
        rootParams.topMargin = dp(8);
        card.addView(controllerRoot, rootParams);

        // 3 Unified Tabs: Now | Explore (with search + chips) | Queue
        tabBar = new LinearLayout(context);
        tabBar.setOrientation(LinearLayout.HORIZONTAL);
        tabBar.setPadding(dp(3), dp(3), dp(3), dp(3));
        tabBar.setBackground(roundedShape(surfaceHighColor, outlineColor, 14));
        int[] tabLabels = {
                R.string.bridge_tab_now,
                R.string.bridge_tab_explore,
                R.string.bridge_tab_queue
        };
        for (int i = 0; i < 3; i++) {
            final int tabIdx = i;
            TextView tab = makeText(12.5f, textSecondaryColor, true);
            tab.setText(tabLabels[i]);
            tab.setGravity(Gravity.CENTER);
            tab.setMinimumHeight(dp(36));
            tab.setOnClickListener(v -> selectTab(tabIdx));
            tabButtons[i] = tab;
            tabBar.addView(tab, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        }
        controllerRoot.addView(tabBar, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        // Body split
        bodySplit = new LinearLayout(context);
        bodySplit.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams splitParams = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f);
        splitParams.topMargin = dp(10);
        controllerRoot.addView(bodySplit, splitParams);

        // Player column
        playerColumn = new LinearLayout(context);
        playerColumn.setOrientation(LinearLayout.VERTICAL);
        playerColumn.setGravity(Gravity.CENTER_HORIZONTAL);

        // Song | Video pill toggle (Print 3 — shown for YouTube Music)
        modeToggleRow = new LinearLayout(context);
        modeToggleRow.setOrientation(LinearLayout.HORIZONTAL);
        modeToggleRow.setPadding(dp(3), dp(3), dp(3), dp(3));
        modeToggleRow.setBackground(roundedShape(surfaceHighColor, outlineColor, 999));
        modeToggleRow.setVisibility(GONE);

        modeMusicBtn = makeText(12f, textSecondaryColor, true);
        modeMusicBtn.setText(R.string.bridge_mode_music);
        modeMusicBtn.setGravity(Gravity.CENTER);
        modeMusicBtn.setPadding(dp(16), dp(6), dp(16), dp(6));
        modeMusicBtn.setOnClickListener(v -> switchVideoMode("music"));

        modeVideoBtn = makeText(12f, textSecondaryColor, true);
        modeVideoBtn.setText(R.string.bridge_mode_video);
        modeVideoBtn.setGravity(Gravity.CENTER);
        modeVideoBtn.setPadding(dp(16), dp(6), dp(16), dp(6));
        modeVideoBtn.setOnClickListener(v -> switchVideoMode("video"));

        modeToggleRow.addView(modeMusicBtn);
        modeToggleRow.addView(modeVideoBtn);
        LinearLayout.LayoutParams modeLp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        modeLp.bottomMargin = dp(8);
        playerColumn.addView(modeToggleRow, modeLp);

        // Media frame: cover artwork + live video overlay
        mediaFrame = new FrameLayout(context);
        mediaFrame.setBackground(roundedShape(0xFF0E0A0F, outlineColor, 16));
        mediaFrame.setClipToOutline(true);

        artworkView = new ImageView(context);
        artworkView.setScaleType(ImageView.ScaleType.CENTER_CROP);
        mediaFrame.addView(artworkView, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        videoFrameView = new ImageView(context);
        videoFrameView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        videoFrameView.setBackgroundColor(Color.BLACK);
        videoFrameView.setVisibility(GONE);
        mediaFrame.addView(videoFrameView, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        playerColumn.addView(mediaFrame, new LinearLayout.LayoutParams(dp(240), dp(135)));

        trackTitle = makeText(15.5f, textColor, true);
        trackTitle.setGravity(Gravity.CENTER);
        trackTitle.setMaxLines(2);
        trackTitle.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        titleParams.topMargin = dp(8);
        playerColumn.addView(trackTitle, titleParams);

        trackArtist = makeText(12.5f, textSecondaryColor, false);
        trackArtist.setGravity(Gravity.CENTER);
        trackArtist.setMaxLines(1);
        trackArtist.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams artistParams = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        artistParams.topMargin = dp(2);
        playerColumn.addView(trackArtist, artistParams);

        skipAdButton = makeButton(R.string.bridge_skip_ad, primaryContainerColor, onPrimaryTextColor);
        skipAdButton.setVisibility(GONE);
        skipAdButton.setOnClickListener(v -> sendSimple("skip_ad"));
        LinearLayout.LayoutParams skipParams = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, dp(38));
        skipParams.topMargin = dp(6);
        playerColumn.addView(skipAdButton, skipParams);

        progressBar = new SeekBar(context);
        progressBar.setMax(1000);
        progressBar.setProgressTintList(ColorStateList.valueOf(primaryColor));
        progressBar.setThumbTintList(ColorStateList.valueOf(primaryColor));
        progressBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (fromUser && currentMedia != null && currentMedia.durationMs > 0L) {
                    long target = Math.round((progress / 1000.0) * currentMedia.durationMs);
                    positionText.setText(formatTime(target));
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
                seeking = true;
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                seeking = false;
                if (currentAppId != null && currentMedia != null && currentMedia.durationMs > 0L) {
                    long target = Math.round((seekBar.getProgress() / 1000.0) * currentMedia.durationMs);
                    listener.onCommand(currentAppId, "seek", target);
                }
            }
        });
        LinearLayout.LayoutParams progParams = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        progParams.topMargin = dp(8);
        playerColumn.addView(progressBar, progParams);

        LinearLayout timesRow = new LinearLayout(context);
        timesRow.setOrientation(LinearLayout.HORIZONTAL);
        positionText = makeText(11f, textSecondaryColor, false);
        positionText.setTypeface(monoTypeface);
        durationText = makeText(11f, textSecondaryColor, false);
        durationText.setTypeface(monoTypeface);
        timesRow.addView(positionText, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        timesRow.addView(durationText);
        playerColumn.addView(timesRow, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        // Transport controls
        LinearLayout controlsRow = new LinearLayout(context);
        controlsRow.setOrientation(LinearLayout.HORIZONTAL);
        controlsRow.setGravity(Gravity.CENTER);

        shuffleBtn = makeIconButton(R.drawable.ic_velvet_shuffle, R.string.bridge_cd_shuffle, textSecondaryColor);
        shuffleBtn.setOnClickListener(v -> sendSimple("shuffle"));
        prevBtn = makeIconButton(R.drawable.ic_velvet_skip_prev, R.string.bridge_cd_prev, textColor);
        prevBtn.setOnClickListener(v -> sendSimple("previous"));

        playPauseBtn = new ImageButton(context);
        playPauseBtn.setImageResource(R.drawable.ic_velvet_play);
        playPauseBtn.setColorFilter(0xFFFFF5F6);
        playPauseBtn.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        playPauseBtn.setBackground(new RippleDrawable(
                ColorStateList.valueOf(rippleColor),
                roundedShape(primaryColor, Color.TRANSPARENT, 999),
                roundedShape(Color.WHITE, Color.TRANSPARENT, 999)));
        playPauseBtn.setContentDescription(context.getString(R.string.bridge_cd_play));
        playPauseBtn.setOnClickListener(v -> sendSimple("toggle"));

        nextBtn = makeIconButton(R.drawable.ic_velvet_skip_next, R.string.bridge_cd_next, textColor);
        nextBtn.setOnClickListener(v -> sendSimple("next"));
        repeatBtn = makeIconButton(R.drawable.ic_velvet_repeat, R.string.bridge_cd_repeat, textSecondaryColor);
        repeatBtn.setOnClickListener(v -> sendSimple("repeat"));
        likeBtn = makeIconButton(R.drawable.ic_velvet_heart, R.string.bridge_cd_like, textSecondaryColor);
        likeBtn.setOnClickListener(v -> sendSimple("like"));

        controlsRow.addView(shuffleBtn, new LinearLayout.LayoutParams(dp(42), dp(42)));
        controlsRow.addView(prevBtn, new LinearLayout.LayoutParams(dp(46), dp(46)));
        LinearLayout.LayoutParams ppParams = new LinearLayout.LayoutParams(dp(52), dp(52));
        ppParams.setMargins(dp(8), 0, dp(8), 0);
        controlsRow.addView(playPauseBtn, ppParams);
        controlsRow.addView(nextBtn, new LinearLayout.LayoutParams(dp(46), dp(46)));
        controlsRow.addView(repeatBtn, new LinearLayout.LayoutParams(dp(42), dp(42)));
        controlsRow.addView(likeBtn, new LinearLayout.LayoutParams(dp(42), dp(42)));

        LinearLayout.LayoutParams ctrlParams = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        ctrlParams.topMargin = dp(6);
        playerColumn.addView(controlsRow, ctrlParams);

        // Per-app WASAPI volume
        LinearLayout volRow = new LinearLayout(context);
        volRow.setOrientation(LinearLayout.HORIZONTAL);
        volRow.setGravity(Gravity.CENTER_VERTICAL);
        volRow.setPadding(dp(8), dp(2), dp(8), dp(2));
        volRow.setBackground(roundedShape(surfaceHighColor, outlineColor, 14));

        muteBtn = makeIconButton(R.drawable.ic_velvet_volume, R.string.bridge_cd_mute, textColor);
        muteBtn.setOnClickListener(v -> {
            if (currentAppId != null) {
                boolean currentlyMuted = currentMedia != null && currentMedia.muted;
                listener.onCommand(currentAppId, "set_mute", !currentlyMuted);
            }
        });
        volRow.addView(muteBtn, new LinearLayout.LayoutParams(dp(38), dp(38)));

        volumeBar = new SeekBar(context);
        volumeBar.setMax(100);
        volumeBar.setProgress(100);
        volumeBar.setProgressTintList(ColorStateList.valueOf(primaryColor));
        volumeBar.setThumbTintList(ColorStateList.valueOf(primaryColor));
        volumeBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (fromUser) {
                    volumeValueText.setText(progress + "%");
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
                adjustingVolume = true;
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                adjustingVolume = false;
                if (currentAppId != null) {
                    listener.onCommand(currentAppId, "set_volume", (long) seekBar.getProgress());
                }
            }
        });
        volRow.addView(volumeBar, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));

        volumeValueText = makeText(11.5f, textSecondaryColor, true);
        volumeValueText.setTypeface(monoTypeface);
        volumeValueText.setText("100%");
        volumeValueText.setPadding(dp(4), 0, dp(6), 0);
        volRow.addView(volumeValueText);

        LinearLayout.LayoutParams volParams = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        volParams.topMargin = dp(8);
        playerColumn.addView(volRow, volParams);

        bodySplit.addView(playerColumn, new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        // Content column (Unified Explore+Search OR Queue)
        contentColumn = new LinearLayout(context);
        contentColumn.setOrientation(LinearLayout.VERTICAL);

        exploreControls = new LinearLayout(context);
        exploreControls.setOrientation(LinearLayout.VERTICAL);

        LinearLayout searchRow = new LinearLayout(context);
        searchRow.setOrientation(LinearLayout.HORIZONTAL);
        searchRow.setGravity(Gravity.CENTER_VERTICAL);

        FrameLayout searchBox = new FrameLayout(context);
        searchBox.setBackground(roundedShape(surfaceHighColor, outlineColor, 12));

        searchInput = new EditText(context);
        searchInput.setSingleLine(true);
        searchInput.setHint(R.string.bridge_search_hint);
        searchInput.setHintTextColor(textSecondaryColor);
        searchInput.setTextColor(textColor);
        searchInput.setTextSize(13.5f);
        searchInput.setBackground(null);
        searchInput.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        searchInput.setPadding(dp(12), dp(8), dp(38), dp(8));
        searchInput.setOnFocusChangeListener((v, hasFocus) -> listener.onSearchFocusChanged(hasFocus));
        searchInput.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH
                    || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER)) {
                triggerSearch();
                return true;
            }
            return false;
        });
        searchBox.addView(searchInput, new LayoutParams(LayoutParams.MATCH_PARENT, dp(42)));

        clearSearchBtn = makeIconButton(R.drawable.ic_velvet_close, R.string.bridge_clear_search, textSecondaryColor);
        clearSearchBtn.setPadding(dp(10), dp(10), dp(10), dp(10));
        clearSearchBtn.setVisibility(GONE);
        clearSearchBtn.setOnClickListener(v -> {
            searchInput.setText("");
            hideKeyboard();
            browseRootSection(activeExploreSection);
        });
        LayoutParams clearLp = new LayoutParams(dp(38), dp(38), Gravity.END | Gravity.CENTER_VERTICAL);
        clearSearchBtn.setLayoutParams(clearLp);
        searchBox.addView(clearSearchBtn);

        searchInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) { }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                clearSearchBtn.setVisibility(s != null && s.length() > 0 ? VISIBLE : GONE);
            }

            @Override
            public void afterTextChanged(Editable s) { }
        });

        searchRow.addView(searchBox, new LinearLayout.LayoutParams(0, dp(42), 1f));

        searchBtn = makeButton(R.string.bridge_search_action, primaryColor, 0xFFFFF5F6);
        searchBtn.setOnClickListener(v -> triggerSearch());
        LinearLayout.LayoutParams sBtnParams = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, dp(42));
        sBtnParams.setMarginStart(dp(8));
        searchRow.addView(searchBtn, sBtnParams);

        exploreControls.addView(searchRow, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        filterChipsRow = new LinearLayout(context);
        filterChipsRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams chipsRowLp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        chipsRowLp.topMargin = dp(8);
        for (int i = 0; i < 3; i++) {
            final String sec = EXPLORE_SECTIONS[i];
            TextView chip = makeText(12f, textSecondaryColor, true);
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(dp(12), dp(6), dp(12), dp(6));
            chip.setMinimumHeight(dp(34));
            chip.setOnClickListener(v -> browseRootSection(sec));
            filterChips[i] = chip;
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
            if (i < 2) {
                cp.setMarginEnd(dp(6));
            }
            filterChipsRow.addView(chip, cp);
        }
        exploreControls.addView(filterChipsRow, chipsRowLp);
        contentColumn.addView(exploreControls, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        // Drill-down container header card (Playlist / Channel / Album / Artist)
        containerHeaderCard = new LinearLayout(context);
        containerHeaderCard.setOrientation(LinearLayout.HORIZONTAL);
        containerHeaderCard.setGravity(Gravity.CENTER_VERTICAL);
        containerHeaderCard.setPadding(dp(6), dp(8), dp(10), dp(8));
        containerHeaderCard.setBackground(roundedShape(surfaceHighColor, outlineColor, 14));
        containerHeaderCard.setVisibility(GONE);

        containerBackBtn = makeIconButton(R.drawable.ic_velvet_back, R.string.bridge_back, textColor);
        containerBackBtn.setOnClickListener(v -> navigateBackContainer());
        containerHeaderCard.addView(containerBackBtn, new LinearLayout.LayoutParams(dp(40), dp(40)));

        containerThumb = new ImageView(context);
        containerThumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
        containerThumb.setBackground(roundedShape(surfaceColor, outlineColor, 10));
        containerThumb.setClipToOutline(true);
        LinearLayout.LayoutParams ctLp = new LinearLayout.LayoutParams(dp(46), dp(46));
        ctLp.setMarginEnd(dp(10));
        containerHeaderCard.addView(containerThumb, ctLp);

        LinearLayout containerTextCol = new LinearLayout(context);
        containerTextCol.setOrientation(LinearLayout.VERTICAL);
        containerTitle = makeText(13.5f, textColor, true);
        containerTitle.setMaxLines(1);
        containerTitle.setEllipsize(TextUtils.TruncateAt.END);
        containerSubtitle = makeText(11f, textSecondaryColor, false);
        containerSubtitle.setMaxLines(1);
        containerSubtitle.setEllipsize(TextUtils.TruncateAt.END);
        containerTextCol.addView(containerTitle);
        containerTextCol.addView(containerSubtitle);
        containerHeaderCard.addView(containerTextCol, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));

        containerPlayAllBtn = makeButton(R.string.bridge_play_all, primaryColor, 0xFFFFF5F6);
        containerPlayAllBtn.setTextSize(12f);
        containerPlayAllBtn.setPadding(dp(12), dp(4), dp(12), dp(4));
        containerPlayAllBtn.setOnClickListener(v -> {
            if (currentAppId != null && activeContainer != null && activeContainer.playAllUri != null) {
                VelvetBridgeModels.MediaItem playAll = new VelvetBridgeModels.MediaItem(
                        activeContainer.id, activeContainer.title, activeContainer.subtitle,
                        "", activeContainer.thumbnailUrl, activeContainer.playAllUri, "video");
                listener.onPlayItem(currentAppId, playAll);
                if (!splitTwoColumnsNow) {
                    selectTab(TAB_NOW);
                }
            }
        });
        LinearLayout.LayoutParams paLp = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, dp(36));
        paLp.setMarginStart(dp(6));
        containerHeaderCard.addView(containerPlayAllBtn, paLp);

        LinearLayout.LayoutParams chLp = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        chLp.topMargin = dp(8);
        contentColumn.addView(containerHeaderCard, chLp);

        itemsNote = makeText(12f, textSecondaryColor, false);
        itemsNote.setPadding(dp(4), dp(6), dp(4), dp(2));
        itemsNote.setVisibility(GONE);
        contentColumn.addView(itemsNote, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        itemsScroll = new ScrollView(context);
        itemsList = new LinearLayout(context);
        itemsList.setOrientation(LinearLayout.VERTICAL);
        itemsScroll.addView(itemsList, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams scrollParams = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f);
        scrollParams.topMargin = dp(6);
        contentColumn.addView(itemsScroll, scrollParams);

        bodySplit.addView(contentColumn, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f));

        youtubeView = new VelvetYouTubeView(context, new VelvetYouTubeView.Host() {
            @Override
            public void onCommand(String command) {
                if (currentAppId != null) {
                    listener.onCommand(currentAppId, command);
                }
            }

            @Override
            public void onCommand(String command, long value) {
                if (currentAppId != null) {
                    listener.onCommand(currentAppId, command, value);
                }
            }

            @Override
            public void onCommand(String command, String value) {
                if (currentAppId != null) {
                    listener.onCommand(currentAppId, command, value);
                }
            }

            @Override
            public void onWindowToggle() {
                if (currentAppId != null) {
                    boolean visible = currentAppInfo != null && currentAppInfo.windowVisible;
                    listener.onWindowAction(currentAppId, visible ? "hide" : "show");
                }
            }

            @Override
            public void onExpandToggle() {
                setExpanded(!expanded);
            }

            @Override
            public void onClose() {
                dismiss();
            }

            @Override
            public void onBrowse(String section) {
                if (currentAppId != null) {
                    listener.onBrowse(currentAppId, section);
                }
            }

            @Override
            public void onSearch(String query) {
                if (currentAppId != null) {
                    listener.onSearch(currentAppId, query);
                }
            }

            @Override
            public void onPlayItem(VelvetBridgeModels.MediaItem item) {
                if (currentAppId != null && item != null) {
                    listener.onPlayItem(currentAppId, item);
                }
            }

            @Override
            public void onSearchFocusChanged(boolean focused) {
                listener.onSearchFocusChanged(focused);
            }

            @Override
            public void onVideoSubscriptionNeeded(boolean needed, int maxWidth, int fps) {
                if (needed && currentAppId == VelvetAppId.YOUTUBE) {
                    videoSubscribed = true;
                    subscribedVideoApp = VelvetAppId.YOUTUBE;
                    subscribedVideoMaxW = maxWidth;
                    subscribedVideoFps = fps;
                    listener.onVideoSubscribe(VelvetAppId.YOUTUBE, maxWidth, fps);
                } else if (!needed && videoSubscribed) {
                    videoSubscribed = false;
                    subscribedVideoApp = null;
                    listener.onVideoUnsubscribe();
                }
            }

            @Override
            public void onKeyframeRequested() {
                if (currentAppId == VelvetAppId.YOUTUBE) {
                    listener.onVideoKeyframeRequest(VelvetAppId.YOUTUBE);
                }
            }

            @Override
            public void onEnterStreamPip(Bitmap lastFrame) {
                if (currentAppId == VelvetAppId.YOUTUBE) {
                    listener.onEnterYouTubePip(lastFrame);
                }
            }

            @Override
            public void onVideoFullscreenChanged(boolean fullscreen) {
                youtubeVideoFullscreen = fullscreen;
                applyResponsiveLayout(getWidth(), getHeight());
            }
        });
        youtubeView.setVisibility(GONE);
        card.addView(youtubeView, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f));

        ytMusicView = new VelvetYouTubeMusicView(context, new VelvetYouTubeMusicView.Host() {
            @Override
            public void onCommand(String command) {
                if (currentAppId != null) {
                    listener.onCommand(currentAppId, command);
                }
            }

            @Override
            public void onCommand(String command, long value) {
                if (currentAppId != null) {
                    listener.onCommand(currentAppId, command, value);
                }
            }

            @Override
            public void onCommand(String command, String value) {
                if (currentAppId != null) {
                    listener.onCommand(currentAppId, command, value);
                }
            }

            @Override
            public void onCommand(String command, boolean value) {
                if (currentAppId != null) {
                    listener.onCommand(currentAppId, command, value);
                }
            }

            @Override
            public void onWindowToggle() {
                if (currentAppId != null) {
                    boolean visible = currentAppInfo != null && currentAppInfo.windowVisible;
                    listener.onWindowAction(currentAppId, visible ? "hide" : "show");
                }
            }

            @Override
            public void onExpandToggle() {
                setExpanded(!expanded);
            }

            @Override
            public void onClose() {
                dismiss();
            }

            @Override
            public void onBrowse(String section) {
                if (currentAppId != null) {
                    listener.onBrowse(currentAppId, section);
                }
            }

            @Override
            public void onSearch(String query) {
                if (currentAppId != null) {
                    listener.onSearch(currentAppId, query);
                }
            }

            @Override
            public void onOpenContainer(VelvetBridgeModels.MediaItem item) {
                if (currentAppId != null && item != null) {
                    listener.onOpenContainer(currentAppId, item);
                }
            }

            @Override
            public void onOpenContainerById(String browseId, String kind, String title) {
                if (currentAppId != null && browseId != null && !browseId.isEmpty()) {
                    VelvetBridgeModels.MediaItem dummy = new VelvetBridgeModels.MediaItem(
                            browseId, title != null ? title : "", "", "", null,
                            "https://music.youtube.com/browse/" + browseId,
                            kind != null ? kind : "playlist");
                    listener.onOpenContainer(currentAppId, dummy);
                }
            }

            @Override
            public void onPlayItem(VelvetBridgeModels.MediaItem item) {
                if (currentAppId != null && item != null) {
                    listener.onPlayItem(currentAppId, item);
                }
            }

            @Override
            public void onSearchFocusChanged(boolean focused) {
                listener.onSearchFocusChanged(focused);
            }

            @Override
            public void onVideoSubscriptionNeeded(boolean needed, int maxWidth, int fps) {
                if (needed && currentAppId == VelvetAppId.YOUTUBE_MUSIC) {
                    videoSubscribed = true;
                    subscribedVideoApp = VelvetAppId.YOUTUBE_MUSIC;
                    subscribedVideoMaxW = maxWidth;
                    subscribedVideoFps = fps;
                    listener.onVideoSubscribe(VelvetAppId.YOUTUBE_MUSIC, maxWidth, fps);
                } else if (!needed && videoSubscribed && subscribedVideoApp == VelvetAppId.YOUTUBE_MUSIC) {
                    videoSubscribed = false;
                    subscribedVideoApp = null;
                    listener.onVideoUnsubscribe();
                }
            }
        }, imageClient, thumbnailCache);
        ytMusicView.setVisibility(GONE);
        card.addView(ytMusicView, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f));

        updateFilterChipLabels();
        selectTab(TAB_NOW);
    }

    public boolean isExpanded() {
        return expanded;
    }

    public boolean handleBackPressed() {
        if (getVisibility() != VISIBLE) {
            return false;
        }
        if (isUsingYouTubeView() && youtubeView.handleBackPressed()) {
            return true;
        }
        if (isUsingYtMusicView() && ytMusicView.handleBackPressed()) {
            return true;
        }
        if (activeTab == TAB_EXPLORE && browseStack.size() > 1) {
            navigateBackContainer();
            return true;
        }
        if (expanded) {
            setExpanded(false);
            return true;
        }
        dismiss();
        return true;
    }

    public void showApp(VelvetAppId appId, VelvetBridgeModels.RemoteAppInfo info,
                        VelvetBridgeModels.MediaPlaybackState media, Bitmap artwork) {
        showApp(appId, info, media, artwork, false);
    }

    public void showYouTubeOnWatch(VelvetBridgeModels.RemoteAppInfo info,
                                   VelvetBridgeModels.MediaPlaybackState media, Bitmap artwork) {
        showApp(VelvetAppId.YOUTUBE, info, media, artwork, true);
    }

    private boolean isUsingYouTubeView() {
        return currentAppId == VelvetAppId.YOUTUBE && youtubeView.getVisibility() == VISIBLE;
    }

    private boolean isUsingYtMusicView() {
        return currentAppId == VelvetAppId.YOUTUBE_MUSIC && ytMusicView.getVisibility() == VISIBLE;
    }

    private void showApp(VelvetAppId appId, VelvetBridgeModels.RemoteAppInfo info,
                         VelvetBridgeModels.MediaPlaybackState media, Bitmap artwork,
                         boolean startYouTubeOnWatch) {
        boolean switchedApp = this.currentAppId != appId;
        this.currentAppId = appId;
        this.currentAppInfo = info;
        headerAppIcon.setImageResource(appId.iconRes);
        headerAppName.setText(appId.nameRes);

        if (switchedApp) {
            browseStack.clear();
            activeContainer = null;
            hasLiveVideoFrame = false;
            videoFrameView.setVisibility(GONE);
            videoFrameView.setImageBitmap(null);
            activeExploreSection = "home";
            activeVideoMode = appId == VelvetAppId.YOUTUBE ? "video" : "music";
            canSwitchVideoMode = appId == VelvetAppId.YOUTUBE_MUSIC;
            containerHeaderCard.setVisibility(GONE);
            itemsList.removeAllViews();
        }

        updateFilterChipLabels();
        updateModeToggleUi();

        boolean installed = info != null && info.installed;
        if (!installed) {
            youtubeVideoFullscreen = false;
            youtubeView.onDeactivated();
            youtubeView.setVisibility(GONE);
            ytMusicView.onDeactivated();
            ytMusicView.setVisibility(GONE);
            header.setVisibility(VISIBLE);
            installContainer.setVisibility(VISIBLE);
            controllerRoot.setVisibility(GONE);
            windowToggleBtn.setVisibility(GONE);
            headerStatus.setText(R.string.bridge_app_status_not_installed);
            installTitle.setText(getContext().getString(
                    R.string.bridge_install_title, getContext().getString(appId.nameRes)));
            installHint.setText(appId.installHintRes);
            listener.onYouTubeVisibilityChanged(false);
            setVisibility(VISIBLE);
            applyResponsiveLayout(getWidth(), getHeight());
            syncVideoSubscription();
            return;
        }

        if (appId == VelvetAppId.YOUTUBE) {
            handler.removeCallbacks(tickRunnable);
            header.setVisibility(GONE);
            installContainer.setVisibility(GONE);
            controllerRoot.setVisibility(GONE);
            ytMusicView.onDeactivated();
            ytMusicView.setVisibility(GONE);
            youtubeView.setVisibility(VISIBLE);
            youtubeView.setExpandedState(expanded);
            listener.onYouTubeVisibilityChanged(true);
            setVisibility(VISIBLE);
            applyResponsiveLayout(getWidth(), getHeight());
            youtubeView.onActivated(info, media, artwork, startYouTubeOnWatch);
            return;
        }

        if (appId == VelvetAppId.YOUTUBE_MUSIC) {
            handler.removeCallbacks(tickRunnable);
            youtubeVideoFullscreen = false;
            header.setVisibility(GONE);
            installContainer.setVisibility(GONE);
            controllerRoot.setVisibility(GONE);
            youtubeView.onDeactivated();
            youtubeView.setVisibility(GONE);
            ytMusicView.setVisibility(VISIBLE);
            ytMusicView.setExpandedState(expanded);
            listener.onYouTubeVisibilityChanged(true);
            setVisibility(VISIBLE);
            applyResponsiveLayout(getWidth(), getHeight());
            ytMusicView.onActivated(info, media, artwork);
            return;
        }

        youtubeVideoFullscreen = false;
        youtubeView.onDeactivated();
        youtubeView.setVisibility(GONE);
        ytMusicView.onDeactivated();
        ytMusicView.setVisibility(GONE);
        listener.onYouTubeVisibilityChanged(false);
        header.setVisibility(VISIBLE);
        installContainer.setVisibility(GONE);
        controllerRoot.setVisibility(VISIBLE);
        windowToggleBtn.setVisibility(VISIBLE);
        updateWindowButton(info.windowVisible);
        applyMediaState(media, artwork);

        setVisibility(VISIBLE);
        applyResponsiveLayout(getWidth(), getHeight());
        startTickingIfNeeded();
        syncVideoSubscription();
    }

    public void updateAppInfo(VelvetBridgeModels.RemoteAppInfo info) {
        if (info == null || info.appId != currentAppId) {
            return;
        }
        currentAppInfo = info;
        if (currentAppId == VelvetAppId.YOUTUBE) {
            youtubeView.updateAppInfo(info);
            if (getVisibility() == VISIBLE && info.installed && installContainer.getVisibility() == VISIBLE) {
                showApp(VelvetAppId.YOUTUBE, info, currentMedia, null, false);
            }
            return;
        }
        if (currentAppId == VelvetAppId.YOUTUBE_MUSIC) {
            ytMusicView.updateAppInfo(info);
            if (getVisibility() == VISIBLE && info.installed && installContainer.getVisibility() == VISIBLE) {
                showApp(VelvetAppId.YOUTUBE_MUSIC, info, currentMedia, null, false);
            }
            return;
        }
        if (getVisibility() == VISIBLE && info.installed && installContainer.getVisibility() == VISIBLE) {
            installContainer.setVisibility(GONE);
            controllerRoot.setVisibility(VISIBLE);
            windowToggleBtn.setVisibility(VISIBLE);
        }
        updateWindowButton(info.windowVisible);
    }

    public void applyVideoFrame(VelvetAppId appId, Bitmap frame) {
        if (frame == null || appId != currentAppId || getVisibility() != VISIBLE) {
            return;
        }
        if (currentAppId == VelvetAppId.SPOTIFY) {
            return;
        }
        if (currentAppId == VelvetAppId.YOUTUBE) {
            if (isUsingYouTubeView()) {
                youtubeView.applyVideoFrame(frame);
            }
            return;
        }
        if (currentAppId == VelvetAppId.YOUTUBE_MUSIC) {
            if (isUsingYtMusicView()) {
                ytMusicView.applyVideoFrame(frame);
            } else if ("video".equalsIgnoreCase(activeVideoMode)) {
                hasLiveVideoFrame = true;
                videoFrameView.setImageBitmap(frame);
                videoFrameView.setVisibility(VISIBLE);
            }
            return;
        }
    }

    public void applyVideoH264(VelvetAppId appId, byte[] packet, int offset, int length, int width, int height, boolean keyFrame) {
        if (appId == VelvetAppId.YOUTUBE && getVisibility() == VISIBLE && isUsingYouTubeView()) {
            youtubeView.applyH264Packet(packet, offset, length, width, height, keyFrame);
        }
    }

    public void applyMediaState(VelvetBridgeModels.MediaPlaybackState state, Bitmap artwork) {
        if (state == null || (currentAppId != null && state.appId != currentAppId)) {
            return;
        }
        currentMedia = state;
        if (currentAppId == VelvetAppId.YOUTUBE) {
            if (isUsingYouTubeView()) {
                youtubeView.applyMediaState(state, artwork);
            }
            return;
        }
        if (currentAppId == VelvetAppId.YOUTUBE_MUSIC && isUsingYtMusicView()) {
            ytMusicView.applyMediaState(state, artwork);
            return;
        }

        if (currentAppId == VelvetAppId.YOUTUBE_MUSIC) {
            if (state.videoMode != null && !state.videoMode.isEmpty()) {
                activeVideoMode = state.videoMode;
            }
            canSwitchVideoMode = state.canSwitchVideoMode || true;
            updateModeToggleUi();
            syncVideoSubscription();
        } else if (currentAppId == VelvetAppId.YOUTUBE) {
            activeVideoMode = "video";
            updateModeToggleUi();
        }

        boolean playing = state.isPlaying();
        headerStatus.setText(playing ? R.string.bridge_playing_on_pc : R.string.bridge_paused_on_pc);
        trackTitle.setText(state.title.isEmpty() ? getContext().getString(R.string.bridge_nothing_playing) : state.title);
        String sub = state.artist;
        if (!state.album.isEmpty()) {
            sub = sub.isEmpty() ? state.album : sub + " · " + state.album;
        }
        trackArtist.setText(sub);
        trackArtist.setVisibility(sub.isEmpty() ? GONE : VISIBLE);

        if (artwork != null) {
            artworkView.setTag(null);
            artworkView.setImageBitmap(artwork);
            artworkView.setPadding(0, 0, 0, 0);
        } else if (state.artworkUrl != null && !state.artworkUrl.isEmpty()) {
            loadThumbnailInto(
                    artworkView,
                    state.artworkUrl,
                    currentAppId != null ? currentAppId.iconRes : R.drawable.ic_velvet_apps,
                    28);
        } else if (state.artworkHash == null || state.artworkHash.isEmpty()) {
            artworkView.setTag(null);
            artworkView.setImageResource(currentAppId != null ? currentAppId.iconRes : R.drawable.ic_velvet_apps);
            artworkView.setPadding(dp(28), dp(28), dp(28), dp(28));
        }

        playPauseBtn.setImageResource(playing ? R.drawable.ic_velvet_pause : R.drawable.ic_velvet_play);
        playPauseBtn.setContentDescription(getContext().getString(
                playing ? R.string.bridge_cd_pause : R.string.bridge_cd_play));

        shuffleBtn.setColorFilter(state.shuffle ? primaryColor : textSecondaryColor);
        repeatBtn.setColorFilter(!"none".equalsIgnoreCase(state.repeat) ? primaryColor : textSecondaryColor);
        likeBtn.setColorFilter(state.liked ? primaryColor : textSecondaryColor);
        skipAdButton.setVisibility(state.canSkipAd ? VISIBLE : GONE);

        if (!seeking) {
            long est = state.estimatePositionMs(System.currentTimeMillis());
            positionText.setText(formatTime(est));
            durationText.setText(formatTime(state.durationMs));
            if (state.durationMs > 0L) {
                progressBar.setProgress((int) Math.min(1000L, Math.round((est * 1000.0) / state.durationMs)));
            } else {
                progressBar.setProgress(0);
            }
        }

        if (!adjustingVolume) {
            volumeBar.setProgress(state.volume);
            volumeValueText.setText(state.volume + "%");
        }
        muteBtn.setImageResource(state.muted || state.volume == 0
                ? R.drawable.ic_velvet_volume_mute : R.drawable.ic_velvet_volume);
        muteBtn.setColorFilter(state.muted ? primaryColor : textColor);

        startTickingIfNeeded();
    }

    public void showItems(VelvetBridgeModels.AppItemsPayload payload) {
        if (payload == null || payload.appId != currentAppId) {
            return;
        }
        if (isUsingYouTubeView()) {
            youtubeView.showItems(payload);
            return;
        }
        if (isUsingYtMusicView()) {
            ytMusicView.showItems(payload);
            return;
        }
        itemsList.removeAllViews();
        itemsScroll.scrollTo(0, 0);

        if (payload.container != null) {
            activeContainer = payload.container;
            containerHeaderCard.setVisibility(VISIBLE);
            containerTitle.setText(payload.container.title);
            containerSubtitle.setText(payload.container.subtitle);
            containerSubtitle.setVisibility(payload.container.subtitle.isEmpty() ? GONE : VISIBLE);
            containerPlayAllBtn.setVisibility(payload.container.playAllUri != null && !payload.container.playAllUri.isEmpty() ? VISIBLE : GONE);
            loadThumbnailInto(containerThumb, payload.container.thumbnailUrl,
                    currentAppId != null ? currentAppId.iconRes : R.drawable.ic_velvet_apps, 10);
        } else {
            activeContainer = null;
            containerHeaderCard.setVisibility(GONE);
        }

        if (payload.note != null && !payload.note.isEmpty()) {
            itemsNote.setText(payload.note);
            itemsNote.setVisibility(VISIBLE);
        } else {
            itemsNote.setVisibility(GONE);
        }

        if (payload.items.isEmpty()) {
            TextView empty = makeText(13f, textSecondaryColor, false);
            empty.setText(R.string.bridge_empty_items);
            empty.setPadding(dp(8), dp(14), dp(8), dp(14));
            itemsList.addView(empty);
            return;
        }

        int fallbackIcon = currentAppId != null ? currentAppId.iconRes : R.drawable.ic_velvet_apps;

        for (final VelvetBridgeModels.MediaItem item : payload.items) {
            boolean isContainer = item.isContainer();
            boolean wideThumb = currentAppId == VelvetAppId.YOUTUBE && !isContainer;
            int thumbW = dp(wideThumb ? 92 : 52);
            int thumbH = dp(52);

            LinearLayout row = new LinearLayout(getContext());
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(8), dp(8), dp(10), dp(8));
            row.setMinimumHeight(dp(64));
            row.setBackground(new RippleDrawable(
                    ColorStateList.valueOf(rippleColor),
                    roundedShape(surfaceHighColor, outlineColor, 14),
                    roundedShape(Color.WHITE, Color.TRANSPARENT, 14)));
            row.setOnClickListener(v -> handleItemClick(item, fallbackIcon));

            ImageView thumb = new ImageView(getContext());
            thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
            int radius = "channel".equalsIgnoreCase(item.kind) || "artist".equalsIgnoreCase(item.kind) ? 999 : 10;
            thumb.setBackground(roundedShape(surfaceColor, outlineColor, radius));
            thumb.setClipToOutline(true);
            LinearLayout.LayoutParams thumbParams = new LinearLayout.LayoutParams(thumbW, thumbH);
            thumbParams.setMarginEnd(dp(10));
            row.addView(thumb, thumbParams);
            loadThumbnailInto(thumb, item.thumbnailUrl, fallbackIcon, 12);

            LinearLayout textCol = new LinearLayout(getContext());
            textCol.setOrientation(LinearLayout.VERTICAL);

            TextView title = makeText(13.5f, textColor, true);
            title.setText(item.title);
            title.setMaxLines(2);
            title.setEllipsize(TextUtils.TruncateAt.END);
            textCol.addView(title);

            String meta = item.subtitle;
            if (!item.duration.isEmpty()) {
                meta = meta.isEmpty() ? item.duration : meta + " · " + item.duration;
            }
            if (isContainer) {
                String badge = getKindLabel(item.kind);
                meta = meta.isEmpty() ? badge : badge + " · " + meta;
            }
            if (!meta.isEmpty()) {
                TextView sub = makeText(11.5f, textSecondaryColor, false);
                sub.setText(meta);
                sub.setMaxLines(1);
                sub.setEllipsize(TextUtils.TruncateAt.END);
                LinearLayout.LayoutParams subParams = new LinearLayout.LayoutParams(
                        LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
                subParams.topMargin = dp(2);
                textCol.addView(sub, subParams);
            }

            row.addView(textCol, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));

            if (isContainer) {
                ImageView chevron = new ImageView(getContext());
                chevron.setImageResource(R.drawable.ic_stream_menu_chevron);
                chevron.setAlpha(0.6f);
                LinearLayout.LayoutParams chP = new LinearLayout.LayoutParams(dp(16), dp(16));
                chP.setMarginStart(dp(6));
                row.addView(chevron, chP);
            }

            LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
                    LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
            rowParams.bottomMargin = dp(8);
            itemsList.addView(row, rowParams);
        }
    }

    private void handleItemClick(VelvetBridgeModels.MediaItem item, int fallbackIcon) {
        if (currentAppId == null || item == null) {
            return;
        }
        if (item.isContainer()) {
            browseStack.push(new BrowseNode("container", null, item));
            showLoading();
            listener.onOpenContainer(currentAppId, item);
            return;
        }

        // Optimistic feedback while PC starts playback
        trackTitle.setText(item.title);
        trackArtist.setText(item.subtitle);
        trackArtist.setVisibility(item.subtitle.isEmpty() ? GONE : VISIBLE);
        headerStatus.setText(R.string.bridge_loading);
        hasLiveVideoFrame = false;
        videoFrameView.setVisibility(GONE);
        if (item.thumbnailUrl != null && !item.thumbnailUrl.isEmpty()) {
            loadThumbnailInto(artworkView, item.thumbnailUrl, fallbackIcon, 28);
        }
        listener.onPlayItem(currentAppId, item);
        if (!splitTwoColumnsNow) {
            selectTab(TAB_NOW);
        }
    }

    private void browseRootSection(String section) {
        activeExploreSection = section;
        browseStack.clear();
        browseStack.push(new BrowseNode(section, null, null));
        activeContainer = null;
        containerHeaderCard.setVisibility(GONE);
        updateFilterChipStyles();
        if (currentAppId != null) {
            showLoading();
            listener.onBrowse(currentAppId, section);
        }
    }

    private void navigateBackContainer() {
        if (browseStack.size() > 1) {
            browseStack.pop();
        }
        BrowseNode prev = browseStack.peek();
        if (prev == null || currentAppId == null) {
            containerHeaderCard.setVisibility(GONE);
            return;
        }
        showLoading();
        if (prev.containerItem != null) {
            listener.onOpenContainer(currentAppId, prev.containerItem);
        } else if (prev.query != null && !prev.query.isEmpty()) {
            containerHeaderCard.setVisibility(GONE);
            listener.onSearch(currentAppId, prev.query);
        } else {
            containerHeaderCard.setVisibility(GONE);
            listener.onBrowse(currentAppId, prev.section != null ? prev.section : "home");
        }
    }

    private void switchVideoMode(String mode) {
        if (currentAppId != VelvetAppId.YOUTUBE_MUSIC) {
            return;
        }
        activeVideoMode = mode;
        if (!"video".equals(mode)) {
            hasLiveVideoFrame = false;
            videoFrameView.setVisibility(GONE);
        }
        updateModeToggleUi();
        listener.onCommand(currentAppId, "set_video_mode", mode);
        syncVideoSubscription();
    }

    private void updateModeToggleUi() {
        boolean show = currentAppId == VelvetAppId.YOUTUBE_MUSIC;
        modeToggleRow.setVisibility(show ? VISIBLE : GONE);
        if (!show) return;

        boolean isVideo = "video".equalsIgnoreCase(activeVideoMode);
        modeMusicBtn.setTextColor(!isVideo ? onPrimaryTextColor : textSecondaryColor);
        modeMusicBtn.setBackground(!isVideo ? roundedShape(primaryContainerColor, Color.TRANSPARENT, 999) : null);
        modeVideoBtn.setTextColor(isVideo ? onPrimaryTextColor : textSecondaryColor);
        modeVideoBtn.setBackground(isVideo ? roundedShape(primaryContainerColor, Color.TRANSPARENT, 999) : null);
    }

    private void updateFilterChipLabels() {
        filterChips[0].setText(R.string.bridge_chip_home);
        filterChips[1].setText(R.string.bridge_chip_playlists);
        filterChips[2].setText(currentAppId == VelvetAppId.YOUTUBE_MUSIC
                ? R.string.bridge_chip_artists : R.string.bridge_chip_channels);
        updateFilterChipStyles();
    }

    private void updateFilterChipStyles() {
        for (int i = 0; i < 3; i++) {
            boolean selected = EXPLORE_SECTIONS[i].equals(activeExploreSection);
            filterChips[i].setTextColor(selected ? onPrimaryTextColor : textSecondaryColor);
            filterChips[i].setBackground(selected
                    ? roundedShape(primaryContainerColor, primaryColor, 999)
                    : roundedShape(surfaceHighColor, outlineColor, 999));
        }
    }

    private void syncVideoSubscription() {
        boolean playerVisible = getVisibility() == VISIBLE
                && installContainer.getVisibility() != VISIBLE
                && (splitTwoColumnsNow || activeTab == TAB_NOW);
        boolean wantsVideo = playerVisible && (currentAppId == VelvetAppId.YOUTUBE
                || (currentAppId == VelvetAppId.YOUTUBE_MUSIC && "video".equalsIgnoreCase(activeVideoMode)));

        if (wantsVideo && currentAppId != null) {
            int maxW = expanded ? 720 : 540;
            int fps = expanded ? 15 : 12;
            if (!videoSubscribed || subscribedVideoApp != currentAppId
                    || subscribedVideoMaxW != maxW || subscribedVideoFps != fps) {
                subscribedVideoApp = currentAppId;
                subscribedVideoMaxW = maxW;
                subscribedVideoFps = fps;
                videoSubscribed = true;
                listener.onVideoSubscribe(currentAppId, maxW, fps);
            }
            if (hasLiveVideoFrame) {
                videoFrameView.setVisibility(VISIBLE);
            }
        } else {
            if (videoSubscribed) {
                videoSubscribed = false;
                subscribedVideoApp = null;
                listener.onVideoUnsubscribe();
            }
            videoFrameView.setVisibility(GONE);
        }
    }

    public void setExpanded(boolean expanded) {
        if (this.expanded == expanded) {
            return;
        }
        this.expanded = expanded;
        expandBtn.setImageResource(expanded ? R.drawable.ic_velvet_collapse : R.drawable.ic_velvet_expand);
        expandBtn.setContentDescription(getContext().getString(
                expanded ? R.string.bridge_cd_collapse : R.string.bridge_cd_expand));
        youtubeView.setExpandedState(expanded);
        ytMusicView.setExpandedState(expanded);
        listener.onExpandedChanged(expanded);
        applyResponsiveLayout(getWidth(), getHeight());
        if (!isUsingYouTubeView() && !isUsingYtMusicView()) {
            syncVideoSubscription();
        }
    }

    public void dismiss() {
        handler.removeCallbacks(tickRunnable);
        youtubeVideoFullscreen = false;
        youtubeView.onDeactivated();
        ytMusicView.onDeactivated();
        if (videoSubscribed) {
            videoSubscribed = false;
            subscribedVideoApp = null;
            listener.onVideoUnsubscribe();
        }
        hideKeyboard();
        boolean wasExpanded = expanded;
        expanded = false;
        expandBtn.setImageResource(R.drawable.ic_velvet_expand);
        youtubeView.setExpandedState(false);
        ytMusicView.setExpandedState(false);
        setVisibility(GONE);
        listener.onYouTubeVisibilityChanged(false);
        if (wasExpanded) {
            listener.onExpandedChanged(false);
        }
        listener.onClosed();
    }

    /**
     * Dismisses the controller overlay while keeping the active video subscription alive so
     * the floating in-stream YouTube PiP can seamlessly take over.
     */
    public void dismissForPip() {
        handler.removeCallbacks(tickRunnable);
        youtubeVideoFullscreen = false;
        youtubeView.onDeactivated();
        videoSubscribed = false;
        subscribedVideoApp = null;
        hideKeyboard();
        boolean wasExpanded = expanded;
        expanded = false;
        expandBtn.setImageResource(R.drawable.ic_velvet_expand);
        youtubeView.setExpandedState(false);
        setVisibility(GONE);
        listener.onYouTubeVisibilityChanged(false);
        if (wasExpanded) {
            listener.onExpandedChanged(false);
        }
    }

    public void onParentConfigurationChanged() {
        post(() -> applyResponsiveLayout(getWidth(), getHeight()));
    }

    @Override
    public WindowInsets onApplyWindowInsets(WindowInsets windowInsets) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Insets edges = windowInsets.getInsets(WindowInsets.Type.systemBars()
                    | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
            safeInsets.set(edges.left, edges.top, edges.right, edges.bottom);
        } else {
            safeInsets.set(windowInsets.getSystemWindowInsetLeft(), windowInsets.getSystemWindowInsetTop(),
                    windowInsets.getSystemWindowInsetRight(), windowInsets.getSystemWindowInsetBottom());
        }
        applyResponsiveLayout(getWidth(), getHeight());
        return windowInsets;
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w != lastWidth || h != lastHeight) {
            lastWidth = w;
            lastHeight = h;
            applyResponsiveLayout(w, h);
        }
    }

    private void applyResponsiveLayout(int w, int h) {
        if (w <= 0 || h <= 0) {
            return;
        }
        boolean landscape = w > h;
        LayoutParams cardParams = (LayoutParams) card.getLayoutParams();
        boolean ytMode = isUsingYouTubeView();
        boolean ytmMode = isUsingYtMusicView();
        boolean fullCustomMode = ytMode || ytmMode;

        if (ytMode && youtubeVideoFullscreen) {
            scrimView.setVisibility(GONE);
            card.setBackgroundColor(Color.BLACK);
            card.setClipToOutline(false);
            card.setPadding(0, 0, 0, 0);
            cardParams.width = LayoutParams.MATCH_PARENT;
            cardParams.height = LayoutParams.MATCH_PARENT;
            cardParams.setMargins(0, 0, 0, 0);
            cardParams.gravity = Gravity.CENTER;
            card.setLayoutParams(cardParams);
            youtubeView.onViewportSizeChanged(w, h);
            return;
        }

        int customBg = ytmMode ? 0xFF030303 : 0xFF0F0F0F;
        if (expanded) {
            scrimView.setVisibility(GONE);
            card.setBackgroundColor(fullCustomMode ? customBg : bgDark);
            card.setClipToOutline(false);
            if (fullCustomMode) {
                card.setPadding(safeInsets.left, safeInsets.top, safeInsets.right, safeInsets.bottom);
            } else {
                card.setPadding(
                        safeInsets.left + dp(14),
                        safeInsets.top + dp(10),
                        safeInsets.right + dp(14),
                        safeInsets.bottom + dp(12));
            }
            cardParams.width = LayoutParams.MATCH_PARENT;
            cardParams.height = LayoutParams.MATCH_PARENT;
            cardParams.setMargins(0, 0, 0, 0);
            cardParams.gravity = Gravity.CENTER;
        } else {
            scrimView.setVisibility(VISIBLE);
            if (fullCustomMode) {
                card.setBackground(roundedShape(customBg, 0xFF282828, 24));
                card.setClipToOutline(true);
                card.setPadding(0, 0, 0, 0);
            } else {
                card.setBackground(roundedShape(surfaceColor, outlineColor, 24));
                card.setClipToOutline(false);
                card.setPadding(dp(14), dp(10), dp(14), dp(12));
            }
            int availW = Math.max(dp(280), w - safeInsets.left - safeInsets.right - dp(20));
            int availH = Math.max(dp(300), h - safeInsets.top - safeInsets.bottom - dp(20));
            cardParams.width = Math.min(availW, landscape ? dp(700) : dp(420));
            cardParams.height = Math.min(availH, landscape ? dp(370) : (fullCustomMode ? dp(660) : dp(600)));
            cardParams.setMargins(safeInsets.left, safeInsets.top, safeInsets.right, safeInsets.bottom);
            cardParams.gravity = Gravity.CENTER;
        }
        card.setLayoutParams(cardParams);

        if (fullCustomMode) {
            int innerW = cardParams.width == LayoutParams.MATCH_PARENT
                    ? Math.max(0, w - card.getPaddingLeft() - card.getPaddingRight())
                    : Math.max(0, cardParams.width - card.getPaddingLeft() - card.getPaddingRight());
            int innerH = cardParams.height == LayoutParams.MATCH_PARENT
                    ? Math.max(0, h - card.getPaddingTop() - card.getPaddingBottom())
                    : Math.max(0, cardParams.height - card.getPaddingTop() - card.getPaddingBottom());
            if (ytMode) {
                youtubeView.onViewportSizeChanged(innerW, innerH);
            } else {
                ytMusicView.onViewportSizeChanged(innerW, innerH);
            }
            return;
        }

        boolean split = landscape && (expanded || w >= dp(600));
        splitTwoColumnsNow = split;
        bodySplit.setOrientation(split ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);

        int mediaW;
        int mediaH;
        boolean videoSurface = currentAppId == VelvetAppId.YOUTUBE
                || (currentAppId == VelvetAppId.YOUTUBE_MUSIC && "video".equalsIgnoreCase(activeVideoMode));
        if (split) {
            mediaW = expanded ? dp(320) : dp(224);
            mediaH = videoSurface ? Math.round(mediaW * 9f / 16f) : dp(expanded ? 172 : 116);
        } else {
            mediaW = expanded ? dp(320) : dp(256);
            mediaH = videoSurface ? Math.round(mediaW * 9f / 16f) : dp(expanded ? 210 : 168);
        }
        LinearLayout.LayoutParams mfLp = (LinearLayout.LayoutParams) mediaFrame.getLayoutParams();
        mfLp.width = mediaW;
        mfLp.height = mediaH;
        mediaFrame.setLayoutParams(mfLp);

        if (split) {
            playerColumn.setVisibility(VISIBLE);
            contentColumn.setVisibility(VISIBLE);
            LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f);
            pLp.setMarginEnd(dp(12));
            playerColumn.setLayoutParams(pLp);
            contentColumn.setLayoutParams(new LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1.05f));
            exploreControls.setVisibility(activeTab == TAB_QUEUE ? GONE : VISIBLE);
        } else {
            playerColumn.setLayoutParams(new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
            contentColumn.setLayoutParams(new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f));
            playerColumn.setVisibility(activeTab == TAB_NOW ? VISIBLE : GONE);
            contentColumn.setVisibility(activeTab == TAB_NOW ? GONE : VISIBLE);
            exploreControls.setVisibility(activeTab == TAB_EXPLORE ? VISIBLE : GONE);
        }
        syncVideoSubscription();
    }

    private void selectTab(int tabIndex) {
        activeTab = tabIndex;
        for (int i = 0; i < tabButtons.length; i++) {
            boolean selected = i == tabIndex;
            tabButtons[i].setTextColor(selected ? onPrimaryTextColor : textSecondaryColor);
            tabButtons[i].setBackground(selected ? roundedShape(primaryContainerColor, Color.TRANSPARENT, 11) : null);
        }

        if (tabIndex != TAB_EXPLORE) {
            hideKeyboard();
        }

        if (currentAppId != null) {
            if (tabIndex == TAB_EXPLORE) {
                if (browseStack.isEmpty()) {
                    browseRootSection(activeExploreSection);
                }
            } else if (tabIndex == TAB_QUEUE) {
                containerHeaderCard.setVisibility(GONE);
                showLoading();
                listener.onBrowse(currentAppId, "queue");
            }
        }

        applyResponsiveLayout(getWidth(), getHeight());
    }

    private void showLoading() {
        itemsList.removeAllViews();
        itemsNote.setVisibility(GONE);
        TextView loading = makeText(13f, textSecondaryColor, false);
        loading.setText(R.string.bridge_loading);
        loading.setPadding(dp(8), dp(14), dp(8), dp(14));
        itemsList.addView(loading);
    }

    private void triggerSearch() {
        String q = searchInput.getText() != null ? searchInput.getText().toString().trim() : "";
        if (q.isEmpty() || currentAppId == null) {
            return;
        }
        hideKeyboard();
        activeContainer = null;
        containerHeaderCard.setVisibility(GONE);
        browseStack.clear();
        browseStack.push(new BrowseNode("search", q, null));
        showLoading();
        listener.onSearch(currentAppId, q);
    }

    private void hideKeyboard() {
        searchInput.clearFocus();
        InputMethodManager imm = (InputMethodManager) getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.hideSoftInputFromWindow(searchInput.getWindowToken(), 0);
        }
    }

    private void loadThumbnailInto(ImageView view, String url, int fallbackRes, int fallbackPaddingDp) {
        if (url == null || url.isEmpty() || !url.startsWith("http")) {
            view.setTag(null);
            view.setImageResource(fallbackRes);
            int pad = dp(fallbackPaddingDp);
            view.setPadding(pad, pad, pad, pad);
            return;
        }

        Bitmap cached = thumbnailCache.get(url);
        if (cached != null) {
            view.setTag(url);
            view.setImageBitmap(cached);
            view.setPadding(0, 0, 0, 0);
            return;
        }

        view.setTag(url);
        view.setImageResource(fallbackRes);
        int pad = dp(fallbackPaddingDp);
        view.setPadding(pad, pad, pad, pad);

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
                        thumbnailCache.put(url, bmp);
                        handler.post(() -> {
                            if (url.equals(view.getTag())) {
                                view.setImageBitmap(bmp);
                                view.setPadding(0, 0, 0, 0);
                            }
                        });
                    }
                }
            }
        });
    }

    private String getKindLabel(String kind) {
        if ("playlist".equalsIgnoreCase(kind)) return getContext().getString(R.string.bridge_kind_playlist);
        if ("album".equalsIgnoreCase(kind)) return getContext().getString(R.string.bridge_kind_album);
        if ("channel".equalsIgnoreCase(kind)) return getContext().getString(R.string.bridge_kind_channel);
        if ("artist".equalsIgnoreCase(kind)) return getContext().getString(R.string.bridge_kind_artist);
        return "";
    }

    private void updateWindowButton(boolean visible) {
        windowToggleBtn.setColorFilter(visible ? primaryColor : textColor);
        windowToggleBtn.setContentDescription(getContext().getString(
                visible ? R.string.bridge_cd_window_hide : R.string.bridge_cd_window_show));
    }

    private void sendSimple(String cmd) {
        if (currentAppId != null) {
            listener.onCommand(currentAppId, cmd);
        }
    }

    private void startTickingIfNeeded() {
        handler.removeCallbacks(tickRunnable);
        if (getVisibility() == VISIBLE && currentMedia != null && currentMedia.isPlaying()) {
            handler.postDelayed(tickRunnable, 500L);
        }
    }

    private TextView makeText(float sizeSp, int color, boolean medium) {
        TextView tv = new TextView(getContext());
        tv.setTextSize(sizeSp);
        tv.setTextColor(color);
        if (medium) tv.setTypeface(mediumTypeface);
        return tv;
    }

    private ImageButton makeIconButton(int iconRes, int cdRes, int tint) {
        ImageButton btn = new ImageButton(getContext());
        btn.setImageResource(iconRes);
        btn.setColorFilter(tint);
        btn.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        btn.setPadding(dp(9), dp(9), dp(9), dp(9));
        btn.setContentDescription(getContext().getString(cdRes));
        btn.setBackground(new RippleDrawable(
                ColorStateList.valueOf(rippleColor),
                null,
                roundedShape(Color.WHITE, Color.TRANSPARENT, 999)));
        return btn;
    }

    private Button makeButton(int textRes, int bg, int fg) {
        Button btn = new Button(getContext());
        btn.setText(textRes);
        btn.setAllCaps(false);
        btn.setTextColor(fg);
        btn.setTypeface(mediumTypeface);
        btn.setBackground(new RippleDrawable(
                ColorStateList.valueOf(rippleColor),
                roundedShape(bg, Color.TRANSPARENT, 14),
                roundedShape(Color.WHITE, Color.TRANSPARENT, 14)));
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

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private static String formatTime(long ms) {
        long totalSec = Math.max(0L, ms / 1000L);
        long hours = totalSec / 3600L;
        long mins = (totalSec % 3600L) / 60L;
        long secs = totalSec % 60L;
        if (hours > 0L) {
            return String.format(Locale.US, "%d:%02d:%02d", hours, mins, secs);
        }
        return String.format(Locale.US, "%d:%02d", mins, secs);
    }
}
