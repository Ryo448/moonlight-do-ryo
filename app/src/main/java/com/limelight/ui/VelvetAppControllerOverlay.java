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
import android.text.TextUtils;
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
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/**
 * Native Velvet Material 3 remote controller for YouTube, Spotify and YouTube Music running on the PC.
 * Supports compact overlay & fullscreen mode, portrait & landscape responsive layouts, spectator mode,
 * local progress interpolation (minimal network traffic), and isolated per-app WASAPI volume.
 */
public final class VelvetAppControllerOverlay extends FrameLayout {
    public interface Listener {
        void onCommand(VelvetAppId appId, String command);
        void onCommand(VelvetAppId appId, String command, long value);
        void onCommand(VelvetAppId appId, String command, boolean value);
        void onWindowAction(VelvetAppId appId, String action);
        void onOpenInstallPage(VelvetAppId appId);
        void onRecheckApps();
        void onBrowse(VelvetAppId appId, String section);
        void onSearch(VelvetAppId appId, String query);
        void onPlayItem(VelvetAppId appId, VelvetBridgeModels.MediaItem item);
        void onExpandedChanged(boolean expanded);
        void onSearchFocusChanged(boolean focused);
        void onClosed();
    }

    private static final int TAB_NOW = 0;
    private static final int TAB_EXPLORE = 1;
    private static final int TAB_SEARCH = 2;
    private static final int TAB_QUEUE = 3;

    private final Listener listener;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Rect safeInsets = new Rect();
    private final LruCache<String, Bitmap> thumbnailCache = new LruCache<>(48);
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

    private final ImageView artworkView;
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
    private final TextView[] tabButtons = new TextView[4];
    private final LinearLayout searchRow;
    private final EditText searchInput;
    private final Button searchBtn;
    private final TextView itemsNote;
    private final ScrollView itemsScroll;
    private final LinearLayout itemsList;

    private VelvetAppId currentAppId;
    private VelvetBridgeModels.RemoteAppInfo currentAppInfo;
    private VelvetBridgeModels.MediaPlaybackState currentMedia;
    private boolean expanded;
    private boolean seeking;
    private boolean adjustingVolume;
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
        card.setPadding(dp(16), dp(12), dp(16), dp(14));
        addView(card, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        // Header
        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        headerAppIcon = new ImageView(context);
        header.addView(headerAppIcon, new LinearLayout.LayoutParams(dp(28), dp(28)));

        LinearLayout headerText = new LinearLayout(context);
        headerText.setOrientation(LinearLayout.VERTICAL);
        headerAppName = makeText(16f, textColor, true);
        headerStatus = makeText(12f, textSecondaryColor, false);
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
        header.addView(windowToggleBtn, new LinearLayout.LayoutParams(dp(44), dp(44)));

        expandBtn = makeIconButton(R.drawable.ic_velvet_expand, R.string.bridge_cd_expand, textColor);
        expandBtn.setOnClickListener(v -> setExpanded(!expanded));
        header.addView(expandBtn, new LinearLayout.LayoutParams(dp(44), dp(44)));

        closeBtn = makeIconButton(R.drawable.ic_velvet_close, R.string.bridge_cd_close, textColor);
        closeBtn.setOnClickListener(v -> dismiss());
        header.addView(closeBtn, new LinearLayout.LayoutParams(dp(44), dp(44)));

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
        LinearLayout.LayoutParams openParams = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, dp(48));
        openParams.topMargin = dp(18);
        installContainer.addView(installOpenBtn, openParams);

        installRecheckBtn = makeButton(R.string.bridge_install_recheck, surfaceHighColor, textColor);
        installRecheckBtn.setOnClickListener(v -> listener.onRecheckApps());
        LinearLayout.LayoutParams recheckParams = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, dp(48));
        recheckParams.topMargin = dp(8);
        installContainer.addView(installRecheckBtn, recheckParams);

        card.addView(installContainer, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        // Installed controller root
        controllerRoot = new LinearLayout(context);
        controllerRoot.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams rootParams = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, 0, 1f);
        rootParams.topMargin = dp(10);
        card.addView(controllerRoot, rootParams);

        // Tab bar
        tabBar = new LinearLayout(context);
        tabBar.setOrientation(LinearLayout.HORIZONTAL);
        tabBar.setPadding(dp(3), dp(3), dp(3), dp(3));
        tabBar.setBackground(roundedShape(surfaceHighColor, outlineColor, 14));
        int[] tabLabels = {
                R.string.bridge_tab_now,
                R.string.bridge_tab_explore,
                R.string.bridge_tab_search,
                R.string.bridge_tab_queue
        };
        for (int i = 0; i < 4; i++) {
            final int tabIdx = i;
            TextView tab = makeText(12.5f, textSecondaryColor, true);
            tab.setText(tabLabels[i]);
            tab.setGravity(Gravity.CENTER);
            tab.setMinimumHeight(dp(38));
            tab.setOnClickListener(v -> selectTab(tabIdx));
            tabButtons[i] = tab;
            tabBar.addView(tab, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        }
        controllerRoot.addView(tabBar, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        // Split body (stacks vertically in portrait, side-by-side in expanded landscape)
        bodySplit = new LinearLayout(context);
        bodySplit.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams splitParams = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, 0, 1f);
        splitParams.topMargin = dp(12);
        controllerRoot.addView(bodySplit, splitParams);

        // Player column
        playerColumn = new LinearLayout(context);
        playerColumn.setOrientation(LinearLayout.VERTICAL);
        playerColumn.setGravity(Gravity.CENTER_HORIZONTAL);

        artworkView = new ImageView(context);
        artworkView.setScaleType(ImageView.ScaleType.CENTER_CROP);
        artworkView.setBackground(roundedShape(surfaceHighColor, outlineColor, 18));
        artworkView.setClipToOutline(true);
        LinearLayout.LayoutParams artParams = new LinearLayout.LayoutParams(dp(128), dp(128));
        playerColumn.addView(artworkView, artParams);

        trackTitle = makeText(16f, textColor, true);
        trackTitle.setGravity(Gravity.CENTER);
        trackTitle.setMaxLines(2);
        trackTitle.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        titleParams.topMargin = dp(10);
        playerColumn.addView(trackTitle, titleParams);

        trackArtist = makeText(13f, textSecondaryColor, false);
        trackArtist.setGravity(Gravity.CENTER);
        trackArtist.setMaxLines(1);
        trackArtist.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams artistParams = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        artistParams.topMargin = dp(2);
        playerColumn.addView(trackArtist, artistParams);

        skipAdButton = makeButton(R.string.bridge_skip_ad, primaryContainerColor, onPrimaryTextColor);
        skipAdButton.setVisibility(GONE);
        skipAdButton.setOnClickListener(v -> {
            if (currentAppId != null) {
                listener.onCommand(currentAppId, "skip_ad");
            }
        });
        LinearLayout.LayoutParams skipParams = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, dp(40));
        skipParams.topMargin = dp(8);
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
        progParams.topMargin = dp(10);
        playerColumn.addView(progressBar, progParams);

        LinearLayout timesRow = new LinearLayout(context);
        timesRow.setOrientation(LinearLayout.HORIZONTAL);
        positionText = makeText(11.5f, textSecondaryColor, false);
        positionText.setTypeface(monoTypeface);
        durationText = makeText(11.5f, textSecondaryColor, false);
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

        controlsRow.addView(shuffleBtn, new LinearLayout.LayoutParams(dp(44), dp(44)));
        controlsRow.addView(prevBtn, new LinearLayout.LayoutParams(dp(48), dp(48)));
        LinearLayout.LayoutParams ppParams = new LinearLayout.LayoutParams(dp(56), dp(56));
        ppParams.setMargins(dp(8), 0, dp(8), 0);
        controlsRow.addView(playPauseBtn, ppParams);
        controlsRow.addView(nextBtn, new LinearLayout.LayoutParams(dp(48), dp(48)));
        controlsRow.addView(repeatBtn, new LinearLayout.LayoutParams(dp(44), dp(44)));
        controlsRow.addView(likeBtn, new LinearLayout.LayoutParams(dp(44), dp(44)));

        LinearLayout.LayoutParams ctrlParams = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        ctrlParams.topMargin = dp(8);
        playerColumn.addView(controlsRow, ctrlParams);

        // Per-app WASAPI volume row
        LinearLayout volRow = new LinearLayout(context);
        volRow.setOrientation(LinearLayout.HORIZONTAL);
        volRow.setGravity(Gravity.CENTER_VERTICAL);
        volRow.setPadding(dp(8), dp(4), dp(8), dp(4));
        volRow.setBackground(roundedShape(surfaceHighColor, outlineColor, 14));

        muteBtn = makeIconButton(R.drawable.ic_velvet_volume, R.string.bridge_cd_mute, textColor);
        muteBtn.setOnClickListener(v -> {
            if (currentAppId != null) {
                boolean currentlyMuted = currentMedia != null && currentMedia.muted;
                listener.onCommand(currentAppId, "set_mute", !currentlyMuted);
            }
        });
        volRow.addView(muteBtn, new LinearLayout.LayoutParams(dp(40), dp(40)));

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

        volumeValueText = makeText(12f, textSecondaryColor, true);
        volumeValueText.setTypeface(monoTypeface);
        volumeValueText.setText("100%");
        volumeValueText.setPadding(dp(4), 0, dp(6), 0);
        volRow.addView(volumeValueText);

        LinearLayout.LayoutParams volParams = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        volParams.topMargin = dp(10);
        playerColumn.addView(volRow, volParams);

        bodySplit.addView(playerColumn, new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        // Content column (Explore / Search / Queue)
        contentColumn = new LinearLayout(context);
        contentColumn.setOrientation(LinearLayout.VERTICAL);

        searchRow = new LinearLayout(context);
        searchRow.setOrientation(LinearLayout.HORIZONTAL);
        searchRow.setGravity(Gravity.CENTER_VERTICAL);
        searchRow.setVisibility(GONE);

        searchInput = new EditText(context);
        searchInput.setSingleLine(true);
        searchInput.setHint(R.string.bridge_search_hint);
        searchInput.setHintTextColor(textSecondaryColor);
        searchInput.setTextColor(textColor);
        searchInput.setTextSize(14f);
        searchInput.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        searchInput.setPadding(dp(12), dp(8), dp(12), dp(8));
        searchInput.setBackground(roundedShape(surfaceHighColor, outlineColor, 12));
        searchInput.setOnFocusChangeListener((v, hasFocus) -> listener.onSearchFocusChanged(hasFocus));
        searchInput.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH
                    || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER)) {
                triggerSearch();
                return true;
            }
            return false;
        });
        searchRow.addView(searchInput, new LinearLayout.LayoutParams(0, dp(44), 1f));

        searchBtn = makeButton(R.string.bridge_search_action, primaryColor, 0xFFFFF5F6);
        searchBtn.setOnClickListener(v -> triggerSearch());
        LinearLayout.LayoutParams sBtnParams = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, dp(44));
        sBtnParams.setMarginStart(dp(8));
        searchRow.addView(searchBtn, sBtnParams);

        contentColumn.addView(searchRow, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        itemsNote = makeText(12.5f, textSecondaryColor, false);
        itemsNote.setPadding(dp(4), dp(8), dp(4), dp(4));
        itemsNote.setVisibility(GONE);
        contentColumn.addView(itemsNote, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        itemsScroll = new ScrollView(context);
        itemsList = new LinearLayout(context);
        itemsList.setOrientation(LinearLayout.VERTICAL);
        itemsScroll.addView(itemsList, new FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams scrollParams = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, 0, 1f);
        scrollParams.topMargin = dp(6);
        contentColumn.addView(itemsScroll, scrollParams);

        bodySplit.addView(contentColumn, new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, 0, 1f));

        selectTab(TAB_NOW);
    }

    public boolean isExpanded() {
        return expanded;
    }

    public boolean handleBackPressed() {
        if (getVisibility() != VISIBLE) {
            return false;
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
        this.currentAppId = appId;
        this.currentAppInfo = info;
        headerAppIcon.setImageResource(appId.iconRes);
        headerAppName.setText(appId.nameRes);

        boolean installed = info != null && info.installed;
        if (!installed) {
            installContainer.setVisibility(VISIBLE);
            controllerRoot.setVisibility(GONE);
            windowToggleBtn.setVisibility(GONE);
            headerStatus.setText(R.string.bridge_app_status_not_installed);
            installTitle.setText(getContext().getString(
                    R.string.bridge_install_title, getContext().getString(appId.nameRes)));
            installHint.setText(appId.installHintRes);
        } else {
            installContainer.setVisibility(GONE);
            controllerRoot.setVisibility(VISIBLE);
            windowToggleBtn.setVisibility(VISIBLE);
            updateWindowButton(info.windowVisible);
            applyMediaState(media, artwork);
        }

        setVisibility(VISIBLE);
        applyResponsiveLayout(getWidth(), getHeight());
        startTickingIfNeeded();
    }

    public void updateAppInfo(VelvetBridgeModels.RemoteAppInfo info) {
        if (info == null || info.appId != currentAppId) {
            return;
        }
        currentAppInfo = info;
        if (getVisibility() == VISIBLE && info.installed && installContainer.getVisibility() == VISIBLE) {
            installContainer.setVisibility(GONE);
            controllerRoot.setVisibility(VISIBLE);
            windowToggleBtn.setVisibility(VISIBLE);
        }
        updateWindowButton(info.windowVisible);
    }

    public void applyMediaState(VelvetBridgeModels.MediaPlaybackState state, Bitmap artwork) {
        if (state == null || (currentAppId != null && state.appId != currentAppId)) {
            return;
        }
        currentMedia = state;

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
        itemsList.removeAllViews();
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

        boolean wideThumb = currentAppId == VelvetAppId.YOUTUBE;
        int thumbW = dp(wideThumb ? 92 : 52);
        int thumbH = dp(52);
        int fallbackIcon = currentAppId != null ? currentAppId.iconRes : R.drawable.ic_velvet_apps;

        for (final VelvetBridgeModels.MediaItem item : payload.items) {
            LinearLayout row = new LinearLayout(getContext());
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(8), dp(8), dp(12), dp(8));
            row.setMinimumHeight(dp(64));
            row.setBackground(new RippleDrawable(
                    ColorStateList.valueOf(rippleColor),
                    roundedShape(surfaceHighColor, outlineColor, 14),
                    roundedShape(Color.WHITE, Color.TRANSPARENT, 14)));
            row.setOnClickListener(v -> {
                if (currentAppId != null) {
                    trackTitle.setText(item.title);
                    trackArtist.setText(item.subtitle);
                    trackArtist.setVisibility(item.subtitle.isEmpty() ? GONE : VISIBLE);
                    headerStatus.setText(R.string.bridge_loading);
                    if (item.thumbnailUrl != null && !item.thumbnailUrl.isEmpty()) {
                        Bitmap cached = thumbnailCache.get(item.thumbnailUrl);
                        if (cached != null) {
                            artworkView.setTag(null);
                            artworkView.setImageBitmap(cached);
                            artworkView.setPadding(0, 0, 0, 0);
                        } else {
                            loadThumbnailInto(artworkView, item.thumbnailUrl, fallbackIcon, 28);
                        }
                    }
                    listener.onPlayItem(currentAppId, item);
                }
            });

            ImageView thumb = new ImageView(getContext());
            thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
            thumb.setBackground(roundedShape(surfaceColor, outlineColor, 10));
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

            LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
                    LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
            rowParams.bottomMargin = dp(8);
            itemsList.addView(row, rowParams);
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
                .build();
        imageClient.newCall(req).enqueue(new Callback() {
            @Override
            public void onFailure(Call call, IOException e) {
                // Keep fallback icon.
            }

            @Override
            public void onResponse(Call call, Response response) throws IOException {
                try (Response resp = response) {
                    if (!resp.isSuccessful() || resp.body() == null) {
                        return;
                    }
                    try (InputStream is = resp.body().byteStream()) {
                        Bitmap bmp = BitmapFactory.decodeStream(is);
                        if (bmp == null) {
                            return;
                        }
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

    public void setExpanded(boolean expanded) {
        if (this.expanded == expanded) {
            return;
        }
        this.expanded = expanded;
        expandBtn.setImageResource(expanded ? R.drawable.ic_velvet_collapse : R.drawable.ic_velvet_expand);
        expandBtn.setContentDescription(getContext().getString(
                expanded ? R.string.bridge_cd_collapse : R.string.bridge_cd_expand));
        listener.onExpandedChanged(expanded);
        applyResponsiveLayout(getWidth(), getHeight());
    }

    public void dismiss() {
        handler.removeCallbacks(tickRunnable);
        hideKeyboard();
        boolean wasExpanded = expanded;
        expanded = false;
        expandBtn.setImageResource(R.drawable.ic_velvet_expand);
        setVisibility(GONE);
        if (wasExpanded) {
            listener.onExpandedChanged(false);
        }
        listener.onClosed();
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

        if (expanded) {
            scrimView.setVisibility(GONE);
            card.setBackgroundColor(bgDark);
            card.setPadding(
                    safeInsets.left + dp(16),
                    safeInsets.top + dp(12),
                    safeInsets.right + dp(16),
                    safeInsets.bottom + dp(14));
            cardParams.width = LayoutParams.MATCH_PARENT;
            cardParams.height = LayoutParams.MATCH_PARENT;
            cardParams.setMargins(0, 0, 0, 0);
            cardParams.gravity = Gravity.CENTER;
        } else {
            scrimView.setVisibility(VISIBLE);
            card.setBackground(roundedShape(surfaceColor, outlineColor, 24));
            card.setPadding(dp(16), dp(12), dp(16), dp(14));
            int availW = Math.max(dp(280), w - safeInsets.left - safeInsets.right - dp(24));
            int availH = Math.max(dp(300), h - safeInsets.top - safeInsets.bottom - dp(24));
            cardParams.width = Math.min(availW, landscape ? dp(680) : dp(420));
            cardParams.height = Math.min(availH, landscape ? dp(360) : dp(560));
            cardParams.setMargins(safeInsets.left, safeInsets.top, safeInsets.right, safeInsets.bottom);
            cardParams.gravity = Gravity.CENTER;
        }
        card.setLayoutParams(cardParams);

        boolean splitTwoColumns = landscape && (expanded || w >= dp(600));
        bodySplit.setOrientation(splitTwoColumns ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);

        int artSize = splitTwoColumns ? (expanded ? dp(168) : dp(104)) : (expanded ? dp(200) : dp(124));
        LinearLayout.LayoutParams artLp = (LinearLayout.LayoutParams) artworkView.getLayoutParams();
        artLp.width = artSize;
        artLp.height = artSize;
        artworkView.setLayoutParams(artLp);

        if (splitTwoColumns) {
            tabBar.setVisibility(VISIBLE);
            playerColumn.setVisibility(VISIBLE);
            contentColumn.setVisibility(VISIBLE);
            LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f);
            pLp.setMarginEnd(dp(14));
            playerColumn.setLayoutParams(pLp);
            contentColumn.setLayoutParams(new LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1.05f));
            if (activeTab == TAB_NOW) {
                searchRow.setVisibility(GONE);
            }
        } else {
            tabBar.setVisibility(VISIBLE);
            playerColumn.setLayoutParams(new LinearLayout.LayoutParams(
                    LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
            contentColumn.setLayoutParams(new LinearLayout.LayoutParams(
                    LayoutParams.MATCH_PARENT, 0, 1f));
            playerColumn.setVisibility(activeTab == TAB_NOW ? VISIBLE : GONE);
            contentColumn.setVisibility(activeTab == TAB_NOW ? GONE : VISIBLE);
        }
    }

    private void selectTab(int tabIndex) {
        activeTab = tabIndex;
        for (int i = 0; i < tabButtons.length; i++) {
            boolean selected = i == tabIndex;
            tabButtons[i].setTextColor(selected ? onPrimaryTextColor : textSecondaryColor);
            tabButtons[i].setBackground(selected ? roundedShape(primaryContainerColor, Color.TRANSPARENT, 11) : null);
        }

        searchRow.setVisibility(tabIndex == TAB_SEARCH ? VISIBLE : GONE);
        if (tabIndex != TAB_SEARCH) {
            hideKeyboard();
        }

        if (currentAppId != null) {
            if (tabIndex == TAB_EXPLORE) {
                showLoading();
                listener.onBrowse(currentAppId, "home");
            } else if (tabIndex == TAB_QUEUE) {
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
        if (medium) {
            tv.setTypeface(mediumTypeface);
        }
        return tv;
    }

    private ImageButton makeIconButton(int iconRes, int cdRes, int tint) {
        ImageButton btn = new ImageButton(getContext());
        btn.setImageResource(iconRes);
        btn.setColorFilter(tint);
        btn.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        btn.setPadding(dp(10), dp(10), dp(10), dp(10));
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
