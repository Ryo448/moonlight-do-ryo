package com.limelight.ui;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.LruCache;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import com.limelight.R;
import com.limelight.bridge.VelvetBridgeModels;

import org.json.JSONArray;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/**
 * Dedicated YouTube Dark interface for Moonlight Velvet (Home, History, Search Input/Results,
 * Watch portrait & PC-style landscape, in-app bottom-left miniplayer, double-tap +/-10s seek,
 * Subscribe/Like/Dislike, and floating stream PiP trigger).
 */
public final class VelvetYouTubeView extends FrameLayout {
    public interface Host {
        void onCommand(String command);
        void onCommand(String command, long value);
        void onCommand(String command, String value);
        void onWindowToggle();
        void onExpandToggle();
        void onClose();
        void onBrowse(String section);
        void onSearch(String query);
        void onPlayItem(VelvetBridgeModels.MediaItem item);
        void onSearchFocusChanged(boolean focused);
        void onVideoSubscriptionNeeded(boolean needed, int maxWidth, int fps);
        void onKeyframeRequested();
        void onEnterStreamPip(Bitmap lastFrame);
        void onVideoFullscreenChanged(boolean fullscreen);
    }

    private enum Screen {
        HOME,
        HISTORY,
        SEARCH_INPUT,
        SEARCH_RESULTS,
        WATCH
    }

    private static final int YT_BG = 0xFF0F0F0F;
    private static final int YT_SURFACE = 0xFF212121;
    private static final int YT_PILL = 0xFF272727;
    private static final int YT_BORDER = 0xFF1F1F1F;
    private static final int YT_TEXT = 0xFFF1F1F1;
    private static final int YT_TEXT_SEC = 0xFFAAAAAA;
    private static final int YT_RED = 0xFFFF0033;
    private static final int YT_RIPPLE = 0x33FFFFFF;

    private static final String PREFS_NAME = "velvet_yt_prefs";
    private static final String KEY_RECENT_SEARCHES = "recent_searches";
    private static final int MAX_RECENT_SEARCHES = 20;
    private static final long AUTO_HIDE_CONTROLS_MS = 3500L;

    private static final String[] HOME_CHIP_SECTIONS = {
            "home", "subscriptions", "tag:music", "tag:live", "tag:podcasts"
    };
    private static final int[] HOME_CHIP_LABELS = {
            R.string.bridge_yt_chip_home,
            R.string.bridge_yt_chip_subscriptions,
            R.string.bridge_yt_chip_music,
            R.string.bridge_yt_chip_live,
            R.string.bridge_yt_chip_podcasts
    };

    private static final String[] SEARCH_FILTER_PREFIXES = {
            "", "filter:videos|", "filter:recent|", "filter:live|"
    };
    private static final int[] SEARCH_FILTER_LABELS = {
            R.string.bridge_yt_filter_all,
            R.string.bridge_yt_filter_videos,
            R.string.bridge_yt_filter_recent,
            R.string.bridge_yt_filter_live
    };
    private static final String[] QUALITY_OPTIONS = {"1080p", "720p", "480p", "360p"};

    private final Host host;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final SharedPreferences prefs;
    private final int touchSlop;
    private final LruCache<String, Bitmap> imageCache = new LruCache<>(80);
    private final OkHttpClient imageClient = new OkHttpClient.Builder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .build();
    private final Typeface mediumTypeface = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    private final Typeface boldTypeface = Typeface.create("sans-serif", Typeface.BOLD);
    private final Typeface monoTypeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL);

    // Main stack (non-watch content + footer)
    private final LinearLayout browseRoot;
    private final LinearLayout topBar;
    private final LinearLayout brandGroup;
    private final TextView historyHeaderTitle;
    private final ImageButton topWindowBtn;
    private final ImageButton topExpandBtn;
    private final ImageButton topCloseBtn;

    private final HorizontalScrollView homeChipsScroll;
    private final TextView[] homeChips = new TextView[HOME_CHIP_SECTIONS.length];

    private final ScrollView feedScroll;
    private final LinearLayout feedContainer;

    // Search Input screen
    private final LinearLayout searchInputRoot;
    private final EditText searchEditText;
    private final ImageButton searchInputClearBtn;
    private final LinearLayout recentSearchesContainer;

    // Search Results screen header
    private final LinearLayout searchResultsHeader;
    private final TextView searchQueryPill;
    private final HorizontalScrollView searchFiltersScroll;
    private final TextView[] searchFilterChips = new TextView[SEARCH_FILTER_PREFIXES.length];

    // Bottom footer (2 buttons only: Home + Account/History)
    private final LinearLayout footerBar;
    private final FrameLayout footerHomeBtn;
    private final ImageView footerHomeIcon;
    private final FrameLayout footerHistoryBtn;
    private final FrameLayout footerAvatarRing;
    private final ImageView footerAvatarImg;

    // In-app draggable miniplayer (Images 10 & 11)
    private final DraggableMiniPlayer miniPlayerCard;
    private final ImageView miniArtworkView;
    private final ImageView miniVideoFrameView;
    private final VelvetH264VideoView miniH264View;
    private final View miniProgressFill;
    private final ImageButton miniPlayPauseBtn;

    // Watch screen (Images 7, 8, 9)
    private final FrameLayout watchRoot;
    private final LinearLayout watchPortraitRoot;
    private final LinearLayout watchPortraitVideoSlot;
    private final ScrollView watchPortraitScroll;
    private final LinearLayout watchPortraitBody;

    private final LinearLayout watchLandscapeRoot;
    private final LinearLayout watchLandscapeLeft;
    private final LinearLayout watchLandscapeRight;
    private final ScrollView watchLandscapeQueueScroll;
    private final FrameLayout watchFullscreenSlot;

    // Shared Watch widgets (reparented between portrait, landscape and fullscreen seamlessly)
    private final FrameLayout watchVideoBox;
    private final ImageView watchArtworkView;
    private final ImageView watchVideoFrameView;
    private final VelvetH264VideoView watchH264View;
    private final View watchThinProgressContainer;
    private final View watchThinProgressFill;
    private final TextView doubleTapFeedbackPill;
    private final FrameLayout watchControlsOverlay;
    private final ImageButton watchWindowBtn;
    private final ImageButton watchExpandBtn;
    private final ImageButton watchCloseBtn;
    private final ImageButton watchPlayPauseBtn;
    private final Button watchSkipAdBtn;
    private final TextView watchTimeText;
    private final ImageButton watchQualityBtn;
    private final LinearLayout watchQualityMenu;
    private final TextView[] qualityOptionViews = new TextView[QUALITY_OPTIONS.length];
    private final ImageButton watchFullscreenBtn;
    private final SeekBar watchSeekBar;

    private final LinearLayout watchMetaBlock;
    private final TextView watchTitleText;
    private final LinearLayout watchChannelRow;
    private final ImageView watchChannelAvatar;
    private final TextView watchChannelName;

    private final LinearLayout watchActionsRow;
    private final TextView watchSubscribeBtn;
    private final ImageButton watchLikeBtn;
    private final ImageButton watchDislikeBtn;

    private final LinearLayout watchQueueContainer;

    // State
    private Screen currentScreen = Screen.HOME;
    private Screen lastFeedScreen = Screen.HOME;
    private String activeHomeSection = "home";
    private String activeSearchQuery = "";
    private int activeSearchFilterIdx = 0;
    private List<VelvetBridgeModels.MediaItem> homeItems = Collections.emptyList();
    private List<VelvetBridgeModels.MediaItem> historyItems = Collections.emptyList();
    private List<VelvetBridgeModels.MediaItem> searchResultItems = Collections.emptyList();
    private List<VelvetBridgeModels.MediaItem> currentQueueItems = Collections.emptyList();
    private VelvetBridgeModels.MediaPlaybackState currentMedia;
    private VelvetBridgeModels.RemoteAppInfo currentAppInfo;
    private Bitmap lastArtworkBitmap;
    private Bitmap lastVideoBitmap;
    private String cachedAccountAvatarUrl;
    private boolean expanded;
    private boolean watchControlsVisible;
    private boolean watchSeeking;
    private boolean watchSwipingDown;
    private boolean watchSwipingUp;
    private boolean videoFullscreen;
    private String currentVideoQuality = "1080p";
    private float watchDownX;
    private float watchDownY;
    private boolean miniplayerDismissed;
    private boolean hasMiniPlayerPositioned;
    private boolean homeLoadedOnce;
    private int homeEmptyRetryCount;
    private int lastViewportW;
    private int lastViewportH;
    private Boolean lastRenderedFeedLandscape;
    private Boolean lastWatchLandscape;
    private boolean lastSplitLandscape;
    private boolean videoSubscribedState;
    private int videoSubscribedMaxW;
    private int videoSubscribedFps;

    private final Runnable hideControlsRunnable = () -> setWatchControlsVisible(false);
    private final Runnable hideDoubleTapFeedbackRunnable = new Runnable() {
        @Override
        public void run() {
            doubleTapFeedbackPill.setVisibility(GONE);
        }
    };
    private final Runnable homeEmptyRetryRunnable = new Runnable() {
        @Override
        public void run() {
            if (getVisibility() == VISIBLE && currentScreen == Screen.HOME && homeItems.isEmpty()) {
                VelvetYouTubeView.this.host.onBrowse(activeHomeSection);
            }
        }
    };
    private final Runnable queueReloadAfterPlayRunnable = new Runnable() {
        @Override
        public void run() {
            if (getVisibility() == VISIBLE && currentScreen == Screen.WATCH) {
                VelvetYouTubeView.this.host.onBrowse("queue");
            }
        }
    };
    private final Runnable tickRunnable = new Runnable() {
        @Override
        public void run() {
            if (getVisibility() == VISIBLE && currentMedia != null && currentMedia.isPlaying()) {
                updateProgressViews();
                handler.postDelayed(this, 500L);
            }
        }
    };

    public VelvetYouTubeView(Context context, Host host) {
        super(context);
        this.host = host;
        this.prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        this.touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();

        setBackgroundColor(YT_BG);
        setClickable(true);

        // ============================================================
        // Browse Root (HOME, HISTORY, SEARCH_RESULTS + shared footer)
        // ============================================================
        browseRoot = new LinearLayout(context);
        browseRoot.setOrientation(LinearLayout.VERTICAL);
        addView(browseRoot, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        // Shared Top Bar (HOME & HISTORY)
        topBar = new LinearLayout(context);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(dp(14), dp(8), dp(6), dp(8));

        brandGroup = new LinearLayout(context);
        brandGroup.setOrientation(LinearLayout.HORIZONTAL);
        brandGroup.setGravity(Gravity.CENTER_VERTICAL);
        ImageView ytLogo = new ImageView(context);
        ytLogo.setImageResource(R.drawable.ic_velvet_app_youtube);
        brandGroup.addView(ytLogo, new LinearLayout.LayoutParams(dp(26), dp(26)));
        TextView ytWordmark = makeText(18f, YT_TEXT, true);
        ytWordmark.setTypeface(boldTypeface);
        ytWordmark.setText("YouTube");
        LinearLayout.LayoutParams wmLp = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        wmLp.setMarginStart(dp(6));
        brandGroup.addView(ytWordmark, wmLp);
        topBar.addView(brandGroup, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));

        historyHeaderTitle = makeText(18f, YT_TEXT, true);
        historyHeaderTitle.setTypeface(boldTypeface);
        historyHeaderTitle.setText(R.string.bridge_yt_history_title);
        historyHeaderTitle.setVisibility(GONE);
        topBar.addView(historyHeaderTitle, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));

        ImageButton searchBtn = makeIconButton(R.drawable.ic_velvet_search, R.string.bridge_yt_cd_search, YT_TEXT);
        searchBtn.setOnClickListener(v -> openSearchInput(activeSearchQuery));
        topBar.addView(searchBtn, new LinearLayout.LayoutParams(dp(40), dp(40)));

        topWindowBtn = makeIconButton(R.drawable.ic_velvet_window, R.string.bridge_cd_window_show, YT_TEXT);
        topWindowBtn.setOnClickListener(v -> host.onWindowToggle());
        topBar.addView(topWindowBtn, new LinearLayout.LayoutParams(dp(40), dp(40)));

        topExpandBtn = makeIconButton(R.drawable.ic_velvet_expand, R.string.bridge_cd_expand, YT_TEXT);
        topExpandBtn.setOnClickListener(v -> host.onExpandToggle());
        topBar.addView(topExpandBtn, new LinearLayout.LayoutParams(dp(40), dp(40)));

        topCloseBtn = makeIconButton(R.drawable.ic_velvet_close, R.string.bridge_cd_close, YT_TEXT);
        topCloseBtn.setOnClickListener(v -> host.onClose());
        topBar.addView(topCloseBtn, new LinearLayout.LayoutParams(dp(40), dp(40)));

        browseRoot.addView(topBar, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        // Search Results Header (Images 5 & 6 — NO microphone)
        searchResultsHeader = new LinearLayout(context);
        searchResultsHeader.setOrientation(LinearLayout.VERTICAL);
        searchResultsHeader.setVisibility(GONE);

        LinearLayout srBar = new LinearLayout(context);
        srBar.setOrientation(LinearLayout.HORIZONTAL);
        srBar.setGravity(Gravity.CENTER_VERTICAL);
        srBar.setPadding(dp(6), dp(6), dp(10), dp(6));

        ImageButton srBack = makeIconButton(R.drawable.ic_velvet_back, R.string.bridge_back, YT_TEXT);
        srBack.setOnClickListener(v -> openHome());
        srBar.addView(srBack, new LinearLayout.LayoutParams(dp(40), dp(40)));

        LinearLayout srPill = new LinearLayout(context);
        srPill.setOrientation(LinearLayout.HORIZONTAL);
        srPill.setGravity(Gravity.CENTER_VERTICAL);
        srPill.setBackground(roundedShape(YT_PILL, Color.TRANSPARENT, 999));
        srPill.setPadding(dp(14), dp(0), dp(4), dp(0));
        srPill.setOnClickListener(v -> openSearchInput(activeSearchQuery));

        searchQueryPill = makeText(14.5f, YT_TEXT, false);
        searchQueryPill.setSingleLine(true);
        searchQueryPill.setEllipsize(TextUtils.TruncateAt.END);
        srPill.addView(searchQueryPill, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));

        ImageButton srClear = makeIconButton(R.drawable.ic_velvet_close, R.string.bridge_clear_search, YT_TEXT_SEC);
        srClear.setPadding(dp(8), dp(8), dp(8), dp(8));
        srClear.setOnClickListener(v -> openSearchInput(""));
        srPill.addView(srClear, new LinearLayout.LayoutParams(dp(34), dp(34)));

        LinearLayout.LayoutParams srPillLp = new LinearLayout.LayoutParams(0, dp(38), 1f);
        srPillLp.setMarginStart(dp(4));
        srBar.addView(srPill, srPillLp);
        searchResultsHeader.addView(srBar, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        searchFiltersScroll = new HorizontalScrollView(context);
        searchFiltersScroll.setHorizontalScrollBarEnabled(false);
        searchFiltersScroll.setPadding(dp(12), dp(2), dp(12), dp(8));
        searchFiltersScroll.setClipToPadding(false);
        LinearLayout srFiltersRow = new LinearLayout(context);
        srFiltersRow.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < SEARCH_FILTER_PREFIXES.length; i++) {
            final int idx = i;
            TextView chip = makeChip(context.getString(SEARCH_FILTER_LABELS[i]));
            chip.setOnClickListener(v -> {
                activeSearchFilterIdx = idx;
                updateSearchFilterChipStyles();
                runSearch(activeSearchQuery);
            });
            searchFilterChips[i] = chip;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, dp(32));
            if (i < SEARCH_FILTER_PREFIXES.length - 1) lp.setMarginEnd(dp(8));
            srFiltersRow.addView(chip, lp);
        }
        searchFiltersScroll.addView(srFiltersRow);
        searchResultsHeader.addView(searchFiltersScroll, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        browseRoot.addView(searchResultsHeader, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        // Home Category Chips (Images 1 & 2)
        homeChipsScroll = new HorizontalScrollView(context);
        homeChipsScroll.setHorizontalScrollBarEnabled(false);
        homeChipsScroll.setPadding(dp(12), dp(0), dp(12), dp(8));
        homeChipsScroll.setClipToPadding(false);
        LinearLayout homeChipsRow = new LinearLayout(context);
        homeChipsRow.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < HOME_CHIP_SECTIONS.length; i++) {
            final String section = HOME_CHIP_SECTIONS[i];
            TextView chip = makeChip(context.getString(HOME_CHIP_LABELS[i]));
            chip.setOnClickListener(v -> selectHomeSection(section));
            homeChips[i] = chip;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, dp(32));
            if (i < HOME_CHIP_SECTIONS.length - 1) lp.setMarginEnd(dp(8));
            homeChipsRow.addView(chip, lp);
        }
        homeChipsScroll.addView(homeChipsRow);
        browseRoot.addView(homeChipsScroll, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        // Scrollable Feed Area (Home / History / Search Results)
        feedScroll = new ScrollView(context);
        feedScroll.setFillViewport(false);
        feedContainer = new LinearLayout(context);
        feedContainer.setOrientation(LinearLayout.VERTICAL);
        feedScroll.addView(feedContainer, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        browseRoot.addView(feedScroll, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f));

        // Bottom Footer (ONLY 2 buttons: Home + Account/History)
        View footerDivider = new View(context);
        footerDivider.setBackgroundColor(YT_BORDER);
        browseRoot.addView(footerDivider, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, Math.max(1, dp(1))));

        footerBar = new LinearLayout(context);
        footerBar.setOrientation(LinearLayout.HORIZONTAL);
        footerBar.setBackgroundColor(YT_BG);
        footerBar.setGravity(Gravity.CENTER_VERTICAL);

        footerHomeBtn = new FrameLayout(context);
        footerHomeBtn.setContentDescription(context.getString(R.string.bridge_yt_cd_home));
        footerHomeBtn.setBackground(new RippleDrawable(ColorStateList.valueOf(YT_RIPPLE), null, null));
        footerHomeIcon = new ImageView(context);
        footerHomeIcon.setImageResource(R.drawable.ic_velvet_home);
        footerHomeIcon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        footerHomeBtn.addView(footerHomeIcon, new LayoutParams(dp(26), dp(26), Gravity.CENTER));
        footerHomeBtn.setOnClickListener(v -> openHome());
        footerBar.addView(footerHomeBtn, new LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f));

        footerHistoryBtn = new FrameLayout(context);
        footerHistoryBtn.setContentDescription(context.getString(R.string.bridge_yt_cd_history));
        footerHistoryBtn.setBackground(new RippleDrawable(ColorStateList.valueOf(YT_RIPPLE), null, null));
        footerAvatarRing = new FrameLayout(context);
        footerAvatarRing.setPadding(dp(2), dp(2), dp(2), dp(2));
        footerAvatarImg = new ImageView(context);
        footerAvatarImg.setScaleType(ImageView.ScaleType.CENTER_CROP);
        footerAvatarImg.setImageResource(R.drawable.ic_velvet_person);
        footerAvatarImg.setColorFilter(YT_TEXT_SEC);
        footerAvatarImg.setBackground(roundedShape(YT_PILL, Color.TRANSPARENT, 999));
        footerAvatarImg.setClipToOutline(true);
        footerAvatarRing.addView(footerAvatarImg, new LayoutParams(dp(26), dp(26), Gravity.CENTER));
        footerHistoryBtn.addView(footerAvatarRing, new LayoutParams(dp(30), dp(30), Gravity.CENTER));
        footerHistoryBtn.setOnClickListener(v -> openHistory());
        footerBar.addView(footerHistoryBtn, new LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f));

        browseRoot.addView(footerBar, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(52)));

        // ============================================================
        // Search Input Screen (Images 3 & 4 — NO microphone)
        // ============================================================
        searchInputRoot = new LinearLayout(context);
        searchInputRoot.setOrientation(LinearLayout.VERTICAL);
        searchInputRoot.setBackgroundColor(YT_BG);
        searchInputRoot.setVisibility(GONE);

        LinearLayout siBar = new LinearLayout(context);
        siBar.setOrientation(LinearLayout.HORIZONTAL);
        siBar.setGravity(Gravity.CENTER_VERTICAL);
        siBar.setPadding(dp(6), dp(8), dp(12), dp(8));

        ImageButton siBack = makeIconButton(R.drawable.ic_velvet_back, R.string.bridge_back, YT_TEXT);
        siBack.setOnClickListener(v -> closeSearchInput());
        siBar.addView(siBack, new LinearLayout.LayoutParams(dp(40), dp(40)));

        FrameLayout siPill = new FrameLayout(context);
        siPill.setBackground(roundedShape(YT_PILL, Color.TRANSPARENT, 999));

        searchEditText = new EditText(context);
        searchEditText.setSingleLine(true);
        searchEditText.setHint(R.string.bridge_yt_search_hint);
        searchEditText.setHintTextColor(YT_TEXT_SEC);
        searchEditText.setTextColor(YT_TEXT);
        searchEditText.setTextSize(15f);
        searchEditText.setBackground(null);
        searchEditText.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        searchEditText.setPadding(dp(16), dp(0), dp(40), dp(0));
        searchEditText.setOnFocusChangeListener((v, hasFocus) -> host.onSearchFocusChanged(hasFocus));
        searchEditText.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH
                    || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER)) {
                submitSearchFromInput();
                return true;
            }
            return false;
        });
        siPill.addView(searchEditText, new LayoutParams(LayoutParams.MATCH_PARENT, dp(40)));

        searchInputClearBtn = makeIconButton(R.drawable.ic_velvet_close, R.string.bridge_clear_search, YT_TEXT_SEC);
        searchInputClearBtn.setPadding(dp(8), dp(8), dp(8), dp(8));
        searchInputClearBtn.setVisibility(GONE);
        searchInputClearBtn.setOnClickListener(v -> searchEditText.setText(""));
        siPill.addView(searchInputClearBtn, new LayoutParams(dp(36), dp(36), Gravity.END | Gravity.CENTER_VERTICAL));

        searchEditText.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) { }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                searchInputClearBtn.setVisibility(s != null && s.length() > 0 ? VISIBLE : GONE);
            }

            @Override
            public void afterTextChanged(Editable s) { }
        });

        LinearLayout.LayoutParams siPillLp = new LinearLayout.LayoutParams(0, dp(40), 1f);
        siPillLp.setMarginStart(dp(4));
        siBar.addView(siPill, siPillLp);
        searchInputRoot.addView(siBar, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        ScrollView recentScroll = new ScrollView(context);
        recentSearchesContainer = new LinearLayout(context);
        recentSearchesContainer.setOrientation(LinearLayout.VERTICAL);
        recentScroll.addView(recentSearchesContainer, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        searchInputRoot.addView(recentScroll, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f));

        addView(searchInputRoot, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        // ============================================================
        // Watch Screen (Images 7, 8, 9) — shared widgets reparented cleanly
        // ============================================================
        watchRoot = new FrameLayout(context);
        watchRoot.setBackgroundColor(YT_BG);
        watchRoot.setVisibility(GONE);

        // Portrait skeleton
        watchPortraitRoot = new LinearLayout(context);
        watchPortraitRoot.setOrientation(LinearLayout.VERTICAL);
        watchPortraitVideoSlot = new LinearLayout(context);
        watchPortraitVideoSlot.setOrientation(LinearLayout.VERTICAL);
        watchPortraitRoot.addView(watchPortraitVideoSlot, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        watchPortraitScroll = new ScrollView(context);
        watchPortraitBody = new LinearLayout(context);
        watchPortraitBody.setOrientation(LinearLayout.VERTICAL);
        watchPortraitScroll.addView(watchPortraitBody, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        watchPortraitRoot.addView(watchPortraitScroll, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f));
        watchRoot.addView(watchPortraitRoot, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        // Landscape skeleton (PC style: video left, actions + queue right)
        watchLandscapeRoot = new LinearLayout(context);
        watchLandscapeRoot.setOrientation(LinearLayout.HORIZONTAL);
        watchLandscapeRoot.setPadding(dp(10), dp(8), dp(10), dp(8));
        watchLandscapeRoot.setVisibility(GONE);

        watchLandscapeLeft = new LinearLayout(context);
        watchLandscapeLeft.setOrientation(LinearLayout.VERTICAL);
        watchLandscapeRoot.addView(watchLandscapeLeft, new LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1.45f));

        watchLandscapeRight = new LinearLayout(context);
        watchLandscapeRight.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams rightLp = new LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f);
        rightLp.setMarginStart(dp(10));
        watchLandscapeRoot.addView(watchLandscapeRight, rightLp);

        watchLandscapeQueueScroll = new ScrollView(context);
        watchRoot.addView(watchLandscapeRoot, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        // Fullscreen video slot (pure black background, centered 16:9 in portrait, fills screen in landscape)
        watchFullscreenSlot = new FrameLayout(context);
        watchFullscreenSlot.setBackgroundColor(Color.BLACK);
        watchFullscreenSlot.setVisibility(GONE);
        watchRoot.addView(watchFullscreenSlot, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        // Shared Video Box
        watchVideoBox = new FrameLayout(context);
        watchVideoBox.setBackgroundColor(Color.BLACK);

        watchArtworkView = new ImageView(context);
        watchArtworkView.setScaleType(ImageView.ScaleType.CENTER_CROP);
        watchArtworkView.setImageResource(R.drawable.ic_velvet_app_youtube);
        watchArtworkView.setPadding(dp(36), dp(36), dp(36), dp(36));
        watchVideoBox.addView(watchArtworkView, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        watchVideoFrameView = new ImageView(context);
        watchVideoFrameView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        watchVideoFrameView.setBackgroundColor(Color.BLACK);
        watchVideoFrameView.setVisibility(GONE);
        watchVideoBox.addView(watchVideoFrameView, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        watchH264View = new VelvetH264VideoView(context, VelvetH264VideoView.ScaleMode.FIT_CENTER, new VelvetH264VideoView.Listener() {
            @Override
            public void onFirstFrameRendered() {
                watchVideoFrameView.setVisibility(GONE);
                watchArtworkView.setVisibility(INVISIBLE);
            }

            @Override
            public void onSurfaceReady() {
                if (getVisibility() == VISIBLE && currentScreen == Screen.WATCH) {
                    VelvetYouTubeView.this.host.onKeyframeRequested();
                }
            }
        });
        watchH264View.setVisibility(GONE);
        watchVideoBox.addView(watchH264View, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        doubleTapFeedbackPill = makeText(14f, Color.WHITE, true);
        doubleTapFeedbackPill.setBackground(roundedShape(0xBB000000, Color.TRANSPARENT, 999));
        doubleTapFeedbackPill.setPadding(dp(14), dp(7), dp(14), dp(7));
        doubleTapFeedbackPill.setVisibility(GONE);
        watchVideoBox.addView(doubleTapFeedbackPill, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        // Thin bottom progress line shown when controls overlay is hidden
        watchThinProgressContainer = new FrameLayout(context);
        View thinTrack = new View(context);
        thinTrack.setBackgroundColor(0x44FFFFFF);
        ((FrameLayout) watchThinProgressContainer).addView(thinTrack, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        watchThinProgressFill = new View(context);
        watchThinProgressFill.setBackgroundColor(YT_RED);
        ((FrameLayout) watchThinProgressContainer).addView(watchThinProgressFill, new LayoutParams(0, LayoutParams.MATCH_PARENT, Gravity.START));
        watchVideoBox.addView(watchThinProgressContainer, new LayoutParams(LayoutParams.MATCH_PARENT, Math.max(dp(2), Math.round(2.5f * density())), Gravity.BOTTOM));

        // Controls Overlay (Image 8)
        watchControlsOverlay = new FrameLayout(context);
        watchControlsOverlay.setBackgroundColor(0x88000000);
        watchControlsOverlay.setVisibility(GONE);

        ImageButton minimizeWatchBtn = makeIconButton(R.drawable.ic_velvet_chevron_down, R.string.bridge_yt_cd_minimize_watch, Color.WHITE);
        minimizeWatchBtn.setOnClickListener(v -> {
            if (videoFullscreen) {
                setVideoFullscreen(false);
            } else {
                minimizeWatchToHome();
            }
        });
        LayoutParams minLp = new LayoutParams(dp(40), dp(40), Gravity.TOP | Gravity.START);
        minLp.setMargins(dp(4), dp(4), 0, 0);
        watchControlsOverlay.addView(minimizeWatchBtn, minLp);

        LinearLayout watchTopRight = new LinearLayout(context);
        watchTopRight.setOrientation(LinearLayout.HORIZONTAL);
        watchWindowBtn = makeIconButton(R.drawable.ic_velvet_window, R.string.bridge_cd_window_show, Color.WHITE);
        watchWindowBtn.setOnClickListener(v -> host.onWindowToggle());
        watchExpandBtn = makeIconButton(R.drawable.ic_velvet_expand, R.string.bridge_cd_expand, Color.WHITE);
        watchExpandBtn.setOnClickListener(v -> host.onExpandToggle());
        watchCloseBtn = makeIconButton(R.drawable.ic_velvet_close, R.string.bridge_cd_close, Color.WHITE);
        watchCloseBtn.setOnClickListener(v -> host.onClose());
        watchTopRight.addView(watchWindowBtn, new LinearLayout.LayoutParams(dp(38), dp(38)));
        watchTopRight.addView(watchExpandBtn, new LinearLayout.LayoutParams(dp(38), dp(38)));
        watchTopRight.addView(watchCloseBtn, new LinearLayout.LayoutParams(dp(38), dp(38)));
        LayoutParams wtrLp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
        wtrLp.setMargins(0, dp(4), dp(4), 0);
        watchControlsOverlay.addView(watchTopRight, wtrLp);

        LinearLayout centerTransport = new LinearLayout(context);
        centerTransport.setOrientation(LinearLayout.HORIZONTAL);
        centerTransport.setGravity(Gravity.CENTER);
        ImageButton watchPrevBtn = makeIconButton(R.drawable.ic_velvet_skip_prev, R.string.bridge_cd_prev, Color.WHITE);
        watchPrevBtn.setOnClickListener(v -> {
            host.onCommand("previous");
            scheduleControlsAutoHide();
        });
        watchPlayPauseBtn = makeIconButton(R.drawable.ic_velvet_play, R.string.bridge_cd_play, Color.WHITE);
        watchPlayPauseBtn.setBackground(new RippleDrawable(
                ColorStateList.valueOf(YT_RIPPLE),
                roundedShape(0x99000000, Color.TRANSPARENT, 999),
                roundedShape(Color.WHITE, Color.TRANSPARENT, 999)));
        watchPlayPauseBtn.setPadding(dp(12), dp(12), dp(12), dp(12));
        watchPlayPauseBtn.setOnClickListener(v -> {
            host.onCommand("toggle");
            scheduleControlsAutoHide();
        });
        ImageButton watchNextBtn = makeIconButton(R.drawable.ic_velvet_skip_next, R.string.bridge_cd_next, Color.WHITE);
        watchNextBtn.setOnClickListener(v -> {
            host.onCommand("next");
            scheduleControlsAutoHide();
        });
        centerTransport.addView(watchPrevBtn, new LinearLayout.LayoutParams(dp(44), dp(44)));
        LinearLayout.LayoutParams wppLp = new LinearLayout.LayoutParams(dp(56), dp(56));
        wppLp.setMargins(dp(20), 0, dp(20), 0);
        centerTransport.addView(watchPlayPauseBtn, wppLp);
        centerTransport.addView(watchNextBtn, new LinearLayout.LayoutParams(dp(44), dp(44)));
        watchControlsOverlay.addView(centerTransport, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        LinearLayout watchBottomArea = new LinearLayout(context);
        watchBottomArea.setOrientation(LinearLayout.VERTICAL);
        watchBottomArea.setPadding(dp(10), 0, dp(6), dp(4));

        watchSkipAdBtn = new Button(context);
        watchSkipAdBtn.setText(R.string.bridge_skip_ad);
        watchSkipAdBtn.setAllCaps(false);
        watchSkipAdBtn.setTextSize(12f);
        watchSkipAdBtn.setTextColor(YT_BG);
        watchSkipAdBtn.setTypeface(mediumTypeface);
        watchSkipAdBtn.setPadding(dp(12), dp(4), dp(12), dp(4));
        watchSkipAdBtn.setBackground(roundedShape(YT_TEXT, Color.TRANSPARENT, 999));
        watchSkipAdBtn.setVisibility(GONE);
        watchSkipAdBtn.setOnClickListener(v -> host.onCommand("skip_ad"));
        LinearLayout.LayoutParams skipLp = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, dp(32));
        skipLp.gravity = Gravity.END;
        skipLp.bottomMargin = dp(4);
        watchBottomArea.addView(watchSkipAdBtn, skipLp);

        LinearLayout timeAndPipRow = new LinearLayout(context);
        timeAndPipRow.setOrientation(LinearLayout.HORIZONTAL);
        timeAndPipRow.setGravity(Gravity.CENTER_VERTICAL);
        watchTimeText = makeText(12f, Color.WHITE, true);
        watchTimeText.setTypeface(monoTypeface);
        watchTimeText.setText("0:00 / 0:00");
        timeAndPipRow.addView(watchTimeText, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));

        // Quality selector icon (synced across all Moonlight viewers)
        watchQualityBtn = makeIconButton(R.drawable.ic_velvet_settings, R.string.bridge_yt_cd_quality, Color.WHITE);
        watchQualityBtn.setOnClickListener(v -> toggleQualityMenu());
        timeAndPipRow.addView(watchQualityBtn, new LinearLayout.LayoutParams(dp(38), dp(38)));

        // PiP over Stream button
        ImageButton pipBtn = makeIconButton(R.drawable.ic_velvet_pip, R.string.bridge_yt_cd_pip, Color.WHITE);
        pipBtn.setOnClickListener(v -> {
            if (videoFullscreen) {
                setVideoFullscreen(false);
            }
            host.onEnterStreamPip(lastVideoBitmap);
        });
        timeAndPipRow.addView(pipBtn, new LinearLayout.LayoutParams(dp(38), dp(38)));

        // Video Fullscreen button (next to PiP)
        watchFullscreenBtn = makeIconButton(R.drawable.ic_velvet_expand, R.string.bridge_yt_cd_video_fullscreen, Color.WHITE);
        watchFullscreenBtn.setOnClickListener(v -> setVideoFullscreen(!videoFullscreen));
        timeAndPipRow.addView(watchFullscreenBtn, new LinearLayout.LayoutParams(dp(38), dp(38)));
        watchBottomArea.addView(timeAndPipRow, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        watchSeekBar = new SeekBar(context);
        watchSeekBar.setMax(1000);
        watchSeekBar.setProgressTintList(ColorStateList.valueOf(YT_RED));
        watchSeekBar.setThumbTintList(ColorStateList.valueOf(YT_RED));
        watchSeekBar.setProgressBackgroundTintList(ColorStateList.valueOf(0x66FFFFFF));
        watchSeekBar.setPadding(dp(4), dp(2), dp(4), dp(2));
        watchSeekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (fromUser && currentMedia != null && currentMedia.durationMs > 0L) {
                    long target = Math.round((progress / 1000.0) * currentMedia.durationMs);
                    watchTimeText.setText(formatTime(target) + " / " + formatTime(currentMedia.durationMs));
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
                watchSeeking = true;
                handler.removeCallbacks(hideControlsRunnable);
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                watchSeeking = false;
                if (currentMedia != null && currentMedia.durationMs > 0L) {
                    long target = Math.round((seekBar.getProgress() / 1000.0) * currentMedia.durationMs);
                    host.onCommand("seek", target);
                }
                scheduleControlsAutoHide();
            }
        });
        watchBottomArea.addView(watchSeekBar, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        watchControlsOverlay.addView(watchBottomArea, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));

        // Floating quality selector popup above the controls bar (corner of video)
        watchQualityMenu = new LinearLayout(context);
        watchQualityMenu.setOrientation(LinearLayout.VERTICAL);
        watchQualityMenu.setBackground(roundedShape(0xEE181818, 0x33FFFFFF, 12));
        watchQualityMenu.setPadding(dp(4), dp(6), dp(4), dp(6));
        watchQualityMenu.setVisibility(GONE);
        TextView qHeader = makeText(11f, YT_TEXT_SEC, true);
        qHeader.setText(R.string.bridge_yt_quality_title);
        qHeader.setPadding(dp(12), dp(2), dp(12), dp(4));
        watchQualityMenu.addView(qHeader);
        for (int i = 0; i < QUALITY_OPTIONS.length; i++) {
            final String q = QUALITY_OPTIONS[i];
            TextView opt = makeText(13.5f, YT_TEXT, true);
            opt.setPadding(dp(12), dp(7), dp(14), dp(7));
            opt.setBackground(new RippleDrawable(ColorStateList.valueOf(YT_RIPPLE), null, roundedShape(Color.WHITE, Color.TRANSPARENT, 8)));
            opt.setOnClickListener(v -> {
                currentVideoQuality = q;
                updateQualityMenuStyles();
                watchQualityMenu.setVisibility(GONE);
                VelvetYouTubeView.this.host.onCommand("set_video_quality", q);
                scheduleControlsAutoHide();
            });
            qualityOptionViews[i] = opt;
            watchQualityMenu.addView(opt, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        }
        updateQualityMenuStyles();
        LayoutParams qmLp = new LayoutParams(dp(124), LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.END);
        qmLp.setMargins(0, 0, dp(10), dp(58));
        watchControlsOverlay.addView(watchQualityMenu, qmLp);

        watchVideoBox.addView(watchControlsOverlay, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        // Gesture detector for single-tap controls toggle + double-tap -10s/+10s seek + fast swipe down
        final GestureDetector gestureDetector = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDown(MotionEvent e) {
                return true;
            }

            @Override
            public boolean onSingleTapConfirmed(MotionEvent e) {
                setWatchControlsVisible(!watchControlsVisible);
                return true;
            }

            @Override
            public boolean onDoubleTap(MotionEvent e) {
                int w = watchVideoBox.getWidth();
                if (w <= 0) return true;
                boolean forward = e.getX() >= w * 0.5f;
                performRelativeSeek(forward ? 10000L : -10000L);
                return true;
            }

            @Override
            public boolean onFling(MotionEvent e1, MotionEvent e2, float velocityX, float velocityY) {
                if (e1 != null && e2 != null && !watchSeeking) {
                    float dy = e2.getY() - e1.getY();
                    if (dy > dp(42) && velocityY > 900f && Math.abs(velocityY) > Math.abs(velocityX) * 1.3f) {
                        resetWatchDragTransform();
                        if (videoFullscreen) {
                            setVideoFullscreen(false);
                        } else {
                            minimizeWatchToHome();
                        }
                        return true;
                    }
                    if (!videoFullscreen && -dy > dp(42) && velocityY < -900f && Math.abs(velocityY) > Math.abs(velocityX) * 1.3f) {
                        resetWatchDragTransform();
                        setVideoFullscreen(true);
                        return true;
                    }
                }
                return false;
            }
        });
        watchVideoBox.setOnTouchListener((v, event) -> {
            if (watchSeeking) {
                return gestureDetector.onTouchEvent(event);
            }
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    watchDownX = event.getRawX();
                    watchDownY = event.getRawY();
                    watchSwipingDown = false;
                    watchSwipingUp = false;
                    return gestureDetector.onTouchEvent(event);
                case MotionEvent.ACTION_MOVE:
                    float dx = event.getRawX() - watchDownX;
                    float dy = event.getRawY() - watchDownY;
                    if (!watchSwipingDown && !watchSwipingUp) {
                        if (dy > touchSlop * 1.5f && dy > Math.abs(dx) * 1.3f) {
                            watchSwipingDown = true;
                            setWatchControlsVisible(false);
                        } else if (!videoFullscreen && -dy > touchSlop * 1.5f && -dy > Math.abs(dx) * 1.3f) {
                            watchSwipingUp = true;
                            setWatchControlsVisible(false);
                        }
                    }
                    if (watchSwipingDown) {
                        float clamped = Math.max(0f, Math.min(dy * 0.45f, dp(120)));
                        float scale = 1f - Math.min(0.08f, Math.max(0f, dy) / 1800f);
                        watchRoot.setTranslationY(clamped);
                        watchRoot.setScaleX(scale);
                        watchRoot.setScaleY(scale);
                        return true;
                    }
                    if (watchSwipingUp) {
                        float clamped = Math.max(-dp(70), Math.min(0f, dy * 0.35f));
                        watchRoot.setTranslationY(clamped);
                        return true;
                    }
                    return gestureDetector.onTouchEvent(event);
                case MotionEvent.ACTION_UP:
                    if (watchSwipingDown) {
                        float upDy = event.getRawY() - watchDownY;
                        watchSwipingDown = false;
                        if (upDy >= dp(68)) {
                            resetWatchDragTransform();
                            if (videoFullscreen) {
                                setVideoFullscreen(false);
                            } else {
                                minimizeWatchToHome();
                            }
                        } else {
                            watchRoot.animate().translationY(0f).scaleX(1f).scaleY(1f).setDuration(150).start();
                        }
                        return true;
                    }
                    if (watchSwipingUp) {
                        float upDy = event.getRawY() - watchDownY;
                        watchSwipingUp = false;
                        if (-upDy >= dp(64)) {
                            resetWatchDragTransform();
                            setVideoFullscreen(true);
                        } else {
                            watchRoot.animate().translationY(0f).setDuration(150).start();
                        }
                        return true;
                    }
                    return gestureDetector.onTouchEvent(event);
                case MotionEvent.ACTION_CANCEL:
                    if (watchSwipingDown || watchSwipingUp) {
                        watchSwipingDown = false;
                        watchSwipingUp = false;
                        watchRoot.animate().translationY(0f).scaleX(1f).scaleY(1f).setDuration(150).start();
                        return true;
                    }
                    return gestureDetector.onTouchEvent(event);
                default:
                    return gestureDetector.onTouchEvent(event);
            }
        });

        // Shared Watch Meta Block (Title + Channel Avatar + Channel Name)
        watchMetaBlock = new LinearLayout(context);
        watchMetaBlock.setOrientation(LinearLayout.VERTICAL);
        watchMetaBlock.setPadding(dp(12), dp(10), dp(12), dp(6));

        watchTitleText = makeText(16f, YT_TEXT, true);
        watchTitleText.setTypeface(boldTypeface);
        watchTitleText.setMaxLines(2);
        watchTitleText.setEllipsize(TextUtils.TruncateAt.END);
        watchMetaBlock.addView(watchTitleText);

        watchChannelRow = new LinearLayout(context);
        watchChannelRow.setOrientation(LinearLayout.HORIZONTAL);
        watchChannelRow.setGravity(Gravity.CENTER_VERTICAL);
        watchChannelAvatar = new ImageView(context);
        watchChannelAvatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
        watchChannelAvatar.setBackground(roundedShape(YT_PILL, Color.TRANSPARENT, 999));
        watchChannelAvatar.setClipToOutline(true);
        watchChannelAvatar.setImageResource(R.drawable.ic_velvet_person);
        watchChannelAvatar.setColorFilter(YT_TEXT_SEC);
        watchChannelRow.addView(watchChannelAvatar, new LinearLayout.LayoutParams(dp(34), dp(34)));

        watchChannelName = makeText(13.5f, YT_TEXT, true);
        watchChannelName.setMaxLines(1);
        watchChannelName.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams cnLp = new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        cnLp.setMarginStart(dp(10));
        watchChannelRow.addView(watchChannelName, cnLp);

        LinearLayout.LayoutParams crLp = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        crLp.topMargin = dp(8);
        watchMetaBlock.addView(watchChannelRow, crLp);

        // Shared Watch Actions Row (ONLY Subscribe + Like/Dislike segmented pill!)
        watchActionsRow = new LinearLayout(context);
        watchActionsRow.setOrientation(LinearLayout.HORIZONTAL);
        watchActionsRow.setGravity(Gravity.CENTER_VERTICAL);

        watchSubscribeBtn = makeText(13f, YT_BG, true);
        watchSubscribeBtn.setGravity(Gravity.CENTER);
        watchSubscribeBtn.setPadding(dp(16), dp(0), dp(16), dp(0));
        watchSubscribeBtn.setMinimumHeight(dp(34));
        watchSubscribeBtn.setText(R.string.bridge_yt_subscribe);
        watchSubscribeBtn.setBackground(new RippleDrawable(
                ColorStateList.valueOf(YT_RIPPLE),
                roundedShape(YT_TEXT, Color.TRANSPARENT, 999),
                roundedShape(Color.WHITE, Color.TRANSPARENT, 999)));
        watchSubscribeBtn.setOnClickListener(v -> host.onCommand("subscribe"));
        watchActionsRow.addView(watchSubscribeBtn, new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, dp(34)));

        LinearLayout likeDislikePill = new LinearLayout(context);
        likeDislikePill.setOrientation(LinearLayout.HORIZONTAL);
        likeDislikePill.setGravity(Gravity.CENTER_VERTICAL);
        likeDislikePill.setBackground(roundedShape(YT_PILL, Color.TRANSPARENT, 999));
        likeDislikePill.setPadding(dp(4), dp(0), dp(4), dp(0));

        watchLikeBtn = makeIconButton(R.drawable.ic_velvet_thumb_up, R.string.bridge_cd_like, YT_TEXT);
        watchLikeBtn.setPadding(dp(10), dp(7), dp(10), dp(7));
        watchLikeBtn.setOnClickListener(v -> host.onCommand("like"));
        likeDislikePill.addView(watchLikeBtn, new LinearLayout.LayoutParams(dp(42), dp(34)));

        View ldSep = new View(context);
        ldSep.setBackgroundColor(0xFF404040);
        likeDislikePill.addView(ldSep, new LinearLayout.LayoutParams(Math.max(1, dp(1)), dp(18)));

        watchDislikeBtn = makeIconButton(R.drawable.ic_velvet_thumb_down, R.string.bridge_yt_cd_dislike, YT_TEXT);
        watchDislikeBtn.setPadding(dp(10), dp(7), dp(10), dp(7));
        watchDislikeBtn.setOnClickListener(v -> host.onCommand("dislike"));
        likeDislikePill.addView(watchDislikeBtn, new LinearLayout.LayoutParams(dp(42), dp(34)));

        LinearLayout.LayoutParams ldLp = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, dp(34));
        ldLp.setMarginStart(dp(8));
        watchActionsRow.addView(likeDislikePill, ldLp);

        // Shared Queue container
        watchQueueContainer = new LinearLayout(context);
        watchQueueContainer.setOrientation(LinearLayout.VERTICAL);

        addView(watchRoot, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        // ============================================================
        // In-App Draggable Miniplayer (Images 10 & 11)
        // ============================================================
        miniPlayerCard = new DraggableMiniPlayer(context);
        miniPlayerCard.setBackground(roundedShape(Color.BLACK, 0x33FFFFFF, 12));
        miniPlayerCard.setClipToOutline(true);
        miniPlayerCard.setElevation(dp(8));
        miniPlayerCard.setVisibility(GONE);

        miniArtworkView = new ImageView(context);
        miniArtworkView.setScaleType(ImageView.ScaleType.CENTER_CROP);
        miniArtworkView.setImageResource(R.drawable.ic_velvet_app_youtube);
        miniArtworkView.setPadding(dp(18), dp(18), dp(18), dp(18));
        miniPlayerCard.addView(miniArtworkView, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        miniVideoFrameView = new ImageView(context);
        miniVideoFrameView.setScaleType(ImageView.ScaleType.CENTER_CROP);
        miniVideoFrameView.setBackgroundColor(Color.BLACK);
        miniVideoFrameView.setVisibility(GONE);
        miniPlayerCard.addView(miniVideoFrameView, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        miniH264View = new VelvetH264VideoView(context, VelvetH264VideoView.ScaleMode.CENTER_CROP, new VelvetH264VideoView.Listener() {
            @Override
            public void onFirstFrameRendered() {
                miniVideoFrameView.setVisibility(GONE);
                miniArtworkView.setVisibility(INVISIBLE);
            }

            @Override
            public void onSurfaceReady() {
                if (getVisibility() == VISIBLE && miniPlayerCard.getVisibility() == VISIBLE) {
                    VelvetYouTubeView.this.host.onKeyframeRequested();
                }
            }
        });
        miniH264View.setVisibility(GONE);
        miniPlayerCard.addView(miniH264View, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        miniPlayPauseBtn = makeIconButton(R.drawable.ic_velvet_play, R.string.bridge_cd_play, Color.WHITE);
        miniPlayPauseBtn.setPadding(dp(6), dp(6), dp(6), dp(6));
        miniPlayPauseBtn.setBackground(new RippleDrawable(
                ColorStateList.valueOf(YT_RIPPLE),
                roundedShape(0xAA000000, Color.TRANSPARENT, 999),
                roundedShape(Color.WHITE, Color.TRANSPARENT, 999)));
        miniPlayPauseBtn.setOnClickListener(v -> host.onCommand("toggle"));
        LayoutParams mppLp = new LayoutParams(dp(30), dp(30), Gravity.TOP | Gravity.START);
        mppLp.setMargins(dp(5), dp(5), 0, 0);
        miniPlayerCard.addView(miniPlayPauseBtn, mppLp);

        ImageButton miniCloseBtn = makeIconButton(R.drawable.ic_velvet_close, R.string.bridge_cd_close, Color.WHITE);
        miniCloseBtn.setPadding(dp(6), dp(6), dp(6), dp(6));
        miniCloseBtn.setBackground(new RippleDrawable(
                ColorStateList.valueOf(YT_RIPPLE),
                roundedShape(0xAA000000, Color.TRANSPARENT, 999),
                roundedShape(Color.WHITE, Color.TRANSPARENT, 999)));
        miniCloseBtn.setOnClickListener(v -> {
            miniplayerDismissed = true;
            updateMiniPlayerVisibility();
            syncVideoSubscription();
        });
        LayoutParams mcLp = new LayoutParams(dp(30), dp(30), Gravity.TOP | Gravity.END);
        mcLp.setMargins(0, dp(5), dp(5), 0);
        miniPlayerCard.addView(miniCloseBtn, mcLp);

        FrameLayout miniProgTrack = new FrameLayout(context);
        View mTrackBg = new View(context);
        mTrackBg.setBackgroundColor(0x55FFFFFF);
        miniProgTrack.addView(mTrackBg, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        miniProgressFill = new View(context);
        miniProgressFill.setBackgroundColor(YT_RED);
        miniProgTrack.addView(miniProgressFill, new LayoutParams(0, LayoutParams.MATCH_PARENT, Gravity.START));
        miniPlayerCard.addView(miniProgTrack, new LayoutParams(LayoutParams.MATCH_PARENT, dp(2), Gravity.BOTTOM));

        LayoutParams mpCardLp = new LayoutParams(dp(176), dp(99), Gravity.TOP | Gravity.START);
        addView(miniPlayerCard, mpCardLp);

        updateHomeChipStyles();
        updateSearchFilterChipStyles();
        updateFooterStyles();
        reparentWatchViews(false);
    }

    public void onActivated(VelvetBridgeModels.RemoteAppInfo info,
                            VelvetBridgeModels.MediaPlaybackState media,
                            Bitmap artwork,
                            boolean startOnWatch) {
        homeEmptyRetryCount = 0;
        if (info != null) {
            updateAppInfo(info);
        }
        if (media != null) {
            applyMediaState(media, artwork);
        }
        if (startOnWatch) {
            openWatchScreen(true);
        } else if (currentScreen == Screen.HOME && (!homeLoadedOnce || homeItems.isEmpty())) {
            showScreen(Screen.HOME);
            selectHomeSection(activeHomeSection);
        } else if (currentScreen == Screen.HISTORY && historyItems.isEmpty()) {
            openHistory();
        } else {
            showScreen(currentScreen);
            if (currentScreen == Screen.HOME) {
                renderFeedItems(homeItems, null);
            } else if (currentScreen == Screen.HISTORY) {
                renderFeedItems(historyItems, null);
            } else if (currentScreen == Screen.SEARCH_RESULTS) {
                renderFeedItems(searchResultItems, null);
            }
        }
        startTickingIfNeeded();
        syncVideoSubscription();
    }

    public void onDeactivated() {
        handler.removeCallbacks(tickRunnable);
        handler.removeCallbacks(hideControlsRunnable);
        handler.removeCallbacks(hideDoubleTapFeedbackRunnable);
        handler.removeCallbacks(homeEmptyRetryRunnable);
        handler.removeCallbacks(queueReloadAfterPlayRunnable);
        watchH264View.releaseDecoder();
        miniH264View.releaseDecoder();
        watchArtworkView.setVisibility(VISIBLE);
        miniArtworkView.setVisibility(VISIBLE);
        resetWatchDragTransform();
        if (videoFullscreen) {
            clearVideoFullscreenState();
        }
        hideKeyboard();
        videoSubscribedState = false;
    }

    private void setVideoFullscreen(boolean fs) {
        if (this.videoFullscreen == fs) {
            return;
        }
        this.videoFullscreen = fs;
        watchFullscreenBtn.setImageResource(fs ? R.drawable.ic_velvet_collapse : R.drawable.ic_velvet_expand);
        watchFullscreenBtn.setContentDescription(getContext().getString(
                fs ? R.string.bridge_yt_cd_video_exit_fullscreen : R.string.bridge_yt_cd_video_fullscreen));
        watchExpandBtn.setVisibility(fs ? GONE : VISIBLE);
        watchArtworkView.setScaleType(fs ? ImageView.ScaleType.FIT_CENTER : ImageView.ScaleType.CENTER_CROP);
        host.onVideoFullscreenChanged(fs);
        reparentWatchViews(isLandscapeViewport());
        int w = lastViewportW > 0 ? lastViewportW : getWidth();
        int h = lastViewportH > 0 ? lastViewportH : getHeight();
        updateWatchVideoBoxDimensions(w, h, isLandscapeViewport());
        syncVideoSubscription();
    }

    private void clearVideoFullscreenState() {
        this.videoFullscreen = false;
        watchFullscreenBtn.setImageResource(R.drawable.ic_velvet_expand);
        watchFullscreenBtn.setContentDescription(getContext().getString(R.string.bridge_yt_cd_video_fullscreen));
        watchExpandBtn.setVisibility(VISIBLE);
        watchArtworkView.setScaleType(ImageView.ScaleType.CENTER_CROP);
        watchFullscreenSlot.setVisibility(GONE);
        watchControlsOverlay.setPadding(0, 0, 0, 0);
        host.onVideoFullscreenChanged(false);
    }

    public void setExpandedState(boolean expanded) {
        this.expanded = expanded;
        int icon = expanded ? R.drawable.ic_velvet_collapse : R.drawable.ic_velvet_expand;
        int cd = expanded ? R.string.bridge_cd_collapse : R.string.bridge_cd_expand;
        topExpandBtn.setImageResource(icon);
        topExpandBtn.setContentDescription(getContext().getString(cd));
        watchExpandBtn.setImageResource(icon);
        watchExpandBtn.setContentDescription(getContext().getString(cd));
        syncVideoSubscription();
    }

    public void updateAppInfo(VelvetBridgeModels.RemoteAppInfo info) {
        this.currentAppInfo = info;
        boolean visible = info != null && info.windowVisible;
        int tint = visible ? YT_RED : YT_TEXT;
        int cd = visible ? R.string.bridge_cd_window_hide : R.string.bridge_cd_window_show;
        topWindowBtn.setColorFilter(tint);
        topWindowBtn.setContentDescription(getContext().getString(cd));
        watchWindowBtn.setColorFilter(Color.WHITE);
        watchWindowBtn.setContentDescription(getContext().getString(cd));
        if (visible) {
            watchWindowBtn.setColorFilter(YT_RED);
        }
    }

    public void applyVideoFrame(Bitmap frame) {
        if (frame == null) return;
        lastVideoBitmap = frame;
        if (currentScreen == Screen.WATCH) {
            watchVideoFrameView.setImageBitmap(frame);
            if (watchVideoFrameView.getVisibility() != VISIBLE) {
                watchVideoFrameView.setVisibility(VISIBLE);
            }
        } else if (miniPlayerCard.getVisibility() == VISIBLE) {
            miniVideoFrameView.setImageBitmap(frame);
            if (miniVideoFrameView.getVisibility() != VISIBLE) {
                miniVideoFrameView.setVisibility(VISIBLE);
            }
        }
    }

    public void applyH264Packet(byte[] packet, int offset, int length, int width, int height, boolean keyFrame) {
        if (currentScreen == Screen.WATCH) {
            if (watchH264View.getVisibility() != VISIBLE) {
                handler.post(() -> {
                    if (currentScreen == Screen.WATCH && watchH264View.getVisibility() != VISIBLE) {
                        watchH264View.setVisibility(VISIBLE);
                    }
                });
            }
            watchH264View.feedPacket(packet, offset, length, width, height, keyFrame);
        } else if (miniPlayerCard.getVisibility() == VISIBLE) {
            if (miniH264View.getVisibility() != VISIBLE) {
                handler.post(() -> {
                    if (miniPlayerCard.getVisibility() == VISIBLE && miniH264View.getVisibility() != VISIBLE) {
                        miniH264View.setVisibility(VISIBLE);
                    }
                });
            }
            miniH264View.feedPacket(packet, offset, length, width, height, keyFrame);
        }
    }

    private void toggleQualityMenu() {
        boolean show = watchQualityMenu.getVisibility() != VISIBLE;
        if (show) {
            updateQualityMenuStyles();
            watchQualityMenu.setVisibility(VISIBLE);
            handler.removeCallbacks(hideControlsRunnable);
        } else {
            watchQualityMenu.setVisibility(GONE);
            scheduleControlsAutoHide();
        }
    }

    private void updateQualityMenuStyles() {
        for (int i = 0; i < QUALITY_OPTIONS.length; i++) {
            String q = QUALITY_OPTIONS[i];
            boolean selected = q.equalsIgnoreCase(currentVideoQuality);
            qualityOptionViews[i].setText(selected ? ("●  " + q) : ("    " + q));
            qualityOptionViews[i].setTextColor(selected ? YT_RED : YT_TEXT);
        }
    }

    public void applyMediaState(VelvetBridgeModels.MediaPlaybackState state, Bitmap artwork) {
        if (state == null) return;
        currentMedia = state;
        if (artwork != null) {
            lastArtworkBitmap = artwork;
        }

        if (state.accountAvatarUrl != null && !state.accountAvatarUrl.isEmpty()
                && !state.accountAvatarUrl.equals(cachedAccountAvatarUrl)) {
            cachedAccountAvatarUrl = state.accountAvatarUrl;
            loadImageInto(footerAvatarImg, cachedAccountAvatarUrl, R.drawable.ic_velvet_person, 0, true);
        }

        boolean playing = state.isPlaying();
        watchPlayPauseBtn.setImageResource(playing ? R.drawable.ic_velvet_pause : R.drawable.ic_velvet_play);
        watchPlayPauseBtn.setContentDescription(getContext().getString(
                playing ? R.string.bridge_cd_pause : R.string.bridge_cd_play));
        miniPlayPauseBtn.setImageResource(playing ? R.drawable.ic_velvet_pause : R.drawable.ic_velvet_play);
        miniPlayPauseBtn.setContentDescription(getContext().getString(
                playing ? R.string.bridge_cd_pause : R.string.bridge_cd_play));

        watchTitleText.setText(state.title.isEmpty() ? getContext().getString(R.string.bridge_nothing_playing) : state.title);
        watchChannelName.setText(state.artist);
        watchChannelName.setVisibility(state.artist.isEmpty() ? GONE : VISIBLE);

        if (state.channelAvatarUrl != null && !state.channelAvatarUrl.isEmpty()) {
            watchChannelAvatar.setVisibility(VISIBLE);
            setChannelNameMarginStart(dp(10));
            loadImageInto(watchChannelAvatar, state.channelAvatarUrl, R.drawable.ic_velvet_person, 0, true);
        } else {
            watchChannelAvatar.setTag(null);
            watchChannelAvatar.setVisibility(GONE);
            setChannelNameMarginStart(0);
        }

        // Subscribe pill state
        if (state.subscribed) {
            watchSubscribeBtn.setText(R.string.bridge_yt_subscribed);
            watchSubscribeBtn.setTextColor(YT_TEXT);
            watchSubscribeBtn.setBackground(new RippleDrawable(
                    ColorStateList.valueOf(YT_RIPPLE),
                    roundedShape(YT_PILL, Color.TRANSPARENT, 999),
                    roundedShape(Color.WHITE, Color.TRANSPARENT, 999)));
        } else {
            watchSubscribeBtn.setText(R.string.bridge_yt_subscribe);
            watchSubscribeBtn.setTextColor(YT_BG);
            watchSubscribeBtn.setBackground(new RippleDrawable(
                    ColorStateList.valueOf(YT_RIPPLE),
                    roundedShape(YT_TEXT, Color.TRANSPARENT, 999),
                    roundedShape(Color.WHITE, Color.TRANSPARENT, 999)));
        }

        // Like / Dislike colors
        watchLikeBtn.setColorFilter(state.liked ? YT_RED : YT_TEXT);
        watchDislikeBtn.setColorFilter(state.disliked ? YT_RED : YT_TEXT);
        watchSkipAdBtn.setVisibility(state.canSkipAd ? VISIBLE : GONE);

        if (state.videoQuality != null && !state.videoQuality.isEmpty()) {
            currentVideoQuality = state.videoQuality;
            updateQualityMenuStyles();
        }

        // Artwork fallback
        if (artwork != null) {
            watchArtworkView.setTag(null);
            watchArtworkView.setImageBitmap(artwork);
            watchArtworkView.setPadding(0, 0, 0, 0);
            miniArtworkView.setTag(null);
            miniArtworkView.setImageBitmap(artwork);
            miniArtworkView.setPadding(0, 0, 0, 0);
        } else if (state.artworkUrl != null && !state.artworkUrl.isEmpty()) {
            loadImageInto(watchArtworkView, state.artworkUrl, R.drawable.ic_velvet_app_youtube, 36, false);
            loadImageInto(miniArtworkView, state.artworkUrl, R.drawable.ic_velvet_app_youtube, 18, false);
        }

        updateProgressViews();
        updateMiniPlayerVisibility();
        startTickingIfNeeded();
    }

    public void showItems(VelvetBridgeModels.AppItemsPayload payload) {
        if (payload == null) return;
        String sec = payload.section != null ? payload.section : "";
        List<VelvetBridgeModels.MediaItem> items = payload.items != null ? payload.items : Collections.emptyList();

        if ("queue".equalsIgnoreCase(sec)) {
            currentQueueItems = items;
            renderQueueItems();
            return;
        }
        if ("search".equalsIgnoreCase(sec)) {
            searchResultItems = items;
            if (currentScreen == Screen.SEARCH_RESULTS) {
                renderFeedItems(searchResultItems, payload.note);
            }
            return;
        }
        if ("history".equalsIgnoreCase(sec)) {
            historyItems = items;
            if (currentScreen == Screen.HISTORY) {
                renderFeedItems(historyItems, payload.note);
            }
            return;
        }

        homeItems = items;
        if (homeItems.isEmpty() && homeEmptyRetryCount < 1 && currentScreen == Screen.HOME) {
            homeEmptyRetryCount++;
            handler.removeCallbacks(homeEmptyRetryRunnable);
            handler.postDelayed(homeEmptyRetryRunnable, 1800L);
            showFeedLoading();
            return;
        }
        homeEmptyRetryCount = 0;
        if (currentScreen == Screen.HOME) {
            renderFeedItems(homeItems, payload.note);
        }
    }

    public boolean handleBackPressed() {
        if (currentScreen == Screen.SEARCH_INPUT) {
            closeSearchInput();
            return true;
        }
        if (currentScreen == Screen.WATCH && videoFullscreen) {
            setVideoFullscreen(false);
            return true;
        }
        if (currentScreen == Screen.WATCH) {
            minimizeWatchToHome();
            return true;
        }
        if (currentScreen == Screen.SEARCH_RESULTS || currentScreen == Screen.HISTORY) {
            openHome();
            return true;
        }
        return false;
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w > 0 && h > 0 && (w != oldw || h != oldh)) {
            onViewportSizeChanged(w, h);
        }
    }

    private boolean isLandscapeViewport() {
        if (lastViewportW > 0 && lastViewportH > 0) {
            return lastViewportW > lastViewportH;
        }
        if (getWidth() > 0 && getHeight() > 0) {
            return getWidth() > getHeight();
        }
        return getResources().getDisplayMetrics().widthPixels > getResources().getDisplayMetrics().heightPixels;
    }

    private void setChannelNameMarginStart(int px) {
        LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) watchChannelName.getLayoutParams();
        if (lp != null && lp.getMarginStart() != px) {
            lp.setMarginStart(px);
            watchChannelName.setLayoutParams(lp);
        }
    }

    public void onViewportSizeChanged(int w, int h) {
        if (w <= 0 || h <= 0) return;
        lastViewportW = w;
        lastViewportH = h;
        boolean landscape = w > h;
        lastSplitLandscape = landscape;

        if (currentScreen == Screen.WATCH) {
            if (!videoFullscreen && (lastWatchLandscape == null || lastWatchLandscape != landscape)) {
                reparentWatchViews(landscape);
            }
            updateWatchVideoBoxDimensions(w, h, landscape);
        } else if (lastRenderedFeedLandscape == null || lastRenderedFeedLandscape != landscape) {
            if (currentScreen == Screen.HOME) {
                renderFeedItems(homeItems, null);
            } else if (currentScreen == Screen.HISTORY) {
                renderFeedItems(historyItems, null);
            } else if (currentScreen == Screen.SEARCH_RESULTS) {
                renderFeedItems(searchResultItems, null);
            }
        }
        clampOrPlaceMiniPlayer(w, h);
        updateProgressViews();
    }

    private void showScreen(Screen screen) {
        this.currentScreen = screen;
        if (screen == Screen.HOME || screen == Screen.HISTORY || screen == Screen.SEARCH_RESULTS) {
            lastFeedScreen = screen;
        }

        if (screen != Screen.WATCH && videoFullscreen) {
            clearVideoFullscreenState();
        }
        if (screen != Screen.SEARCH_INPUT) {
            hideKeyboard();
        }

        browseRoot.setVisibility(screen == Screen.HOME || screen == Screen.HISTORY || screen == Screen.SEARCH_RESULTS ? VISIBLE : GONE);
        searchInputRoot.setVisibility(screen == Screen.SEARCH_INPUT ? VISIBLE : GONE);
        watchRoot.setVisibility(screen == Screen.WATCH ? VISIBLE : GONE);

        topBar.setVisibility(screen == Screen.HOME || screen == Screen.HISTORY ? VISIBLE : GONE);
        brandGroup.setVisibility(screen == Screen.HOME ? VISIBLE : GONE);
        historyHeaderTitle.setVisibility(screen == Screen.HISTORY ? VISIBLE : GONE);
        homeChipsScroll.setVisibility(screen == Screen.HOME ? VISIBLE : GONE);
        searchResultsHeader.setVisibility(screen == Screen.SEARCH_RESULTS ? VISIBLE : GONE);
        footerBar.setVisibility(screen == Screen.HOME || screen == Screen.HISTORY || screen == Screen.SEARCH_RESULTS ? VISIBLE : GONE);

        updateFooterStyles();
        updateMiniPlayerVisibility();

        if (screen == Screen.WATCH) {
            miniH264View.releaseDecoder();
            miniH264View.setVisibility(GONE);
            miniArtworkView.setVisibility(VISIBLE);
            watchH264View.setVisibility(VISIBLE);
            int w = lastViewportW > 0 ? lastViewportW : (getWidth() > 0 ? getWidth() : getResources().getDisplayMetrics().widthPixels);
            int h = lastViewportH > 0 ? lastViewportH : (getHeight() > 0 ? getHeight() : getResources().getDisplayMetrics().heightPixels);
            boolean landscape = w > h;
            lastSplitLandscape = landscape;
            reparentWatchViews(landscape);
            updateWatchVideoBoxDimensions(w, h, landscape);
            host.onKeyframeRequested();
        } else {
            watchH264View.releaseDecoder();
            watchH264View.setVisibility(GONE);
            watchArtworkView.setVisibility(VISIBLE);
        }

        syncVideoSubscription();
    }

    private void openHome() {
        showScreen(Screen.HOME);
        if (!homeLoadedOnce || homeItems.isEmpty()) {
            selectHomeSection(activeHomeSection);
        } else {
            renderFeedItems(homeItems, null);
        }
    }

    private void selectHomeSection(String section) {
        homeLoadedOnce = true;
        homeEmptyRetryCount = 0;
        handler.removeCallbacks(homeEmptyRetryRunnable);
        activeHomeSection = section;
        homeItems = Collections.emptyList();
        updateHomeChipStyles();
        showFeedLoading();
        host.onBrowse(section);
    }

    private void openHistory() {
        showScreen(Screen.HISTORY);
        showFeedLoading();
        host.onBrowse("history");
    }

    private void openSearchInput(String initialQuery) {
        showScreen(Screen.SEARCH_INPUT);
        searchEditText.setText(initialQuery != null ? initialQuery : "");
        searchEditText.setSelection(searchEditText.getText().length());
        renderRecentSearches();
        searchEditText.requestFocus();
        post(() -> {
            InputMethodManager imm = (InputMethodManager) getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) {
                imm.showSoftInput(searchEditText, InputMethodManager.SHOW_IMPLICIT);
            }
        });
    }

    private void closeSearchInput() {
        hideKeyboard();
        showScreen(lastFeedScreen);
    }

    private void submitSearchFromInput() {
        String q = searchEditText.getText() != null ? searchEditText.getText().toString().trim() : "";
        if (q.isEmpty()) return;
        saveRecentSearch(q);
        activeSearchQuery = q;
        activeSearchFilterIdx = 0;
        updateSearchFilterChipStyles();
        runSearch(q);
    }

    private void runSearch(String rawQuery) {
        String q = rawQuery != null ? rawQuery.trim() : "";
        if (q.isEmpty()) return;
        activeSearchQuery = q;
        searchQueryPill.setText(q);
        showScreen(Screen.SEARCH_RESULTS);
        showFeedLoading();
        String prefix = SEARCH_FILTER_PREFIXES[activeSearchFilterIdx];
        host.onSearch(prefix + q);
    }

    private void openWatchScreen(boolean forceReloadQueue) {
        miniplayerDismissed = false;
        showScreen(Screen.WATCH);
        setWatchControlsVisible(false);
        if (lastVideoBitmap != null) {
            watchVideoFrameView.setImageBitmap(lastVideoBitmap);
            watchVideoFrameView.setVisibility(VISIBLE);
        }
        if (forceReloadQueue || currentQueueItems.isEmpty()) {
            showQueueLoading();
            host.onBrowse("queue");
        } else {
            renderQueueItems();
        }
        startTickingIfNeeded();
        syncVideoSubscription();
    }

    private void minimizeWatchToHome() {
        resetWatchDragTransform();
        setWatchControlsVisible(false);
        showScreen(Screen.HOME);
        if (!homeLoadedOnce || homeItems.isEmpty()) {
            selectHomeSection(activeHomeSection);
        } else {
            renderFeedItems(homeItems, null);
        }
        updateMiniPlayerVisibility();
        syncVideoSubscription();
    }

    private void resetWatchDragTransform() {
        watchRoot.animate().cancel();
        watchRoot.setTranslationY(0f);
        watchRoot.setScaleX(1f);
        watchRoot.setScaleY(1f);
        watchSwipingDown = false;
        watchSwipingUp = false;
    }

    private void handleVideoItemClick(VelvetBridgeModels.MediaItem item) {
        if (item == null) return;
        // Optimistic UI update while PC starts playback
        watchTitleText.setText(item.title);
        String chName = extractChannelFromSubtitle(item.subtitle);
        watchChannelName.setText(chName);
        watchChannelName.setVisibility(chName.isEmpty() ? GONE : VISIBLE);
        if (item.channelAvatarUrl != null && !item.channelAvatarUrl.isEmpty()) {
            watchChannelAvatar.setVisibility(VISIBLE);
            setChannelNameMarginStart(dp(10));
            loadImageInto(watchChannelAvatar, item.channelAvatarUrl, R.drawable.ic_velvet_person, 0, true);
        } else {
            watchChannelAvatar.setTag(null);
            watchChannelAvatar.setVisibility(GONE);
            setChannelNameMarginStart(0);
        }
        if (item.thumbnailUrl != null && !item.thumbnailUrl.isEmpty()) {
            loadImageInto(watchArtworkView, item.thumbnailUrl, R.drawable.ic_velvet_app_youtube, 36, false);
            loadImageInto(miniArtworkView, item.thumbnailUrl, R.drawable.ic_velvet_app_youtube, 18, false);
        }
        lastVideoBitmap = null;
        watchVideoFrameView.setVisibility(GONE);
        miniVideoFrameView.setVisibility(GONE);
        miniplayerDismissed = false;

        host.onPlayItem(item);
        showScreen(Screen.WATCH);
        setWatchControlsVisible(false);

        handler.removeCallbacks(queueReloadAfterPlayRunnable);
        handler.postDelayed(queueReloadAfterPlayRunnable, 1200L);
    }

    private void performRelativeSeek(long deltaMs) {
        if (currentMedia == null || currentMedia.durationMs <= 0L) {
            return;
        }
        long est = currentMedia.estimatePositionMs(System.currentTimeMillis());
        long target = Math.max(0L, Math.min(currentMedia.durationMs, est + deltaMs));
        host.onCommand("seek", target);
        watchTimeText.setText(formatTime(target) + " / " + formatTime(currentMedia.durationMs));
        watchSeekBar.setProgress((int) Math.round((target * 1000.0) / currentMedia.durationMs));

        doubleTapFeedbackPill.setText(deltaMs < 0 ? "« 10s" : "10s »");
        LayoutParams flp = (LayoutParams) doubleTapFeedbackPill.getLayoutParams();
        flp.gravity = deltaMs < 0 ? (Gravity.CENTER_VERTICAL | Gravity.START) : (Gravity.CENTER_VERTICAL | Gravity.END);
        flp.setMargins(deltaMs < 0 ? dp(28) : 0, 0, deltaMs > 0 ? dp(28) : 0, 0);
        doubleTapFeedbackPill.setLayoutParams(flp);
        doubleTapFeedbackPill.setVisibility(VISIBLE);
        handler.removeCallbacks(hideDoubleTapFeedbackRunnable);
        handler.postDelayed(hideDoubleTapFeedbackRunnable, 650L);
    }

    private void setWatchControlsVisible(boolean visible) {
        watchControlsVisible = visible;
        watchControlsOverlay.setVisibility(visible ? VISIBLE : GONE);
        watchThinProgressContainer.setVisibility(visible ? GONE : VISIBLE);
        if (!visible) {
            watchQualityMenu.setVisibility(GONE);
        }
        handler.removeCallbacks(hideControlsRunnable);
        if (visible) {
            scheduleControlsAutoHide();
        }
    }

    private void scheduleControlsAutoHide() {
        handler.removeCallbacks(hideControlsRunnable);
        if (currentMedia != null && currentMedia.isPlaying() && !watchSeeking) {
            handler.postDelayed(hideControlsRunnable, AUTO_HIDE_CONTROLS_MS);
        }
    }

    private void reparentWatchViews(boolean landscape) {
        if (videoFullscreen) {
            detachFromParent(watchVideoBox);
            watchPortraitRoot.setVisibility(GONE);
            watchLandscapeRoot.setVisibility(GONE);
            watchFullscreenSlot.setVisibility(VISIBLE);
            watchFullscreenSlot.addView(watchVideoBox, new FrameLayout.LayoutParams(
                    LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT, Gravity.CENTER));
            watchControlsOverlay.setPadding(dp(10), dp(10), dp(10), dp(10));
            return;
        }

        watchFullscreenSlot.setVisibility(GONE);
        watchControlsOverlay.setPadding(0, 0, 0, 0);
        lastWatchLandscape = landscape;
        detachFromParent(watchVideoBox);
        detachFromParent(watchMetaBlock);
        detachFromParent(watchActionsRow);
        detachFromParent(watchQueueContainer);

        if (landscape) {
            watchPortraitRoot.setVisibility(GONE);
            watchLandscapeRoot.setVisibility(VISIBLE);

            watchLandscapeLeft.addView(watchVideoBox, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(180)));
            watchMetaBlock.setPadding(dp(2), dp(8), dp(2), dp(2));
            watchLandscapeLeft.addView(watchMetaBlock, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

            watchActionsRow.setPadding(dp(0), dp(0), dp(0), dp(8));
            watchLandscapeRight.addView(watchActionsRow, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
            detachFromParent(watchLandscapeQueueScroll);
            watchLandscapeQueueScroll.removeAllViews();
            watchLandscapeQueueScroll.addView(watchQueueContainer, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
            watchLandscapeRight.addView(watchLandscapeQueueScroll, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f));
        } else {
            watchLandscapeRoot.setVisibility(GONE);
            watchPortraitRoot.setVisibility(VISIBLE);

            watchPortraitVideoSlot.addView(watchVideoBox, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(210)));
            watchPortraitBody.removeAllViews();
            watchMetaBlock.setPadding(dp(12), dp(10), dp(12), dp(6));
            watchPortraitBody.addView(watchMetaBlock, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
            watchActionsRow.setPadding(dp(12), dp(2), dp(12), dp(12));
            watchPortraitBody.addView(watchActionsRow, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
            watchPortraitBody.addView(watchQueueContainer, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        }
        renderQueueItems();
    }

    private void updateWatchVideoBoxDimensions(int w, int h, boolean landscape) {
        if (videoFullscreen) {
            ViewGroup.LayoutParams flp = watchVideoBox.getLayoutParams();
            if (flp != null && (flp.width != LayoutParams.MATCH_PARENT || flp.height != LayoutParams.MATCH_PARENT)) {
                flp.width = LayoutParams.MATCH_PARENT;
                flp.height = LayoutParams.MATCH_PARENT;
                watchVideoBox.setLayoutParams(flp);
            }
            return;
        }
        if (w <= 0 || h <= 0) return;
        if (!(watchVideoBox.getLayoutParams() instanceof LinearLayout.LayoutParams)) return;
        LinearLayout.LayoutParams vlp = (LinearLayout.LayoutParams) watchVideoBox.getLayoutParams();
        if (landscape) {
            int maxVideoH = Math.max(dp(120), h - dp(108));
            int availLeftW = Math.round((w - dp(30)) * (1.45f / 2.45f));
            int idealH = Math.round(availLeftW * 9f / 16f);
            vlp.width = LayoutParams.MATCH_PARENT;
            vlp.height = Math.min(idealH, maxVideoH);
        } else {
            int idealH = Math.round(w * 9f / 16f);
            int maxH = Math.round(h * 0.42f);
            vlp.width = LayoutParams.MATCH_PARENT;
            vlp.height = Math.max(dp(150), Math.min(idealH, maxH));
        }
        watchVideoBox.setLayoutParams(vlp);
    }

    private void updateMiniPlayerVisibility() {
        boolean hasActive = currentMedia != null && (!currentMedia.title.isEmpty() || currentMedia.isPlaying());
        boolean onBrowseScreen = currentScreen == Screen.HOME
                || currentScreen == Screen.HISTORY
                || currentScreen == Screen.SEARCH_RESULTS;
        boolean show = onBrowseScreen && hasActive && !miniplayerDismissed;
        miniPlayerCard.setVisibility(show ? VISIBLE : GONE);
        if (show) {
            miniH264View.setVisibility(VISIBLE);
            if (lastVideoBitmap != null) {
                miniVideoFrameView.setImageBitmap(lastVideoBitmap);
                miniVideoFrameView.setVisibility(VISIBLE);
            }
            post(() -> clampOrPlaceMiniPlayer(getWidth(), getHeight()));
            host.onKeyframeRequested();
        } else {
            miniH264View.releaseDecoder();
            miniH264View.setVisibility(GONE);
            miniArtworkView.setVisibility(VISIBLE);
        }
    }

    private void clampOrPlaceMiniPlayer(int parentW, int parentH) {
        if (parentW <= 0 || parentH <= 0) {
            return;
        }
        int cardW = dp(176);
        int cardH = dp(99);
        int footerH = dp(52);
        int pad = dp(8);
        if (!hasMiniPlayerPositioned) {
            miniPlayerCard.setTranslationX(dp(12));
            miniPlayerCard.setTranslationY(Math.max(pad, parentH - footerH - pad - cardH));
        }
        float minX = pad;
        float maxX = Math.max(minX, parentW - pad - cardW);
        float minY = pad;
        float maxY = Math.max(minY, parentH - footerH - pad - cardH);
        miniPlayerCard.setTranslationX(Math.max(minX, Math.min(maxX, miniPlayerCard.getTranslationX())));
        miniPlayerCard.setTranslationY(Math.max(minY, Math.min(maxY, miniPlayerCard.getTranslationY())));
    }

    private void syncVideoSubscription() {
        boolean isVisible = getVisibility() == VISIBLE;
        if (isVisible && currentScreen == Screen.WATCH) {
            int maxW = 1920;
            int fps = 60;
            if (!videoSubscribedState || videoSubscribedMaxW != maxW || videoSubscribedFps != fps) {
                videoSubscribedState = true;
                videoSubscribedMaxW = maxW;
                videoSubscribedFps = fps;
                host.onVideoSubscriptionNeeded(true, maxW, fps);
            }
        } else if (isVisible && miniPlayerCard.getVisibility() == VISIBLE) {
            int maxW = 854;
            int fps = 30;
            if (!videoSubscribedState || videoSubscribedMaxW != maxW || videoSubscribedFps != fps) {
                videoSubscribedState = true;
                videoSubscribedMaxW = maxW;
                videoSubscribedFps = fps;
                host.onVideoSubscriptionNeeded(true, maxW, fps);
            }
        } else {
            if (videoSubscribedState) {
                videoSubscribedState = false;
                host.onVideoSubscriptionNeeded(false, 0, 0);
            }
        }
    }

    private void showFeedLoading() {
        feedContainer.removeAllViews();
        feedScroll.scrollTo(0, 0);
        TextView tv = makeText(13.5f, YT_TEXT_SEC, false);
        tv.setText(R.string.bridge_loading);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(16), dp(36), dp(16), dp(36));
        feedContainer.addView(tv, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
    }

    private void showQueueLoading() {
        watchQueueContainer.removeAllViews();
        TextView tv = makeText(13f, YT_TEXT_SEC, false);
        tv.setText(R.string.bridge_loading);
        tv.setPadding(dp(12), dp(18), dp(12), dp(18));
        watchQueueContainer.addView(tv, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
    }

    private void renderFeedItems(List<VelvetBridgeModels.MediaItem> items, String note) {
        feedContainer.removeAllViews();
        feedScroll.scrollTo(0, 0);

        if (note != null && !note.isEmpty()) {
            TextView noteView = makeText(12.5f, YT_TEXT_SEC, false);
            noteView.setText(note);
            noteView.setPadding(dp(12), dp(4), dp(12), dp(8));
            feedContainer.addView(noteView);
        }

        if (items == null || items.isEmpty()) {
            TextView empty = makeText(13.5f, YT_TEXT_SEC, false);
            empty.setText(R.string.bridge_empty_items);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(dp(16), dp(36), dp(16), dp(36));
            feedContainer.addView(empty, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
            return;
        }

        boolean landscape = isLandscapeViewport();
        lastRenderedFeedLandscape = landscape;

        if (currentScreen == Screen.SEARCH_RESULTS && landscape) {
            // Landscape Search Results: horizontal split card (Image 5)
            feedContainer.setPadding(dp(12), dp(4), dp(12), dp(72));
            for (VelvetBridgeModels.MediaItem item : items) {
                View card = buildHorizontalSearchCard(item);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
                lp.bottomMargin = dp(12);
                feedContainer.addView(card, lp);
            }
        } else if (landscape) {
            // Landscape Home/History: 2-column grid (Image 2)
            feedContainer.setPadding(dp(12), dp(4), dp(12), dp(72));
            for (int i = 0; i < items.size(); i += 2) {
                LinearLayout row = new LinearLayout(getContext());
                row.setOrientation(LinearLayout.HORIZONTAL);
                View leftCard = buildVerticalVideoCard(items.get(i), true, true);
                LinearLayout.LayoutParams lLp = new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
                lLp.setMarginEnd(dp(5));
                row.addView(leftCard, lLp);

                if (i + 1 < items.size()) {
                    View rightCard = buildVerticalVideoCard(items.get(i + 1), true, true);
                    LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
                    rLp.setMarginStart(dp(5));
                    row.addView(rightCard, rLp);
                } else {
                    View spacer = new View(getContext());
                    LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(0, 1, 1f);
                    sLp.setMarginStart(dp(5));
                    row.addView(spacer, sLp);
                }

                LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
                rowLp.bottomMargin = dp(16);
                feedContainer.addView(row, rowLp);
            }
        } else {
            // Portrait Home/History/Search Results: 1-column full-width cards (Images 1 & 6)
            feedContainer.setPadding(dp(0), dp(2), dp(0), dp(76));
            for (VelvetBridgeModels.MediaItem item : items) {
                View card = buildVerticalVideoCard(item, false, true);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
                lp.bottomMargin = dp(18);
                feedContainer.addView(card, lp);
            }
        }
    }

    private void renderQueueItems() {
        watchQueueContainer.removeAllViews();
        if (currentQueueItems.isEmpty()) {
            TextView empty = makeText(13f, YT_TEXT_SEC, false);
            empty.setText(R.string.bridge_empty_items);
            empty.setPadding(dp(12), dp(16), dp(12), dp(16));
            watchQueueContainer.addView(empty);
            return;
        }

        boolean landscape = isLandscapeViewport();
        for (VelvetBridgeModels.MediaItem item : currentQueueItems) {
            if (landscape) {
                View row = buildCompactQueueCard(item);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
                lp.bottomMargin = dp(10);
                watchQueueContainer.addView(row, lp);
            } else {
                View card = buildVerticalVideoCard(item, false, false);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
                lp.bottomMargin = dp(18);
                watchQueueContainer.addView(card, lp);
            }
        }
    }

    private View buildVerticalVideoCard(final VelvetBridgeModels.MediaItem item, boolean roundedGridCard, boolean allowAvatar) {
        LinearLayout card = new LinearLayout(getContext());
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(new RippleDrawable(ColorStateList.valueOf(YT_RIPPLE), null, null));
        card.setOnClickListener(v -> handleVideoItemClick(item));

        FrameLayout thumbBox = new FrameLayout(getContext());
        int radius = roundedGridCard ? 12 : 0;
        thumbBox.setBackground(roundedShape(YT_SURFACE, Color.TRANSPARENT, radius));
        if (radius > 0) thumbBox.setClipToOutline(true);

        ImageView thumb = new ImageView(getContext());
        thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
        thumbBox.addView(thumb, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        loadImageInto(thumb, item.thumbnailUrl, R.drawable.ic_velvet_app_youtube, 24, false);

        if (!item.duration.isEmpty()) {
            TextView dur = makeDurationBadge(item.duration);
            LayoutParams dLp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.END);
            dLp.setMargins(0, 0, dp(8), dp(8));
            thumbBox.addView(dur, dLp);
        }

        // Enforce 16:9 ratio dynamically on layout
        final AspectFrameLayout ratioBox = new AspectFrameLayout(getContext(), 16f / 9f);
        ratioBox.addView(thumbBox, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        card.addView(ratioBox, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        LinearLayout infoRow = new LinearLayout(getContext());
        infoRow.setOrientation(LinearLayout.HORIZONTAL);
        infoRow.setGravity(Gravity.TOP);
        infoRow.setPadding(roundedGridCard ? dp(2) : dp(12), dp(10), roundedGridCard ? dp(2) : dp(12), dp(0));

        boolean showAvatar = allowAvatar && item.channelAvatarUrl != null && !item.channelAvatarUrl.isEmpty();
        if (showAvatar) {
            ImageView avatar = new ImageView(getContext());
            avatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
            avatar.setBackground(roundedShape(YT_PILL, Color.TRANSPARENT, 999));
            avatar.setClipToOutline(true);
            loadImageInto(avatar, item.channelAvatarUrl, R.drawable.ic_velvet_person, 6, true);
            infoRow.addView(avatar, new LinearLayout.LayoutParams(dp(roundedGridCard ? 30 : 36), dp(roundedGridCard ? 30 : 36)));
        }

        LinearLayout textCol = new LinearLayout(getContext());
        textCol.setOrientation(LinearLayout.VERTICAL);
        TextView title = makeText(roundedGridCard ? 13f : 14.5f, YT_TEXT, true);
        title.setText(item.title);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        textCol.addView(title);

        if (!item.subtitle.isEmpty()) {
            TextView sub = makeText(roundedGridCard ? 11.5f : 12.5f, YT_TEXT_SEC, false);
            sub.setText(item.subtitle);
            sub.setMaxLines(2);
            sub.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
            sLp.topMargin = dp(2);
            textCol.addView(sub, sLp);
        }

        LinearLayout.LayoutParams tcLp = new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        tcLp.setMarginStart(showAvatar ? dp(10) : 0);
        infoRow.addView(textCol, tcLp);
        card.addView(infoRow, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        return card;
    }

    private View buildHorizontalSearchCard(final VelvetBridgeModels.MediaItem item) {
        LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.TOP);
        row.setBackground(new RippleDrawable(ColorStateList.valueOf(YT_RIPPLE), null, null));
        row.setOnClickListener(v -> handleVideoItemClick(item));

        AspectFrameLayout ratioBox = new AspectFrameLayout(getContext(), 16f / 9f);
        FrameLayout thumbBox = new FrameLayout(getContext());
        thumbBox.setBackground(roundedShape(YT_SURFACE, Color.TRANSPARENT, 12));
        thumbBox.setClipToOutline(true);

        ImageView thumb = new ImageView(getContext());
        thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
        thumbBox.addView(thumb, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        loadImageInto(thumb, item.thumbnailUrl, R.drawable.ic_velvet_app_youtube, 20, false);

        if (!item.duration.isEmpty()) {
            TextView dur = makeDurationBadge(item.duration);
            LayoutParams dLp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.END);
            dLp.setMargins(0, 0, dp(6), dp(6));
            thumbBox.addView(dur, dLp);
        }
        ratioBox.addView(thumbBox, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        row.addView(ratioBox, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 0.45f));

        LinearLayout textCol = new LinearLayout(getContext());
        textCol.setOrientation(LinearLayout.VERTICAL);
        TextView title = makeText(14f, YT_TEXT, true);
        title.setText(item.title);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        textCol.addView(title);

        if (!item.subtitle.isEmpty()) {
            TextView sub = makeText(12f, YT_TEXT_SEC, false);
            sub.setText(item.subtitle);
            sub.setMaxLines(2);
            sub.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
            sLp.topMargin = dp(4);
            textCol.addView(sub, sLp);
        }

        if (item.channelAvatarUrl != null && !item.channelAvatarUrl.isEmpty()) {
            LinearLayout chLine = new LinearLayout(getContext());
            chLine.setOrientation(LinearLayout.HORIZONTAL);
            chLine.setGravity(Gravity.CENTER_VERTICAL);
            ImageView chAv = new ImageView(getContext());
            chAv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            chAv.setBackground(roundedShape(YT_PILL, Color.TRANSPARENT, 999));
            chAv.setClipToOutline(true);
            loadImageInto(chAv, item.channelAvatarUrl, R.drawable.ic_velvet_person, 4, true);
            chLine.addView(chAv, new LinearLayout.LayoutParams(dp(22), dp(22)));
            LinearLayout.LayoutParams clLp = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
            clLp.topMargin = dp(6);
            textCol.addView(chLine, clLp);
        }

        LinearLayout.LayoutParams tcLp = new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 0.55f);
        tcLp.setMarginStart(dp(12));
        row.addView(textCol, tcLp);
        return row;
    }

    private View buildCompactQueueCard(final VelvetBridgeModels.MediaItem item) {
        LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.TOP);
        row.setBackground(new RippleDrawable(
                ColorStateList.valueOf(YT_RIPPLE),
                null,
                roundedShape(Color.WHITE, Color.TRANSPARENT, 10)));
        row.setOnClickListener(v -> handleVideoItemClick(item));

        FrameLayout thumbBox = new FrameLayout(getContext());
        thumbBox.setBackground(roundedShape(YT_SURFACE, Color.TRANSPARENT, 8));
        thumbBox.setClipToOutline(true);
        ImageView thumb = new ImageView(getContext());
        thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
        thumbBox.addView(thumb, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        loadImageInto(thumb, item.thumbnailUrl, R.drawable.ic_velvet_app_youtube, 16, false);

        if (!item.duration.isEmpty()) {
            TextView dur = makeDurationBadge(item.duration);
            dur.setTextSize(10f);
            dur.setPadding(dp(4), dp(1), dp(4), dp(1));
            LayoutParams dLp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.END);
            dLp.setMargins(0, 0, dp(4), dp(4));
            thumbBox.addView(dur, dLp);
        }
        row.addView(thumbBox, new LinearLayout.LayoutParams(dp(128), dp(72)));

        LinearLayout textCol = new LinearLayout(getContext());
        textCol.setOrientation(LinearLayout.VERTICAL);
        TextView title = makeText(12.5f, YT_TEXT, true);
        title.setText(item.title);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        textCol.addView(title);

        if (!item.subtitle.isEmpty()) {
            TextView sub = makeText(11f, YT_TEXT_SEC, false);
            sub.setText(item.subtitle);
            sub.setMaxLines(2);
            sub.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
            sLp.topMargin = dp(2);
            textCol.addView(sub, sLp);
        }

        LinearLayout.LayoutParams tcLp = new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        tcLp.setMarginStart(dp(8));
        row.addView(textCol, tcLp);
        return row;
    }

    private void renderRecentSearches() {
        recentSearchesContainer.removeAllViews();
        List<String> recents = loadRecentSearches();
        if (recents.isEmpty()) {
            TextView empty = makeText(13.5f, YT_TEXT_SEC, false);
            empty.setText(R.string.bridge_yt_no_recent_searches);
            empty.setPadding(dp(18), dp(24), dp(18), dp(24));
            recentSearchesContainer.addView(empty);
            return;
        }
        for (final String q : recents) {
            LinearLayout row = new LinearLayout(getContext());
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(dp(48));
            row.setPadding(dp(14), dp(6), dp(6), dp(6));
            row.setBackground(new RippleDrawable(ColorStateList.valueOf(YT_RIPPLE), null, null));
            row.setOnClickListener(v -> {
                saveRecentSearch(q);
                activeSearchFilterIdx = 0;
                updateSearchFilterChipStyles();
                runSearch(q);
            });

            ImageView clock = new ImageView(getContext());
            clock.setImageResource(R.drawable.ic_velvet_history);
            clock.setColorFilter(YT_TEXT);
            row.addView(clock, new LinearLayout.LayoutParams(dp(22), dp(22)));

            TextView label = makeText(15f, YT_TEXT, false);
            label.setText(q);
            label.setMaxLines(1);
            label.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams lLp = new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
            lLp.setMarginStart(dp(16));
            row.addView(label, lLp);

            ImageButton fillBtn = makeIconButton(R.drawable.ic_velvet_north_west, R.string.bridge_yt_cd_fill_search, YT_TEXT);
            fillBtn.setOnClickListener(v -> {
                searchEditText.setText(q);
                searchEditText.setSelection(q.length());
            });
            row.addView(fillBtn, new LinearLayout.LayoutParams(dp(40), dp(40)));

            recentSearchesContainer.addView(row, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        }
    }

    private List<String> loadRecentSearches() {
        List<String> list = new ArrayList<>();
        String raw = prefs.getString(KEY_RECENT_SEARCHES, "[]");
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                String s = arr.optString(i, "").trim();
                if (!s.isEmpty()) list.add(s);
            }
        } catch (Exception ignored) { }
        return list;
    }

    private void saveRecentSearch(String query) {
        String clean = query.trim();
        if (clean.isEmpty()) return;
        List<String> list = loadRecentSearches();
        for (int i = list.size() - 1; i >= 0; i--) {
            if (list.get(i).equalsIgnoreCase(clean)) {
                list.remove(i);
            }
        }
        list.add(0, clean);
        while (list.size() > MAX_RECENT_SEARCHES) {
            list.remove(list.size() - 1);
        }
        JSONArray arr = new JSONArray();
        for (String s : list) arr.put(s);
        prefs.edit().putString(KEY_RECENT_SEARCHES, arr.toString()).apply();
    }

    private void updateHomeChipStyles() {
        for (int i = 0; i < homeChips.length; i++) {
            boolean selected = HOME_CHIP_SECTIONS[i].equals(activeHomeSection);
            homeChips[i].setTextColor(selected ? YT_BG : YT_TEXT);
            homeChips[i].setBackground(roundedShape(selected ? YT_TEXT : YT_PILL, Color.TRANSPARENT, 8));
        }
    }

    private void updateSearchFilterChipStyles() {
        for (int i = 0; i < searchFilterChips.length; i++) {
            boolean selected = i == activeSearchFilterIdx;
            searchFilterChips[i].setTextColor(selected ? YT_BG : YT_TEXT);
            searchFilterChips[i].setBackground(roundedShape(selected ? YT_TEXT : YT_PILL, Color.TRANSPARENT, 8));
        }
    }

    private void updateFooterStyles() {
        boolean onHome = currentScreen == Screen.HOME;
        boolean onHistory = currentScreen == Screen.HISTORY;
        footerHomeIcon.setColorFilter(onHome ? Color.WHITE : 0xFF888888);
        footerAvatarRing.setBackground(onHistory
                ? roundedShape(Color.TRANSPARENT, Color.WHITE, 999)
                : null);
    }

    private void updateProgressViews() {
        if (currentMedia == null || currentMedia.durationMs <= 0L) {
            if (!watchSeeking) {
                watchSeekBar.setProgress(0);
                watchTimeText.setText("0:00 / 0:00");
            }
            setBarFillWidth(watchThinProgressFill, watchThinProgressContainer.getWidth(), 0.0);
            setBarFillWidth(miniProgressFill, miniPlayerCard.getWidth(), 0.0);
            return;
        }
        long est = currentMedia.estimatePositionMs(System.currentTimeMillis());
        double ratio = Math.max(0.0, Math.min(1.0, (double) est / (double) currentMedia.durationMs));
        if (!watchSeeking) {
            watchTimeText.setText(formatTime(est) + " / " + formatTime(currentMedia.durationMs));
            watchSeekBar.setProgress((int) Math.round(ratio * 1000.0));
        }
        setBarFillWidth(watchThinProgressFill, watchThinProgressContainer.getWidth(), ratio);
        setBarFillWidth(miniProgressFill, miniPlayerCard.getWidth(), ratio);
    }

    private static void setBarFillWidth(View fill, int trackWidth, double ratio) {
        if (trackWidth <= 0) return;
        int target = (int) Math.round(trackWidth * ratio);
        ViewGroup.LayoutParams lp = fill.getLayoutParams();
        if (lp != null && lp.width != target) {
            lp.width = target;
            fill.setLayoutParams(lp);
        }
    }

    private void startTickingIfNeeded() {
        handler.removeCallbacks(tickRunnable);
        if (getVisibility() == VISIBLE && currentMedia != null && currentMedia.isPlaying()) {
            handler.postDelayed(tickRunnable, 500L);
        }
    }

    private void hideKeyboard() {
        if (searchEditText.hasFocus()) {
            searchEditText.clearFocus();
        }
        InputMethodManager imm = (InputMethodManager) getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.hideSoftInputFromWindow(searchEditText.getWindowToken(), 0);
        }
    }

    private void loadImageInto(final ImageView view, final String url, int fallbackRes, int fallbackPadDp, final boolean clearTintOnLoad) {
        if (url == null || url.isEmpty() || !url.startsWith("http")) {
            view.setTag(null);
            view.setImageResource(fallbackRes);
            int pad = dp(fallbackPadDp);
            view.setPadding(pad, pad, pad, pad);
            if (clearTintOnLoad) view.setColorFilter(YT_TEXT_SEC);
            return;
        }
        Bitmap cached = imageCache.get(url);
        if (cached != null) {
            view.setTag(url);
            view.setImageBitmap(cached);
            view.setPadding(0, 0, 0, 0);
            if (clearTintOnLoad) view.clearColorFilter();
            return;
        }
        view.setTag(url);
        view.setImageResource(fallbackRes);
        int pad = dp(fallbackPadDp);
        view.setPadding(pad, pad, pad, pad);
        if (clearTintOnLoad) view.setColorFilter(YT_TEXT_SEC);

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
                        imageCache.put(url, bmp);
                        handler.post(() -> {
                            if (url.equals(view.getTag())) {
                                view.setImageBitmap(bmp);
                                view.setPadding(0, 0, 0, 0);
                                if (clearTintOnLoad) view.clearColorFilter();
                            }
                        });
                    }
                }
            }
        });
    }

    private TextView makeChip(String text) {
        TextView tv = makeText(13f, YT_TEXT, true);
        tv.setText(text);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(14), dp(0), dp(14), dp(0));
        return tv;
    }

    private TextView makeDurationBadge(String text) {
        TextView tv = makeText(11f, Color.WHITE, true);
        tv.setText(text);
        tv.setTypeface(monoTypeface);
        tv.setBackground(roundedShape(0xCC000000, Color.TRANSPARENT, 6));
        tv.setPadding(dp(6), dp(2), dp(6), dp(2));
        return tv;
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
                ColorStateList.valueOf(YT_RIPPLE),
                null,
                roundedShape(Color.WHITE, Color.TRANSPARENT, 999)));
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

    private static void detachFromParent(View v) {
        if (v.getParent() instanceof ViewGroup) {
            ((ViewGroup) v.getParent()).removeView(v);
        }
    }

    private static String extractChannelFromSubtitle(String subtitle) {
        if (subtitle == null || subtitle.isEmpty()) return "";
        int dot = subtitle.indexOf("·");
        return dot > 0 ? subtitle.substring(0, dot).trim() : subtitle.trim();
    }

    private float density() {
        return getResources().getDisplayMetrics().density;
    }

    private int dp(int value) {
        return Math.round(value * density());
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

    private final class DraggableMiniPlayer extends FrameLayout {
        private float downRawX;
        private float downRawY;
        private float startTransX;
        private float startTransY;
        private boolean dragging;

        DraggableMiniPlayer(Context context) {
            super(context);
        }

        @Override
        public boolean onInterceptTouchEvent(MotionEvent ev) {
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downRawX = ev.getRawX();
                    downRawY = ev.getRawY();
                    startTransX = getTranslationX();
                    startTransY = getTranslationY();
                    dragging = false;
                    return false;
                case MotionEvent.ACTION_MOVE:
                    if (Math.hypot(ev.getRawX() - downRawX, ev.getRawY() - downRawY) > touchSlop) {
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
                        hasMiniPlayerPositioned = true;
                        setTranslationX(startTransX + dx);
                        setTranslationY(startTransY + dy);
                        clampOrPlaceMiniPlayer(VelvetYouTubeView.this.getWidth(), VelvetYouTubeView.this.getHeight());
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                    if (!dragging) {
                        openWatchScreen(false);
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
    }

    private static final class AspectFrameLayout extends FrameLayout {
        private final float ratio;

        AspectFrameLayout(Context context, float ratio) {
            super(context);
            this.ratio = ratio;
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            int w = MeasureSpec.getSize(widthMeasureSpec);
            int h = Math.round(w / ratio);
            super.onMeasure(
                    MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY));
        }
    }
}
