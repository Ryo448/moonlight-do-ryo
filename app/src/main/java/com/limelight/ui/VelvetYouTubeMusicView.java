package com.limelight.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.LruCache;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import com.limelight.R;
import com.limelight.bridge.VelvetBridgeModels;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/**
 * Authentic YouTube Music Dark UI overlay matching mobile & desktop layouts:
 * - Home (3-section feed: Initial Grid, Quick Picks horizontal 4-row pages, Mixtapes shelf)
 * - Search (no mic) with filter chips (All, Songs, Albums, Artists, Playlists)
 * - Library (no search icon, no downloads) with History button + filter chips
 * - History grouped by date
 * - Container Detail (Mixtape/Playlist & Album) with sticky AppBar (Back + Title only)
 *   and strictly 2 hero actions (Save + Play)
 * - Artist Detail with sticky AppBar, strictly 2 hero actions (Subscribe + Play),
 *   Top Songs & Albums sections leading to full Top Songs / Albums+Singles screens
 * - Full Now Playing Player (Portrait: stacked with queue below; Landscape: PC 2-column split)
 *   with Like/Dislike above Seekbar, Shuffle/Prev/Play/Next/Repeat-One, drag-to-reorder queue
 *   via '=' handle, active track equalizer indicator, end-of-queue Autoplay recommendations,
 *   and swipe-down gesture to return
 * - Persistent Mini-Player (Previous + Play/Pause + Next) above 3-button Footer (Home, Search, Library)
 * - Song Context Menu bottom sheet (Play next, Add to queue, Start radio / Criar Mix)
 */
public final class VelvetYouTubeMusicView extends FrameLayout {

    public interface Host {
        void onCommand(String command);
        void onCommand(String command, long value);
        void onCommand(String command, String value);
        void onCommand(String command, boolean value);
        void onWindowToggle();
        void onExpandToggle();
        void onClose();
        void onBrowse(String section);
        void onSearch(String query);
        void onOpenContainer(VelvetBridgeModels.MediaItem item);
        void onOpenContainerById(String browseId, String kind, String title);
        void onPlayItem(VelvetBridgeModels.MediaItem item);
        void onSearchFocusChanged(boolean focused);
        void onVideoSubscriptionNeeded(boolean needed, int maxWidth, int fps);
    }

    private enum Screen {
        HOME,
        SEARCH,
        LIBRARY,
        HISTORY,
        CONTAINER_DETAIL,
        ARTIST_DETAIL,
        ARTIST_TOP_SONGS,
        ARTIST_ALBUMS,
        PLAYER
    }

    private static final class ScreenEntry {
        final Screen screen;
        final VelvetBridgeModels.ContainerHeader container;
        final List<VelvetBridgeModels.MediaItem> items;
        final String artistName;
        final String albumsBrowseId;
        final String singlesBrowseId;
        final String topSongsBrowseId;

        ScreenEntry(Screen screen, VelvetBridgeModels.ContainerHeader container,
                    List<VelvetBridgeModels.MediaItem> items, String artistName,
                    String albumsBrowseId, String singlesBrowseId, String topSongsBrowseId) {
            this.screen = screen;
            this.container = container;
            this.items = items != null ? new ArrayList<>(items) : new ArrayList<>();
            this.artistName = artistName;
            this.albumsBrowseId = albumsBrowseId;
            this.singlesBrowseId = singlesBrowseId;
            this.topSongsBrowseId = topSongsBrowseId;
        }
    }

    // Authentic YouTube Music Dark palette
    private static final int YTM_BG = 0xFF030303;
    private static final int YTM_ELEVATED = 0xFF0F0F0F;
    private static final int YTM_SURFACE = 0xFF1D1D1D;
    private static final int YTM_SURFACE_HIGH = 0xFF282828;
    private static final int YTM_ACTIVE_ROW = 0xFF242424;
    private static final int YTM_TEXT = 0xFFFFFFFF;
    private static final int YTM_TEXT_SEC = 0xFFAAAAAA;
    private static final int YTM_BORDER = 0x26FFFFFF;
    private static final int YTM_RIPPLE = 0x33FFFFFF;
    private static final int YTM_RED = 0xFFFF0000;

    private static final String[] LIBRARY_FILTERS = {"all", "playlist", "album", "artist"};
    private static final int[] LIBRARY_FILTER_LABELS = {
            R.string.bridge_ytm_filter_all,
            R.string.bridge_ytm_filter_playlists,
            R.string.bridge_ytm_filter_albums,
            R.string.bridge_ytm_filter_artists
    };

    private static final String[] SEARCH_FILTER_PREFIXES = {
            "",
            "filter:songs|",
            "filter:albums|",
            "filter:artists|",
            "filter:playlists|"
    };
    private static final int[] SEARCH_FILTER_LABELS = {
            R.string.bridge_ytm_filter_all,
            R.string.bridge_ytm_filter_songs,
            R.string.bridge_ytm_filter_albums,
            R.string.bridge_ytm_filter_artists,
            R.string.bridge_ytm_filter_playlists
    };

    private final Host host;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final OkHttpClient imageClient;
    private final LruCache<String, Bitmap> imageCache;
    private final Typeface mediumTypeface = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    private final Typeface monoTypeface = Typeface.create("monospace", Typeface.NORMAL);

    // State
    private Screen currentScreen = Screen.HOME;
    private final Deque<ScreenEntry> backStack = new ArrayDeque<>();
    private VelvetBridgeModels.RemoteAppInfo currentAppInfo;
    private VelvetBridgeModels.MediaPlaybackState currentMedia;
    private Bitmap lastArtworkBitmap;
    private Bitmap lastVideoBitmap;
    private String activeVideoMode = "music";
    private boolean expanded;
    private boolean videoSubscribed;
    private boolean seeking;
    private int lastViewportW;
    private int lastViewportH;

    // Cached datasets
    private List<VelvetBridgeModels.MediaItem> homeItems = new ArrayList<>();
    private String homePlayAllUri;
    private String activeHomeChipId = "";
    private final Random random = new Random();
    private List<VelvetBridgeModels.MediaItem> libraryItems = new ArrayList<>();
    private List<VelvetBridgeModels.MediaItem> historyItems = new ArrayList<>();
    private List<VelvetBridgeModels.MediaItem> searchItems = new ArrayList<>();
    private String activeLibraryFilter = "all";
    private int activeSearchFilterIdx = 0;
    private String lastSearchQuery = "";

    private VelvetBridgeModels.ContainerHeader currentContainer;
    private List<VelvetBridgeModels.MediaItem> currentContainerItems = new ArrayList<>();
    private VelvetBridgeModels.ContainerHeader currentArtistHeader;
    private List<VelvetBridgeModels.MediaItem> currentArtistItems = new ArrayList<>();
    private boolean artistAlbumsShowingSingles;
    private String artistAlbumsArtistName = "";
    private String artistAlbumsBrowseId;
    private String artistSinglesBrowseId;
    private String pendingContainerTarget = "";

    // Queue state
    private final List<VelvetBridgeModels.MediaItem> queueItems = new ArrayList<>();
    private final List<VelvetBridgeModels.MediaItem> autoplayItems = new ArrayList<>();
    private String queueTitle = "";
    private boolean hasMoreQueue;
    private boolean queueExhausted;
    private int prevQueueCountBeforeLoadMore;
    private boolean loadingMoreQueue;
    private long lastQueueLoadMoreMs;
    private int pendingQueueScrollY = -1;
    private int queueShortRetryCount;
    private final List<View> queueRowViews = new ArrayList<>();
    private final Runnable delayedQueueRefreshRunnable = new Runnable() {
        @Override
        public void run() {
            if (currentScreen == Screen.PLAYER) {
                VelvetYouTubeMusicView.this.host.onBrowse("queue");
            }
        }
    };
    private final Runnable queueLoadMoreTimeoutRunnable = new Runnable() {
        @Override
        public void run() {
            if (loadingMoreQueue) {
                loadingMoreQueue = false;
                removeQueueLoadingFooter();
            }
        }
    };

    // Top-level chrome
    private final FrameLayout contentHost;
    private final LinearLayout browseChromeRoot;
    private final FrameLayout screenContainer;

    // Home screen
    private final LinearLayout homeRoot;
    private final ImageButton homeWindowBtn;
    private final ImageButton homeExpandBtn;
    private final ScrollView homeScroll;
    private final LinearLayout homeBody;

    // Search screen
    private final LinearLayout searchRoot;
    private final EditText searchEditText;
    private final ImageButton searchClearBtn;
    private final TextView[] searchFilterChips = new TextView[SEARCH_FILTER_PREFIXES.length];
    private final LinearLayout searchList;

    // Library screen
    private final LinearLayout libraryRoot;
    private final ImageButton libraryWindowBtn;
    private final ImageButton libraryExpandBtn;
    private final TextView[] libraryFilterChips = new TextView[LIBRARY_FILTERS.length];
    private final LinearLayout libraryList;

    // History screen
    private final LinearLayout historyRoot;
    private final LinearLayout historyList;

    // Container Detail screen (Mixtape/Playlist & Album)
    private final FrameLayout containerRoot;
    private final ScrollView containerScroll;
    private final LinearLayout containerBody;
    private final LinearLayout containerStickyBar;
    private final TextView containerStickyTitle;

    // Artist Detail screen
    private final FrameLayout artistRoot;
    private final ScrollView artistScroll;
    private final LinearLayout artistBody;
    private final LinearLayout artistStickyBar;
    private final TextView artistStickyTitle;

    // Artist Top Songs screen
    private final LinearLayout artistTopRoot;
    private final LinearLayout artistTopList;

    // Artist Albums / Singles screen
    private final LinearLayout artistAlbumsRoot;
    private final TextView artistAlbumsHeaderTitle;
    private final TextView artistAlbumsTabBtn;
    private final TextView artistSinglesTabBtn;
    private final LinearLayout artistAlbumsGridContainer;

    // Mini-Player Bar + Footer Navbar
    private final LinearLayout miniPlayerBar;
    private final View miniProgressFill;
    private final ImageView miniThumb;
    private final TextView miniTitle;
    private final TextView miniArtist;
    private final ImageButton miniPlayPauseBtn;

    private final LinearLayout footerBar;
    private final ImageView footerHomeIcon;
    private final TextView footerHomeLabel;
    private final ImageView footerSearchIcon;
    private final TextView footerSearchLabel;
    private final ImageView footerLibraryIcon;
    private final TextView footerLibraryLabel;

    // Full Now Playing Player (shared widgets reparented Portrait vs Landscape)
    private final FrameLayout playerRoot;
    private final LinearLayout playerPortraitRoot;
    private final LinearLayout playerPortraitTop;
    private final ScrollView playerPortraitQueueScroll;
    private final LinearLayout playerLandscapeRoot;
    private final LinearLayout playerLandscapeLeft;
    private final FrameLayout playerLandscapeMediaSlot;
    private final LinearLayout playerLandscapeRight;

    private final LinearLayout playerTopBar;
    private final TextView modeMusicBtn;
    private final TextView modeVideoBtn;
    private final ImageButton playerWindowBtn;
    private final ImageButton playerExpandBtn;
    private final FrameLayout playerMediaBox;
    private final ImageView playerArtworkView;
    private final ImageView playerVideoView;
    private final LinearLayout playerMetaBlock;
    private final TextView playerTitle;
    private final TextView playerArtist;
    private final LinearLayout playerRatingRow;
    private final ImageButton playerLikeBtn;
    private final ImageButton playerDislikeBtn;
    private final LinearLayout playerSeekBlock;
    private final SeekBar playerSeekBar;
    private final TextView playerElapsedText;
    private final TextView playerDurationText;
    private final LinearLayout playerTransportRow;
    private final ImageButton playerShuffleBtn;
    private final ImageButton playerPlayPauseBtn;
    private final ImageButton playerRepeatBtn;
    private final LinearLayout playerQueueHeaderBlock;
    private final TextView playerQueueSubtitle;
    private final LinearLayout playerQueueContainer;
    private final ScrollView playerLandscapeQueueScroll;
    private Boolean lastPlayerLandscape;

    // Song Context Menu Bottom Sheet
    private final FrameLayout contextSheetScrim;
    private final LinearLayout contextSheetCard;
    private final ImageView ctxThumb;
    private final TextView ctxTitle;
    private final TextView ctxSubtitle;
    private VelvetBridgeModels.MediaItem ctxTargetItem;

    // Drag-to-reorder state
    private int dragFromIdx = -1;
    private int dragCurrentIdx = -1;
    private float dragStartRawY;
    private int dragRowHeightPx = 1;

    // Swipe-down minimize state
    private float swipeDownStartY;
    private float swipeDownStartX;
    private boolean swipingDown;

    private final Runnable tickRunnable = new Runnable() {
        @Override
        public void run() {
            if (getVisibility() == VISIBLE && currentMedia != null && currentMedia.isPlaying() && !seeking) {
                updateProgressUi();
                handler.postDelayed(this, 500L);
            }
        }
    };

    public VelvetYouTubeMusicView(Context context, Host host, OkHttpClient imageClient, LruCache<String, Bitmap> imageCache) {
        super(context);
        this.host = host;
        this.imageClient = imageClient;
        this.imageCache = imageCache;
        setBackgroundColor(YTM_BG);

        browseChromeRoot = new LinearLayout(context);
        browseChromeRoot.setOrientation(LinearLayout.VERTICAL);
        addView(browseChromeRoot, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        screenContainer = new FrameLayout(context);
        browseChromeRoot.addView(screenContainer, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f));
        contentHost = screenContainer;

        // ===== Build HOME =====
        homeRoot = new LinearLayout(context);
        homeRoot.setOrientation(LinearLayout.VERTICAL);
        homeRoot.setBackgroundColor(YTM_BG);
        LinearLayout homeTop = new LinearLayout(context);
        homeTop.setOrientation(LinearLayout.HORIZONTAL);
        homeTop.setGravity(Gravity.CENTER_VERTICAL);
        homeTop.setPadding(dp(14), dp(8), dp(6), dp(6));
        ImageView homeLogo = new ImageView(context);
        homeLogo.setImageResource(R.drawable.ic_velvet_app_ytmusic);
        homeTop.addView(homeLogo, new LinearLayout.LayoutParams(dp(26), dp(26)));
        TextView homeBrand = makeText(19f, YTM_TEXT, true);
        homeBrand.setText(R.string.bridge_ytm_brand);
        LinearLayout.LayoutParams brandLp = new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        brandLp.setMarginStart(dp(8));
        homeTop.addView(homeBrand, brandLp);
        homeWindowBtn = makeIconButton(R.drawable.ic_velvet_window, R.string.bridge_cd_window_show, YTM_TEXT);
        homeWindowBtn.setOnClickListener(v -> VelvetYouTubeMusicView.this.host.onWindowToggle());
        homeExpandBtn = makeIconButton(R.drawable.ic_velvet_expand, R.string.bridge_cd_expand, YTM_TEXT);
        homeExpandBtn.setOnClickListener(v -> VelvetYouTubeMusicView.this.host.onExpandToggle());
        ImageButton homeCloseBtn = makeIconButton(R.drawable.ic_velvet_close, R.string.bridge_cd_close, YTM_TEXT);
        homeCloseBtn.setOnClickListener(v -> VelvetYouTubeMusicView.this.host.onClose());
        homeTop.addView(homeWindowBtn, new LinearLayout.LayoutParams(dp(38), dp(38)));
        homeTop.addView(homeExpandBtn, new LinearLayout.LayoutParams(dp(38), dp(38)));
        homeTop.addView(homeCloseBtn, new LinearLayout.LayoutParams(dp(38), dp(38)));
        homeRoot.addView(homeTop, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(50)));

        homeScroll = new ScrollView(context);
        homeBody = new LinearLayout(context);
        homeBody.setOrientation(LinearLayout.VERTICAL);
        homeBody.setPadding(0, dp(4), 0, dp(16));
        homeScroll.addView(homeBody, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        homeRoot.addView(homeScroll, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f));
        screenContainer.addView(homeRoot, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        // ===== Build SEARCH (no mic) =====
        searchRoot = new LinearLayout(context);
        searchRoot.setOrientation(LinearLayout.VERTICAL);
        searchRoot.setBackgroundColor(YTM_BG);
        searchRoot.setVisibility(GONE);

        LinearLayout searchBarRow = new LinearLayout(context);
        searchBarRow.setOrientation(LinearLayout.HORIZONTAL);
        searchBarRow.setGravity(Gravity.CENTER_VERTICAL);
        searchBarRow.setPadding(dp(12), dp(8), dp(12), dp(8));

        FrameLayout searchPill = new FrameLayout(context);
        searchPill.setBackground(roundedShape(YTM_SURFACE, Color.TRANSPARENT, 999));
        searchEditText = new EditText(context);
        searchEditText.setSingleLine(true);
        searchEditText.setHint(R.string.bridge_ytm_search_hint);
        searchEditText.setHintTextColor(YTM_TEXT_SEC);
        searchEditText.setTextColor(YTM_TEXT);
        searchEditText.setTextSize(14.5f);
        searchEditText.setBackground(null);
        searchEditText.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        searchEditText.setPadding(dp(16), 0, dp(42), 0);
        searchEditText.setOnFocusChangeListener((v, hasFocus) -> VelvetYouTubeMusicView.this.host.onSearchFocusChanged(hasFocus));
        searchEditText.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH
                    || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER)) {
                submitSearch();
                return true;
            }
            return false;
        });
        searchPill.addView(searchEditText, new LayoutParams(LayoutParams.MATCH_PARENT, dp(42)));

        searchClearBtn = makeIconButton(R.drawable.ic_velvet_close, R.string.bridge_clear_search, YTM_TEXT_SEC);
        searchClearBtn.setPadding(dp(10), dp(10), dp(10), dp(10));
        searchClearBtn.setOnClickListener(v -> {
            searchEditText.setText("");
            searchItems.clear();
            renderSearchResults();
        });
        searchPill.addView(searchClearBtn, new LayoutParams(dp(40), dp(40), Gravity.END | Gravity.CENTER_VERTICAL));
        searchBarRow.addView(searchPill, new LinearLayout.LayoutParams(0, dp(42), 1f));
        searchRoot.addView(searchBarRow, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        HorizontalScrollView searchChipsScroll = new HorizontalScrollView(context);
        searchChipsScroll.setHorizontalScrollBarEnabled(false);
        searchChipsScroll.setPadding(dp(12), dp(0), dp(12), dp(8));
        searchChipsScroll.setClipToPadding(false);
        LinearLayout searchChipsRow = new LinearLayout(context);
        searchChipsRow.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < SEARCH_FILTER_PREFIXES.length; i++) {
            final int idx = i;
            TextView chip = makeChip(context.getString(SEARCH_FILTER_LABELS[i]));
            chip.setOnClickListener(v -> {
                activeSearchFilterIdx = idx;
                updateSearchChipStyles();
                if (!lastSearchQuery.isEmpty() || !getSearchInputText().isEmpty()) {
                    submitSearch();
                }
            });
            searchFilterChips[i] = chip;
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, dp(32));
            if (i < SEARCH_FILTER_PREFIXES.length - 1) clp.setMarginEnd(dp(8));
            searchChipsRow.addView(chip, clp);
        }
        searchChipsScroll.addView(searchChipsRow);
        searchRoot.addView(searchChipsScroll, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        ScrollView searchScroll = new ScrollView(context);
        searchList = new LinearLayout(context);
        searchList.setOrientation(LinearLayout.VERTICAL);
        searchList.setPadding(dp(12), dp(4), dp(12), dp(16));
        searchScroll.addView(searchList, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        searchRoot.addView(searchScroll, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f));
        screenContainer.addView(searchRoot, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        // ===== Build LIBRARY (NO search icon, NO downloads) =====
        libraryRoot = new LinearLayout(context);
        libraryRoot.setOrientation(LinearLayout.VERTICAL);
        libraryRoot.setBackgroundColor(YTM_BG);
        libraryRoot.setVisibility(GONE);

        LinearLayout libTop = new LinearLayout(context);
        libTop.setOrientation(LinearLayout.HORIZONTAL);
        libTop.setGravity(Gravity.CENTER_VERTICAL);
        libTop.setPadding(dp(14), dp(8), dp(6), dp(6));
        TextView libTitle = makeText(21f, YTM_TEXT, true);
        libTitle.setText(R.string.bridge_ytm_nav_library);
        libTop.addView(libTitle, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        ImageButton libHistoryBtn = makeIconButton(R.drawable.ic_velvet_history, R.string.bridge_ytm_cd_history, YTM_TEXT);
        libHistoryBtn.setOnClickListener(v -> openHistory());
        libraryWindowBtn = makeIconButton(R.drawable.ic_velvet_window, R.string.bridge_cd_window_show, YTM_TEXT);
        libraryWindowBtn.setOnClickListener(v -> VelvetYouTubeMusicView.this.host.onWindowToggle());
        libraryExpandBtn = makeIconButton(R.drawable.ic_velvet_expand, R.string.bridge_cd_expand, YTM_TEXT);
        libraryExpandBtn.setOnClickListener(v -> VelvetYouTubeMusicView.this.host.onExpandToggle());
        ImageButton libCloseBtn = makeIconButton(R.drawable.ic_velvet_close, R.string.bridge_cd_close, YTM_TEXT);
        libCloseBtn.setOnClickListener(v -> VelvetYouTubeMusicView.this.host.onClose());
        libTop.addView(libHistoryBtn, new LinearLayout.LayoutParams(dp(40), dp(40)));
        libTop.addView(libraryWindowBtn, new LinearLayout.LayoutParams(dp(38), dp(38)));
        libTop.addView(libraryExpandBtn, new LinearLayout.LayoutParams(dp(38), dp(38)));
        libTop.addView(libCloseBtn, new LinearLayout.LayoutParams(dp(38), dp(38)));
        libraryRoot.addView(libTop, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(52)));

        HorizontalScrollView libChipsScroll = new HorizontalScrollView(context);
        libChipsScroll.setHorizontalScrollBarEnabled(false);
        libChipsScroll.setPadding(dp(14), dp(2), dp(14), dp(10));
        libChipsScroll.setClipToPadding(false);
        LinearLayout libChipsRow = new LinearLayout(context);
        libChipsRow.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < LIBRARY_FILTERS.length; i++) {
            final String filter = LIBRARY_FILTERS[i];
            TextView chip = makeChip(context.getString(LIBRARY_FILTER_LABELS[i]));
            chip.setOnClickListener(v -> {
                activeLibraryFilter = filter;
                updateLibraryChipStyles();
                renderLibraryList();
            });
            libraryFilterChips[i] = chip;
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, dp(32));
            if (i < LIBRARY_FILTERS.length - 1) clp.setMarginEnd(dp(8));
            libChipsRow.addView(chip, clp);
        }
        libChipsScroll.addView(libChipsRow);
        libraryRoot.addView(libChipsScroll, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        ScrollView libScroll = new ScrollView(context);
        libraryList = new LinearLayout(context);
        libraryList.setOrientation(LinearLayout.VERTICAL);
        libraryList.setPadding(dp(14), dp(2), dp(14), dp(16));
        libScroll.addView(libraryList, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        libraryRoot.addView(libScroll, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f));
        screenContainer.addView(libraryRoot, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        // ===== Build HISTORY =====
        historyRoot = new LinearLayout(context);
        historyRoot.setOrientation(LinearLayout.VERTICAL);
        historyRoot.setBackgroundColor(YTM_BG);
        historyRoot.setVisibility(GONE);
        historyRoot.addView(makeSimpleBackBar(context.getString(R.string.bridge_ytm_history_title), this::navigateBack));
        ScrollView histScroll = new ScrollView(context);
        historyList = new LinearLayout(context);
        historyList.setOrientation(LinearLayout.VERTICAL);
        historyList.setPadding(dp(14), dp(4), dp(14), dp(16));
        histScroll.addView(historyList, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        historyRoot.addView(histScroll, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f));
        screenContainer.addView(historyRoot, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        // ===== Build CONTAINER DETAIL (Mixtape/Playlist & Album) =====
        containerRoot = new FrameLayout(context);
        containerRoot.setBackgroundColor(YTM_BG);
        containerRoot.setVisibility(GONE);
        containerScroll = new ScrollView(context);
        containerBody = new LinearLayout(context);
        containerBody.setOrientation(LinearLayout.VERTICAL);
        containerBody.setPadding(0, 0, 0, dp(18));
        containerScroll.addView(containerBody, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        containerRoot.addView(containerScroll, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        // Sticky AppBar with ONLY Back + Title (fades in on scroll)
        containerStickyBar = new LinearLayout(context);
        containerStickyBar.setOrientation(LinearLayout.HORIZONTAL);
        containerStickyBar.setGravity(Gravity.CENTER_VERTICAL);
        containerStickyBar.setPadding(dp(6), dp(6), dp(14), dp(6));
        containerStickyBar.setBackgroundColor(0x00030303);
        ImageButton cBack = makeIconButton(R.drawable.ic_velvet_back, R.string.bridge_back, YTM_TEXT);
        cBack.setOnClickListener(v -> navigateBack());
        containerStickyBar.addView(cBack, new LinearLayout.LayoutParams(dp(42), dp(42)));
        containerStickyTitle = makeText(17f, YTM_TEXT, true);
        containerStickyTitle.setMaxLines(1);
        containerStickyTitle.setEllipsize(TextUtils.TruncateAt.END);
        containerStickyTitle.setAlpha(0f);
        LinearLayout.LayoutParams cstLp = new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        cstLp.setMarginStart(dp(6));
        containerStickyBar.addView(containerStickyTitle, cstLp);
        containerRoot.addView(containerStickyBar, new LayoutParams(LayoutParams.MATCH_PARENT, dp(52), Gravity.TOP));

        containerScroll.getViewTreeObserver().addOnScrollChangedListener(() -> {
            int sy = containerScroll.getScrollY();
            float t = Math.max(0f, Math.min(1f, (sy - dp(120)) / (float) dp(90)));
            int alpha = Math.round(t * 245);
            containerStickyBar.setBackgroundColor(Color.argb(alpha, 3, 3, 3));
            containerStickyTitle.setAlpha(t);
        });
        screenContainer.addView(containerRoot, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        // ===== Build ARTIST DETAIL =====
        artistRoot = new FrameLayout(context);
        artistRoot.setBackgroundColor(YTM_BG);
        artistRoot.setVisibility(GONE);
        artistScroll = new ScrollView(context);
        artistBody = new LinearLayout(context);
        artistBody.setOrientation(LinearLayout.VERTICAL);
        artistBody.setPadding(0, 0, 0, dp(20));
        artistScroll.addView(artistBody, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        artistRoot.addView(artistScroll, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        artistStickyBar = new LinearLayout(context);
        artistStickyBar.setOrientation(LinearLayout.HORIZONTAL);
        artistStickyBar.setGravity(Gravity.CENTER_VERTICAL);
        artistStickyBar.setPadding(dp(6), dp(6), dp(14), dp(6));
        artistStickyBar.setBackgroundColor(0x00030303);
        ImageButton aBack = makeIconButton(R.drawable.ic_velvet_back, R.string.bridge_back, YTM_TEXT);
        aBack.setOnClickListener(v -> navigateBack());
        artistStickyBar.addView(aBack, new LinearLayout.LayoutParams(dp(42), dp(42)));
        artistStickyTitle = makeText(17f, YTM_TEXT, true);
        artistStickyTitle.setMaxLines(1);
        artistStickyTitle.setEllipsize(TextUtils.TruncateAt.END);
        artistStickyTitle.setAlpha(0f);
        LinearLayout.LayoutParams astLp = new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        astLp.setMarginStart(dp(6));
        artistStickyBar.addView(artistStickyTitle, astLp);
        artistRoot.addView(artistStickyBar, new LayoutParams(LayoutParams.MATCH_PARENT, dp(52), Gravity.TOP));

        artistScroll.getViewTreeObserver().addOnScrollChangedListener(() -> {
            int sy = artistScroll.getScrollY();
            float t = Math.max(0f, Math.min(1f, (sy - dp(120)) / (float) dp(90)));
            artistStickyBar.setBackgroundColor(Color.argb(Math.round(t * 245), 3, 3, 3));
            artistStickyTitle.setAlpha(t);
        });
        screenContainer.addView(artistRoot, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        // ===== Build ARTIST TOP SONGS =====
        artistTopRoot = new LinearLayout(context);
        artistTopRoot.setOrientation(LinearLayout.VERTICAL);
        artistTopRoot.setBackgroundColor(YTM_BG);
        artistTopRoot.setVisibility(GONE);
        artistTopRoot.addView(makeSimpleBackBar(context.getString(R.string.bridge_ytm_trending_songs), this::navigateBack));
        ScrollView topScroll = new ScrollView(context);
        artistTopList = new LinearLayout(context);
        artistTopList.setOrientation(LinearLayout.VERTICAL);
        artistTopList.setPadding(dp(14), dp(6), dp(14), dp(16));
        topScroll.addView(artistTopList, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        artistTopRoot.addView(topScroll, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f));
        screenContainer.addView(artistTopRoot, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        // ===== Build ARTIST ALBUMS / SINGLES =====
        artistAlbumsRoot = new LinearLayout(context);
        artistAlbumsRoot.setOrientation(LinearLayout.VERTICAL);
        artistAlbumsRoot.setBackgroundColor(YTM_BG);
        artistAlbumsRoot.setVisibility(GONE);
        LinearLayout aaBar = new LinearLayout(context);
        aaBar.setOrientation(LinearLayout.HORIZONTAL);
        aaBar.setGravity(Gravity.CENTER_VERTICAL);
        aaBar.setPadding(dp(6), dp(6), dp(14), dp(6));
        ImageButton aaBack = makeIconButton(R.drawable.ic_velvet_back, R.string.bridge_back, YTM_TEXT);
        aaBack.setOnClickListener(v -> navigateBack());
        aaBar.addView(aaBack, new LinearLayout.LayoutParams(dp(42), dp(42)));
        artistAlbumsHeaderTitle = makeText(18f, YTM_TEXT, true);
        artistAlbumsHeaderTitle.setMaxLines(1);
        artistAlbumsHeaderTitle.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams ahtLp = new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        ahtLp.setMarginStart(dp(6));
        aaBar.addView(artistAlbumsHeaderTitle, ahtLp);
        artistAlbumsRoot.addView(aaBar, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(52)));

        artistAlbumsGridContainer = new LinearLayout(context);
        artistAlbumsGridContainer.setOrientation(LinearLayout.VERTICAL);
        artistAlbumsGridContainer.setPadding(dp(14), dp(2), dp(14), dp(18));

        LinearLayout aaChips = new LinearLayout(context);
        aaChips.setOrientation(LinearLayout.HORIZONTAL);
        aaChips.setPadding(dp(14), dp(2), dp(14), dp(10));
        artistAlbumsTabBtn = makeChip(context.getString(R.string.bridge_ytm_albums));
        artistAlbumsTabBtn.setOnClickListener(v -> {
            artistAlbumsShowingSingles = false;
            updateArtistAlbumsTabStyles();
            if (artistAlbumsBrowseId != null && !artistAlbumsBrowseId.isEmpty()) {
                pendingContainerTarget = "artist_albums";
                showGridLoading(artistAlbumsGridContainer);
                VelvetYouTubeMusicView.this.host.onOpenContainerById(artistAlbumsBrowseId, "album", artistAlbumsArtistName);
            } else {
                renderArtistAlbumsGrid(filterItemsByGroup(currentArtistItems, "albums"));
            }
        });
        artistSinglesTabBtn = makeChip(context.getString(R.string.bridge_ytm_singles));
        artistSinglesTabBtn.setOnClickListener(v -> {
            artistAlbumsShowingSingles = true;
            updateArtistAlbumsTabStyles();
            if (artistSinglesBrowseId != null && !artistSinglesBrowseId.isEmpty()) {
                pendingContainerTarget = "artist_singles";
                showGridLoading(artistAlbumsGridContainer);
                VelvetYouTubeMusicView.this.host.onOpenContainerById(artistSinglesBrowseId, "album", artistAlbumsArtistName);
            } else {
                renderArtistAlbumsGrid(filterItemsByGroup(currentArtistItems, "singles"));
            }
        });
        aaChips.addView(artistAlbumsTabBtn, new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, dp(32)));
        LinearLayout.LayoutParams sgLp = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, dp(32));
        sgLp.setMarginStart(dp(8));
        aaChips.addView(artistSinglesTabBtn, sgLp);
        artistAlbumsRoot.addView(aaChips, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        ScrollView aaScroll = new ScrollView(context);
        aaScroll.addView(artistAlbumsGridContainer, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        artistAlbumsRoot.addView(aaScroll, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f));
        screenContainer.addView(artistAlbumsRoot, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        // ===== Build PERSISTENT MINI-PLAYER (Previous + Play/Pause + Next) =====
        miniPlayerBar = new LinearLayout(context);
        miniPlayerBar.setOrientation(LinearLayout.VERTICAL);
        miniPlayerBar.setBackgroundColor(YTM_SURFACE);
        miniPlayerBar.setVisibility(GONE);

        FrameLayout miniProgTrack = new FrameLayout(context);
        miniProgTrack.setBackgroundColor(0x33FFFFFF);
        miniProgressFill = new View(context);
        miniProgressFill.setBackgroundColor(YTM_TEXT);
        miniProgTrack.addView(miniProgressFill, new LayoutParams(0, LayoutParams.MATCH_PARENT, Gravity.START));
        miniPlayerBar.addView(miniProgTrack, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, Math.max(2, dp(2))));

        LinearLayout miniRow = new LinearLayout(context);
        miniRow.setOrientation(LinearLayout.HORIZONTAL);
        miniRow.setGravity(Gravity.CENTER_VERTICAL);
        miniRow.setPadding(dp(10), dp(7), dp(6), dp(7));
        miniRow.setOnClickListener(v -> openPlayer());

        miniThumb = new ImageView(context);
        miniThumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
        miniThumb.setBackground(roundedShape(YTM_SURFACE_HIGH, Color.TRANSPARENT, 6));
        miniThumb.setClipToOutline(true);
        miniRow.addView(miniThumb, new LinearLayout.LayoutParams(dp(42), dp(42)));

        LinearLayout miniTextCol = new LinearLayout(context);
        miniTextCol.setOrientation(LinearLayout.VERTICAL);
        miniTitle = makeText(13.5f, YTM_TEXT, true);
        miniTitle.setMaxLines(1);
        miniTitle.setEllipsize(TextUtils.TruncateAt.END);
        miniArtist = makeText(11.5f, YTM_TEXT_SEC, false);
        miniArtist.setMaxLines(1);
        miniArtist.setEllipsize(TextUtils.TruncateAt.END);
        miniTextCol.addView(miniTitle);
        miniTextCol.addView(miniArtist);
        LinearLayout.LayoutParams mtLp = new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        mtLp.setMarginStart(dp(10));
        mtLp.setMarginEnd(dp(4));
        miniRow.addView(miniTextCol, mtLp);

        ImageButton miniPrevBtn = makeIconButton(R.drawable.ic_velvet_skip_prev, R.string.bridge_cd_prev, YTM_TEXT);
        miniPrevBtn.setPadding(dp(7), dp(7), dp(7), dp(7));
        miniPrevBtn.setOnClickListener(v -> VelvetYouTubeMusicView.this.host.onCommand("previous"));
        miniPlayPauseBtn = makeIconButton(R.drawable.ic_velvet_play, R.string.bridge_cd_play, YTM_TEXT);
        miniPlayPauseBtn.setPadding(dp(7), dp(7), dp(7), dp(7));
        miniPlayPauseBtn.setOnClickListener(v -> VelvetYouTubeMusicView.this.host.onCommand("toggle"));
        ImageButton miniNextBtn = makeIconButton(R.drawable.ic_velvet_skip_next, R.string.bridge_cd_next, YTM_TEXT);
        miniNextBtn.setPadding(dp(7), dp(7), dp(7), dp(7));
        miniNextBtn.setOnClickListener(v -> VelvetYouTubeMusicView.this.host.onCommand("next"));
        miniRow.addView(miniPrevBtn, new LinearLayout.LayoutParams(dp(36), dp(36)));
        miniRow.addView(miniPlayPauseBtn, new LinearLayout.LayoutParams(dp(38), dp(38)));
        miniRow.addView(miniNextBtn, new LinearLayout.LayoutParams(dp(36), dp(36)));

        miniPlayerBar.addView(miniRow, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(56)));
        browseChromeRoot.addView(miniPlayerBar, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        // ===== Build 3-BUTTON FOOTER NAVBAR (Home, Search, Library) =====
        View footerDivider = new View(context);
        footerDivider.setBackgroundColor(YTM_BORDER);
        browseChromeRoot.addView(footerDivider, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, Math.max(1, dp(1))));

        footerBar = new LinearLayout(context);
        footerBar.setOrientation(LinearLayout.HORIZONTAL);
        footerBar.setBackgroundColor(YTM_SURFACE);
        footerBar.setGravity(Gravity.CENTER_VERTICAL);

        footerHomeIcon = new ImageView(context);
        footerHomeLabel = makeText(10.5f, YTM_TEXT, true);
        footerBar.addView(makeFooterTab(R.drawable.ic_velvet_home, R.string.bridge_ytm_nav_home, footerHomeIcon, footerHomeLabel,
                () -> switchRootTab(Screen.HOME)), new LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f));

        footerSearchIcon = new ImageView(context);
        footerSearchLabel = makeText(10.5f, YTM_TEXT_SEC, false);
        footerBar.addView(makeFooterTab(R.drawable.ic_velvet_search, R.string.bridge_ytm_nav_search, footerSearchIcon, footerSearchLabel,
                () -> switchRootTab(Screen.SEARCH)), new LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f));

        footerLibraryIcon = new ImageView(context);
        footerLibraryLabel = makeText(10.5f, YTM_TEXT_SEC, false);
        footerBar.addView(makeFooterTab(R.drawable.ic_velvet_library, R.string.bridge_ytm_nav_library, footerLibraryIcon, footerLibraryLabel,
                () -> switchRootTab(Screen.LIBRARY)), new LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f));

        browseChromeRoot.addView(footerBar, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(56)));

        // ===== Build FULL NOW PLAYING PLAYER (Portrait & Landscape shared widgets) =====
        playerRoot = new FrameLayout(context);
        playerRoot.setBackgroundColor(YTM_BG);
        playerRoot.setVisibility(GONE);

        playerPortraitRoot = new LinearLayout(context);
        playerPortraitRoot.setOrientation(LinearLayout.VERTICAL);
        playerPortraitTop = new LinearLayout(context);
        playerPortraitTop.setOrientation(LinearLayout.VERTICAL);
        playerPortraitTop.setPadding(dp(16), dp(2), dp(16), dp(4));
        playerPortraitQueueScroll = new ScrollView(context);
        attachQueueLoadMoreListener(playerPortraitQueueScroll);
        playerRoot.addView(playerPortraitRoot, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        playerLandscapeRoot = new LinearLayout(context);
        playerLandscapeRoot.setOrientation(LinearLayout.HORIZONTAL);
        playerLandscapeRoot.setPadding(dp(12), dp(6), dp(12), dp(6));
        playerLandscapeRoot.setVisibility(GONE);
        playerLandscapeLeft = new LinearLayout(context);
        playerLandscapeLeft.setOrientation(LinearLayout.VERTICAL);
        playerLandscapeLeft.setGravity(Gravity.CENTER_HORIZONTAL);
        playerLandscapeMediaSlot = new FrameLayout(context);
        playerLandscapeMediaSlot.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (currentScreen == Screen.PLAYER && isLandscapeViewport() && (r - l != or - ol || b - t != ob - ot)) {
                fitMediaBoxInSlot(r - l, b - t);
            }
        });
        playerLandscapeRoot.addView(playerLandscapeLeft, new LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1.05f));
        playerLandscapeRight = new LinearLayout(context);
        playerLandscapeRight.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams lrLp = new LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f);
        lrLp.setMarginStart(dp(14));
        playerLandscapeRoot.addView(playerLandscapeRight, lrLp);
        playerLandscapeQueueScroll = new ScrollView(context);
        attachQueueLoadMoreListener(playerLandscapeQueueScroll);
        playerRoot.addView(playerLandscapeRoot, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        // Shared player widgets
        playerTopBar = new LinearLayout(context);
        playerTopBar.setOrientation(LinearLayout.HORIZONTAL);
        playerTopBar.setGravity(Gravity.CENTER_VERTICAL);
        ImageButton pMinBtn = makeIconButton(R.drawable.ic_velvet_chevron_down, R.string.bridge_ytm_cd_minimize, YTM_TEXT);
        pMinBtn.setOnClickListener(v -> closePlayer());
        playerTopBar.addView(pMinBtn, new LinearLayout.LayoutParams(dp(40), dp(40)));

        LinearLayout modePill = new LinearLayout(context);
        modePill.setOrientation(LinearLayout.HORIZONTAL);
        modePill.setPadding(dp(3), dp(3), dp(3), dp(3));
        modePill.setBackground(roundedShape(YTM_SURFACE, YTM_BORDER, 999));
        modeMusicBtn = makeText(12f, YTM_TEXT, true);
        modeMusicBtn.setText(R.string.bridge_mode_music);
        modeMusicBtn.setPadding(dp(14), dp(5), dp(14), dp(5));
        modeMusicBtn.setOnClickListener(v -> switchVideoMode("music"));
        modeVideoBtn = makeText(12f, YTM_TEXT_SEC, true);
        modeVideoBtn.setText(R.string.bridge_mode_video);
        modeVideoBtn.setPadding(dp(14), dp(5), dp(14), dp(5));
        modeVideoBtn.setOnClickListener(v -> switchVideoMode("video"));
        modePill.addView(modeMusicBtn);
        modePill.addView(modeVideoBtn);
        LinearLayout modeWrap = new LinearLayout(context);
        modeWrap.setGravity(Gravity.CENTER);
        modeWrap.addView(modePill);
        playerTopBar.addView(modeWrap, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));

        playerWindowBtn = makeIconButton(R.drawable.ic_velvet_window, R.string.bridge_cd_window_show, YTM_TEXT);
        playerWindowBtn.setOnClickListener(v -> VelvetYouTubeMusicView.this.host.onWindowToggle());
        playerExpandBtn = makeIconButton(R.drawable.ic_velvet_expand, R.string.bridge_cd_expand, YTM_TEXT);
        playerExpandBtn.setOnClickListener(v -> VelvetYouTubeMusicView.this.host.onExpandToggle());
        playerTopBar.addView(playerWindowBtn, new LinearLayout.LayoutParams(dp(36), dp(36)));
        playerTopBar.addView(playerExpandBtn, new LinearLayout.LayoutParams(dp(36), dp(36)));

        // Artwork / Video container
        playerMediaBox = new FrameLayout(context);
        playerMediaBox.setBackground(roundedShape(YTM_SURFACE, Color.TRANSPARENT, 12));
        playerMediaBox.setClipToOutline(true);
        playerArtworkView = new ImageView(context);
        playerArtworkView.setScaleType(ImageView.ScaleType.CENTER_CROP);
        playerArtworkView.setImageResource(R.drawable.ic_velvet_app_ytmusic);
        playerArtworkView.setPadding(dp(44), dp(44), dp(44), dp(44));
        playerMediaBox.addView(playerArtworkView, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        playerVideoView = new ImageView(context);
        playerVideoView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        playerVideoView.setBackgroundColor(Color.BLACK);
        playerVideoView.setVisibility(GONE);
        playerMediaBox.addView(playerVideoView, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        attachSwipeDownToDismiss(playerTopBar);
        attachSwipeDownToDismiss(playerMediaBox);
        attachSwipeDownToDismiss(playerLandscapeLeft);

        // Title + Artist
        playerMetaBlock = new LinearLayout(context);
        playerMetaBlock.setOrientation(LinearLayout.VERTICAL);
        playerTitle = makeText(20f, YTM_TEXT, true);
        playerTitle.setMaxLines(1);
        playerTitle.setEllipsize(TextUtils.TruncateAt.END);
        playerArtist = makeText(14f, YTM_TEXT_SEC, false);
        playerArtist.setMaxLines(1);
        playerArtist.setEllipsize(TextUtils.TruncateAt.END);
        playerMetaBlock.addView(playerTitle);
        LinearLayout.LayoutParams paLp = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        paLp.topMargin = dp(2);
        playerMetaBlock.addView(playerArtist, paLp);

        // Like / Dislike row DIRECTLY ABOVE seekbar
        playerRatingRow = new LinearLayout(context);
        playerRatingRow.setOrientation(LinearLayout.HORIZONTAL);
        playerRatingRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout ratingPill = new LinearLayout(context);
        ratingPill.setOrientation(LinearLayout.HORIZONTAL);
        ratingPill.setBackground(roundedShape(YTM_SURFACE, YTM_BORDER, 999));
        ratingPill.setPadding(dp(4), dp(2), dp(4), dp(2));
        playerLikeBtn = makeIconButton(R.drawable.ic_velvet_thumb_up, R.string.bridge_cd_like, YTM_TEXT);
        playerLikeBtn.setPadding(dp(12), dp(6), dp(12), dp(6));
        playerLikeBtn.setOnClickListener(v -> VelvetYouTubeMusicView.this.host.onCommand("like"));
        View rDiv = new View(context);
        rDiv.setBackgroundColor(YTM_BORDER);
        playerDislikeBtn = makeIconButton(R.drawable.ic_velvet_thumb_down, R.string.bridge_yt_cd_dislike, YTM_TEXT);
        playerDislikeBtn.setPadding(dp(12), dp(6), dp(12), dp(6));
        playerDislikeBtn.setOnClickListener(v -> VelvetYouTubeMusicView.this.host.onCommand("dislike"));
        ratingPill.addView(playerLikeBtn, new LinearLayout.LayoutParams(dp(44), dp(34)));
        ratingPill.addView(rDiv, new LinearLayout.LayoutParams(Math.max(1, dp(1)), dp(18)));
        ratingPill.addView(playerDislikeBtn, new LinearLayout.LayoutParams(dp(44), dp(34)));
        playerRatingRow.addView(ratingPill);

        // Seekbar + timestamps
        playerSeekBlock = new LinearLayout(context);
        playerSeekBlock.setOrientation(LinearLayout.VERTICAL);
        playerSeekBar = new SeekBar(context);
        playerSeekBar.setMax(1000);
        playerSeekBar.setProgressTintList(ColorStateList.valueOf(YTM_TEXT));
        playerSeekBar.setThumbTintList(ColorStateList.valueOf(YTM_TEXT));
        playerSeekBar.setProgressBackgroundTintList(ColorStateList.valueOf(0x44FFFFFF));
        playerSeekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (fromUser && currentMedia != null && currentMedia.durationMs > 0L) {
                    long target = Math.round((progress / 1000.0) * currentMedia.durationMs);
                    playerElapsedText.setText(formatTime(target));
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
                seeking = true;
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                seeking = false;
                if (currentMedia != null && currentMedia.durationMs > 0L) {
                    long target = Math.round((seekBar.getProgress() / 1000.0) * currentMedia.durationMs);
                    VelvetYouTubeMusicView.this.host.onCommand("seek", target);
                }
            }
        });
        playerSeekBlock.addView(playerSeekBar, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        LinearLayout timesRow = new LinearLayout(context);
        timesRow.setOrientation(LinearLayout.HORIZONTAL);
        playerElapsedText = makeText(11.5f, YTM_TEXT_SEC, false);
        playerElapsedText.setTypeface(monoTypeface);
        playerElapsedText.setText("0:00");
        playerDurationText = makeText(11.5f, YTM_TEXT_SEC, false);
        playerDurationText.setTypeface(monoTypeface);
        playerDurationText.setGravity(Gravity.END);
        playerDurationText.setText("0:00");
        timesRow.addView(playerElapsedText, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        timesRow.addView(playerDurationText, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        playerSeekBlock.addView(timesRow, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        // 5-button Transport Row: Shuffle, Prev, Play/Pause (white circle), Next, Repeat-One
        playerTransportRow = new LinearLayout(context);
        playerTransportRow.setOrientation(LinearLayout.HORIZONTAL);
        playerTransportRow.setGravity(Gravity.CENTER_VERTICAL);

        playerShuffleBtn = makeIconButton(R.drawable.ic_velvet_shuffle, R.string.bridge_cd_shuffle, YTM_TEXT_SEC);
        playerShuffleBtn.setOnClickListener(v -> {
            VelvetYouTubeMusicView.this.host.onCommand("shuffle");
            handler.postDelayed(() -> {
                if (currentScreen == Screen.PLAYER) {
                    VelvetYouTubeMusicView.this.host.onBrowse("queue");
                }
            }, 500L);
            handler.postDelayed(() -> {
                if (currentScreen == Screen.PLAYER) {
                    VelvetYouTubeMusicView.this.host.onBrowse("queue");
                }
            }, 1300L);
        });

        ImageButton prevBtn = makeIconButton(R.drawable.ic_velvet_skip_prev, R.string.bridge_cd_prev, YTM_TEXT);
        prevBtn.setOnClickListener(v -> VelvetYouTubeMusicView.this.host.onCommand("previous"));

        playerPlayPauseBtn = makeIconButton(R.drawable.ic_velvet_play, R.string.bridge_cd_play, YTM_BG);
        playerPlayPauseBtn.setPadding(dp(16), dp(16), dp(16), dp(16));
        playerPlayPauseBtn.setBackground(new RippleDrawable(
                ColorStateList.valueOf(0x33000000),
                roundedShape(YTM_TEXT, Color.TRANSPARENT, 999),
                roundedShape(Color.WHITE, Color.TRANSPARENT, 999)));
        playerPlayPauseBtn.setOnClickListener(v -> VelvetYouTubeMusicView.this.host.onCommand("toggle"));

        ImageButton nextBtn = makeIconButton(R.drawable.ic_velvet_skip_next, R.string.bridge_cd_next, YTM_TEXT);
        nextBtn.setOnClickListener(v -> VelvetYouTubeMusicView.this.host.onCommand("next"));

        playerRepeatBtn = makeIconButton(R.drawable.ic_velvet_repeat, R.string.bridge_ytm_repeat_one, YTM_TEXT_SEC);
        playerRepeatBtn.setOnClickListener(v -> VelvetYouTubeMusicView.this.host.onCommand("repeat"));

        playerTransportRow.addView(playerShuffleBtn, new LinearLayout.LayoutParams(0, dp(48), 1f));
        playerTransportRow.addView(prevBtn, new LinearLayout.LayoutParams(0, dp(48), 1f));
        FrameLayout playWrap = new FrameLayout(context);
        playWrap.addView(playerPlayPauseBtn, new LayoutParams(dp(64), dp(64), Gravity.CENTER));
        playerTransportRow.addView(playWrap, new LinearLayout.LayoutParams(0, dp(68), 1.3f));
        playerTransportRow.addView(nextBtn, new LinearLayout.LayoutParams(0, dp(48), 1f));
        playerTransportRow.addView(playerRepeatBtn, new LinearLayout.LayoutParams(0, dp(48), 1f));

        // Queue Header + Autoplay toggle
        playerQueueHeaderBlock = new LinearLayout(context);
        playerQueueHeaderBlock.setOrientation(LinearLayout.VERTICAL);

        View qHandleBar = new View(context);
        qHandleBar.setBackground(roundedShape(0x44FFFFFF, Color.TRANSPARENT, 999));
        LinearLayout.LayoutParams qhbLp = new LinearLayout.LayoutParams(dp(36), dp(4));
        qhbLp.gravity = Gravity.CENTER_HORIZONTAL;
        qhbLp.bottomMargin = dp(10);
        playerQueueHeaderBlock.addView(qHandleBar, qhbLp);

        LinearLayout qMetaRow = new LinearLayout(context);
        qMetaRow.setOrientation(LinearLayout.HORIZONTAL);
        qMetaRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout qTitleCol = new LinearLayout(context);
        qTitleCol.setOrientation(LinearLayout.VERTICAL);
        TextView upNextLbl = makeText(11f, YTM_TEXT_SEC, true);
        upNextLbl.setText(context.getString(R.string.bridge_ytm_up_next).toUpperCase(Locale.ROOT));
        playerQueueSubtitle = makeText(15f, YTM_TEXT, true);
        playerQueueSubtitle.setMaxLines(1);
        playerQueueSubtitle.setEllipsize(TextUtils.TruncateAt.END);
        qTitleCol.addView(upNextLbl);
        qTitleCol.addView(playerQueueSubtitle);
        qMetaRow.addView(qTitleCol, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        playerQueueHeaderBlock.addView(qMetaRow, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        playerQueueContainer = new LinearLayout(context);
        playerQueueContainer.setOrientation(LinearLayout.VERTICAL);
        playerQueueContainer.setPadding(0, dp(8), 0, dp(16));

        addView(playerRoot, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        // ===== Build SONG CONTEXT MENU BOTTOM SHEET (strictly 3 options) =====
        contextSheetScrim = new FrameLayout(context);
        contextSheetScrim.setBackgroundColor(0x99000000);
        contextSheetScrim.setVisibility(GONE);
        contextSheetScrim.setOnClickListener(v -> hideContextMenu());

        contextSheetCard = new LinearLayout(context);
        contextSheetCard.setOrientation(LinearLayout.VERTICAL);
        contextSheetCard.setClickable(true);
        contextSheetCard.setBackground(roundedTopShape(YTM_SURFACE, 20));
        contextSheetCard.setPadding(dp(16), dp(14), dp(16), dp(22));

        LinearLayout ctxHeader = new LinearLayout(context);
        ctxHeader.setOrientation(LinearLayout.HORIZONTAL);
        ctxHeader.setGravity(Gravity.CENTER_VERTICAL);
        ctxHeader.setPadding(0, 0, 0, dp(12));
        ctxThumb = new ImageView(context);
        ctxThumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
        ctxThumb.setBackground(roundedShape(YTM_SURFACE_HIGH, Color.TRANSPARENT, 6));
        ctxThumb.setClipToOutline(true);
        ctxHeader.addView(ctxThumb, new LinearLayout.LayoutParams(dp(48), dp(48)));
        LinearLayout ctxTextCol = new LinearLayout(context);
        ctxTextCol.setOrientation(LinearLayout.VERTICAL);
        ctxTitle = makeText(15f, YTM_TEXT, true);
        ctxTitle.setMaxLines(1);
        ctxTitle.setEllipsize(TextUtils.TruncateAt.END);
        ctxSubtitle = makeText(12.5f, YTM_TEXT_SEC, false);
        ctxSubtitle.setMaxLines(1);
        ctxSubtitle.setEllipsize(TextUtils.TruncateAt.END);
        ctxTextCol.addView(ctxTitle);
        ctxTextCol.addView(ctxSubtitle);
        LinearLayout.LayoutParams ctLp = new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        ctLp.setMarginStart(dp(12));
        ctxHeader.addView(ctxTextCol, ctLp);
        contextSheetCard.addView(ctxHeader);

        View ctxDiv = new View(context);
        ctxDiv.setBackgroundColor(YTM_BORDER);
        contextSheetCard.addView(ctxDiv, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, Math.max(1, dp(1))));

        contextSheetCard.addView(makeContextRow(R.drawable.ic_velvet_queue_play_next, R.string.bridge_ytm_ctx_play_next, () -> {
            String vid = extractVideoIdFromItem(ctxTargetItem);
            if (!vid.isEmpty()) {
                VelvetYouTubeMusicView.this.host.onCommand("play_next", vid);
                if (currentScreen == Screen.PLAYER) {
                    handler.removeCallbacks(delayedQueueRefreshRunnable);
                    handler.postDelayed(delayedQueueRefreshRunnable, 650L);
                }
                Toast.makeText(getContext(), R.string.bridge_ytm_toast_play_next, Toast.LENGTH_SHORT).show();
            }
            hideContextMenu();
        }));
        contextSheetCard.addView(makeContextRow(R.drawable.ic_velvet_queue_add, R.string.bridge_ytm_ctx_add_to_queue, () -> {
            String vid = extractVideoIdFromItem(ctxTargetItem);
            if (!vid.isEmpty()) {
                VelvetYouTubeMusicView.this.host.onCommand("add_to_queue", vid);
                if (currentScreen == Screen.PLAYER) {
                    handler.removeCallbacks(delayedQueueRefreshRunnable);
                    handler.postDelayed(delayedQueueRefreshRunnable, 650L);
                }
                Toast.makeText(getContext(), R.string.bridge_ytm_toast_added_queue, Toast.LENGTH_SHORT).show();
            }
            hideContextMenu();
        }));
        contextSheetCard.addView(makeContextRow(R.drawable.ic_velvet_radio, R.string.bridge_ytm_ctx_start_mix, () -> {
            VelvetBridgeModels.MediaItem item = ctxTargetItem;
            String vid = extractVideoIdFromItem(item);
            if (!vid.isEmpty()) {
                VelvetYouTubeMusicView.this.host.onCommand("start_mix", vid);
                Toast.makeText(getContext(), R.string.bridge_ytm_toast_starting_mix, Toast.LENGTH_SHORT).show();
                openPlayer();
            }
            hideContextMenu();
        }));

        contextSheetScrim.addView(contextSheetCard, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));
        addView(contextSheetScrim, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        updateSearchChipStyles();
        updateLibraryChipStyles();
        updateFooterStyles();
        updateModeToggleUi();
    }

    // ===== Public Lifecycle API =====

    public void onActivated(VelvetBridgeModels.RemoteAppInfo info,
                            VelvetBridgeModels.MediaPlaybackState media,
                            Bitmap artwork) {
        updateAppInfo(info);
        if (media != null) {
            applyMediaState(media, artwork);
        }
        showScreen(Screen.HOME);
        if (homeItems.isEmpty()) {
            showHomeLoading();
            host.onBrowse("ytm_home");
        } else {
            renderHome();
        }
        syncVideoSubscription();
        startTickingIfNeeded();
    }

    public void onDeactivated() {
        handler.removeCallbacks(tickRunnable);
        hideContextMenu();
        hideKeyboard();
        if (videoSubscribed) {
            videoSubscribed = false;
            host.onVideoSubscriptionNeeded(false, 0, 0);
        }
    }

    public boolean handleBackPressed() {
        if (contextSheetScrim.getVisibility() == VISIBLE) {
            hideContextMenu();
            return true;
        }
        if (currentScreen == Screen.PLAYER) {
            closePlayer();
            return true;
        }
        if (!backStack.isEmpty()) {
            navigateBack();
            return true;
        }
        if (currentScreen != Screen.HOME) {
            switchRootTab(Screen.HOME);
            return true;
        }
        return false;
    }

    public void onViewportSizeChanged(int w, int h) {
        if (w <= 0 || h <= 0) return;
        boolean orientationChanged = (lastViewportW > 0 && lastViewportH > 0)
                && ((w > h) != (lastViewportW > lastViewportH));
        lastViewportW = w;
        lastViewportH = h;
        boolean landscape = w > h;

        if (currentScreen == Screen.PLAYER) {
            reparentPlayerViews(landscape);
            updatePlayerMediaSize(w, h, landscape);
        } else if (orientationChanged) {
            if (currentScreen == Screen.HOME) renderHome();
            else if (currentScreen == Screen.ARTIST_ALBUMS) {
                renderArtistAlbumsGrid(filterItemsByGroup(currentArtistItems, artistAlbumsShowingSingles ? "singles" : "albums"));
            }
        }
    }

    public void setExpandedState(boolean expanded) {
        this.expanded = expanded;
        int icon = expanded ? R.drawable.ic_velvet_collapse : R.drawable.ic_velvet_expand;
        int cd = expanded ? R.string.bridge_cd_collapse : R.string.bridge_cd_expand;
        homeExpandBtn.setImageResource(icon);
        homeExpandBtn.setContentDescription(getContext().getString(cd));
        libraryExpandBtn.setImageResource(icon);
        libraryExpandBtn.setContentDescription(getContext().getString(cd));
        playerExpandBtn.setImageResource(icon);
        playerExpandBtn.setContentDescription(getContext().getString(cd));
        syncVideoSubscription();
    }

    public void updateAppInfo(VelvetBridgeModels.RemoteAppInfo info) {
        this.currentAppInfo = info;
        boolean visible = info != null && info.windowVisible;
        int tint = visible ? YTM_RED : YTM_TEXT;
        int cd = visible ? R.string.bridge_cd_window_hide : R.string.bridge_cd_window_show;
        homeWindowBtn.setColorFilter(tint);
        homeWindowBtn.setContentDescription(getContext().getString(cd));
        libraryWindowBtn.setColorFilter(tint);
        libraryWindowBtn.setContentDescription(getContext().getString(cd));
        playerWindowBtn.setColorFilter(tint);
        playerWindowBtn.setContentDescription(getContext().getString(cd));
    }

    public void applyVideoFrame(Bitmap frame) {
        if (frame == null || !"video".equalsIgnoreCase(activeVideoMode)) return;
        lastVideoBitmap = frame;
        if (currentScreen == Screen.PLAYER) {
            playerVideoView.setImageBitmap(frame);
            if (playerVideoView.getVisibility() != VISIBLE) {
                playerVideoView.setVisibility(VISIBLE);
            }
        }
    }

    public void applyMediaState(VelvetBridgeModels.MediaPlaybackState state, Bitmap artwork) {
        if (state == null) return;
        String prevTitle = currentMedia != null ? currentMedia.title : "";
        currentMedia = state;
        if (artwork != null) {
            lastArtworkBitmap = artwork;
        }
        if (state.videoMode != null && !state.videoMode.isEmpty()) {
            activeVideoMode = state.videoMode;
        }
        updateModeToggleUi();
        syncVideoSubscription();

        boolean playing = state.isPlaying();
        miniTitle.setText(state.title.isEmpty() ? getContext().getString(R.string.bridge_nothing_playing) : state.title);
        miniArtist.setText(state.artist);
        miniPlayPauseBtn.setImageResource(playing ? R.drawable.ic_velvet_pause : R.drawable.ic_velvet_play);
        miniPlayPauseBtn.setContentDescription(getContext().getString(playing ? R.string.bridge_cd_pause : R.string.bridge_cd_play));

        playerTitle.setText(state.title.isEmpty() ? getContext().getString(R.string.bridge_nothing_playing) : state.title);
        playerArtist.setText(state.artist);
        playerPlayPauseBtn.setImageResource(playing ? R.drawable.ic_velvet_pause : R.drawable.ic_velvet_play);
        playerPlayPauseBtn.setContentDescription(getContext().getString(playing ? R.string.bridge_cd_pause : R.string.bridge_cd_play));

        playerLikeBtn.setColorFilter(state.liked ? YTM_TEXT : YTM_TEXT_SEC);
        playerLikeBtn.setAlpha(state.liked ? 1.0f : 0.65f);
        playerDislikeBtn.setColorFilter(state.disliked ? YTM_TEXT : YTM_TEXT_SEC);
        playerDislikeBtn.setAlpha(state.disliked ? 1.0f : 0.65f);

        playerShuffleBtn.setColorFilter(state.shuffle ? YTM_TEXT : YTM_TEXT_SEC);
        playerShuffleBtn.setAlpha(state.shuffle ? 1.0f : 0.55f);

        boolean repeatOne = "one".equalsIgnoreCase(state.repeat);
        boolean repeatAll = "all".equalsIgnoreCase(state.repeat) || "list".equalsIgnoreCase(state.repeat);
        playerRepeatBtn.setImageResource(repeatOne ? R.drawable.ic_velvet_repeat_one : R.drawable.ic_velvet_repeat);
        playerRepeatBtn.setColorFilter((repeatOne || repeatAll) ? YTM_TEXT : YTM_TEXT_SEC);
        playerRepeatBtn.setAlpha((repeatOne || repeatAll) ? 1.0f : 0.55f);

        if (artwork != null) {
            miniThumb.setTag(null);
            miniThumb.setImageBitmap(artwork);
            miniThumb.setPadding(0, 0, 0, 0);
            playerArtworkView.setTag(null);
            playerArtworkView.setImageBitmap(artwork);
            playerArtworkView.setPadding(0, 0, 0, 0);
        } else if (state.artworkUrl != null && !state.artworkUrl.isEmpty()) {
            loadImageInto(miniThumb, state.artworkUrl, R.drawable.ic_velvet_app_ytmusic, 8, false);
            loadImageInto(playerArtworkView, state.artworkUrl, R.drawable.ic_velvet_app_ytmusic, 44, false);
        }

        boolean hasActive = !state.title.isEmpty() || playing;
        miniPlayerBar.setVisibility(currentScreen != Screen.PLAYER && hasActive ? VISIBLE : GONE);
        updateProgressUi();
        startTickingIfNeeded();

        if (!state.title.isEmpty() && !state.title.equals(prevTitle) && currentScreen == Screen.PLAYER) {
            renderQueueList();
            boolean foundInQueue = false;
            for (VelvetBridgeModels.MediaItem q : queueItems) {
                if (state.title.equalsIgnoreCase(q.title)) {
                    foundInQueue = true;
                    break;
                }
            }
            if (queueItems.size() <= 1 || !foundInQueue) {
                queueShortRetryCount = 0;
                handler.removeCallbacks(delayedQueueRefreshRunnable);
                handler.postDelayed(delayedQueueRefreshRunnable, 1000L);
            }
        }
    }

    public void showItems(VelvetBridgeModels.AppItemsPayload payload) {
        if (payload == null) return;
        String section = payload.section != null ? payload.section : "";

        if ("ytm_home".equals(section) || "home".equals(section) || section.startsWith("ytm_home_chip:")) {
            homeItems = new ArrayList<>(payload.items);
            if (payload.container != null && payload.container.playAllUri != null) {
                homePlayAllUri = payload.container.playAllUri;
            }
            if (currentScreen == Screen.HOME) {
                renderHome();
            }
            return;
        }

        if ("ytm_library".equals(section)) {
            libraryItems = new ArrayList<>(payload.items);
            if (currentScreen == Screen.LIBRARY) {
                renderLibraryList();
            }
            return;
        }

        if ("ytm_history".equals(section)) {
            historyItems = new ArrayList<>(payload.items);
            if (currentScreen == Screen.HISTORY) {
                renderHistoryList();
            }
            return;
        }

        if ("search".equals(section)) {
            searchItems = new ArrayList<>(payload.items);
            if (currentScreen == Screen.SEARCH) {
                renderSearchResults();
            }
            return;
        }

        if ("queue".equals(section)) {
            final boolean wasLoadingMore = loadingMoreQueue;
            loadingMoreQueue = false;
            handler.removeCallbacks(queueLoadMoreTimeoutRunnable);
            final ScrollView activeScroll = isLandscapeViewport() ? playerLandscapeQueueScroll : playerPortraitQueueScroll;
            final int savedScrollY = wasLoadingMore ? activeScroll.getScrollY() : -1;

            queueItems.clear();
            autoplayItems.clear();
            for (VelvetBridgeModels.MediaItem it : payload.items) {
                if ("autoplay".equalsIgnoreCase(it.group)) {
                    autoplayItems.add(it);
                } else {
                    queueItems.add(it);
                }
            }
            if (payload.container != null) {
                if (payload.container.title != null && !payload.container.title.isEmpty()) {
                    queueTitle = payload.container.title;
                }
                hasMoreQueue = payload.container.saved;
            }
            if (wasLoadingMore) {
                queueExhausted = (queueItems.size() <= prevQueueCountBeforeLoadMore);
            } else {
                queueExhausted = false;
            }
            if (currentScreen == Screen.PLAYER) {
                pendingQueueScrollY = savedScrollY;
                renderQueueList();
                if (!wasLoadingMore && queueItems.size() <= 1 && queueShortRetryCount < 4) {
                    queueShortRetryCount++;
                    handler.removeCallbacks(delayedQueueRefreshRunnable);
                    handler.postDelayed(delayedQueueRefreshRunnable, 1100L);
                } else if (queueItems.size() > 1) {
                    queueShortRetryCount = 0;
                }
            }
            return;
        }

        if ("container".equals(section)) {
            if ("artist_top".equals(pendingContainerTarget)) {
                pendingContainerTarget = "";
                renderTrackListInto(artistTopList, payload.items, false);
                return;
            }
            if ("artist_albums".equals(pendingContainerTarget) || "artist_singles".equals(pendingContainerTarget)) {
                pendingContainerTarget = "";
                renderArtistAlbumsGrid(payload.items);
                return;
            }
            VelvetBridgeModels.ContainerHeader header = payload.container;
            if (header != null && "artist".equalsIgnoreCase(header.kind)) {
                currentArtistHeader = header;
                currentArtistItems = new ArrayList<>(payload.items);
                artistAlbumsArtistName = header.title;
                artistAlbumsBrowseId = header.albumsBrowseId;
                artistSinglesBrowseId = header.singlesBrowseId;
                renderArtistDetail();
            } else {
                currentContainer = header;
                currentContainerItems = new ArrayList<>(payload.items);
                renderContainerDetail();
            }
        }
    }

    // ===== Navigation =====

    private void switchRootTab(Screen tab) {
        hideKeyboard();
        backStack.clear();
        showScreen(tab);
        if (tab == Screen.HOME) {
            if (homeItems.isEmpty()) {
                showHomeLoading();
                host.onBrowse("ytm_home");
            } else {
                renderHome();
            }
        } else if (tab == Screen.SEARCH) {
            renderSearchResults();
        } else if (tab == Screen.LIBRARY) {
            if (libraryItems.isEmpty()) {
                showSimpleLoading(libraryList);
                host.onBrowse("ytm_library");
            } else {
                renderLibraryList();
            }
        }
    }

    private void pushCurrentScreenToBackStack() {
        backStack.push(new ScreenEntry(
                currentScreen,
                currentScreen == Screen.ARTIST_DETAIL ? currentArtistHeader : currentContainer,
                currentScreen == Screen.ARTIST_DETAIL ? currentArtistItems : currentContainerItems,
                artistAlbumsArtistName,
                artistAlbumsBrowseId,
                artistSinglesBrowseId,
                currentArtistHeader != null ? currentArtistHeader.topSongsBrowseId : null));
    }

    private void navigateBack() {
        hideKeyboard();
        if (backStack.isEmpty()) {
            switchRootTab(Screen.HOME);
            return;
        }
        ScreenEntry prev = backStack.pop();
        if (prev.screen == Screen.ARTIST_DETAIL) {
            currentArtistHeader = prev.container;
            currentArtistItems = prev.items;
            showScreen(Screen.ARTIST_DETAIL);
            renderArtistDetail();
        } else if (prev.screen == Screen.CONTAINER_DETAIL) {
            currentContainer = prev.container;
            currentContainerItems = prev.items;
            showScreen(Screen.CONTAINER_DETAIL);
            renderContainerDetail();
        } else if (prev.screen == Screen.HOME) {
            showScreen(Screen.HOME);
            renderHome();
        } else if (prev.screen == Screen.LIBRARY) {
            showScreen(Screen.LIBRARY);
            renderLibraryList();
        } else if (prev.screen == Screen.SEARCH) {
            showScreen(Screen.SEARCH);
            renderSearchResults();
        } else {
            showScreen(prev.screen);
        }
    }

    private void openHistory() {
        pushCurrentScreenToBackStack();
        showScreen(Screen.HISTORY);
        showSimpleLoading(historyList);
        host.onBrowse("ytm_history");
    }

    private void openContainer(VelvetBridgeModels.MediaItem item) {
        if (item == null) return;
        hideKeyboard();
        pushCurrentScreenToBackStack();
        if ("artist".equalsIgnoreCase(item.kind)) {
            currentArtistHeader = new VelvetBridgeModels.ContainerHeader(
                    item.id, item.title, item.subtitle, item.thumbnailUrl, null, "artist");
            currentArtistItems = new ArrayList<>();
            showScreen(Screen.ARTIST_DETAIL);
            artistBody.removeAllViews();
            artistStickyTitle.setText(item.title);
            showSimpleLoading(artistBody);
        } else {
            currentContainer = new VelvetBridgeModels.ContainerHeader(
                    item.id, item.title, item.subtitle, item.thumbnailUrl, item.uri, item.kind);
            currentContainerItems = new ArrayList<>();
            showScreen(Screen.CONTAINER_DETAIL);
            containerBody.removeAllViews();
            containerStickyTitle.setText(item.title);
            showSimpleLoading(containerBody);
        }
        pendingContainerTarget = "";
        host.onOpenContainer(item);
    }

    private void openArtistTopSongs() {
        if (currentArtistHeader == null) return;
        pushCurrentScreenToBackStack();
        showScreen(Screen.ARTIST_TOP_SONGS);
        List<VelvetBridgeModels.MediaItem> localTop = filterItemsByGroup(currentArtistItems, "top_songs");
        if (currentArtistHeader.topSongsBrowseId != null && !currentArtistHeader.topSongsBrowseId.isEmpty()) {
            pendingContainerTarget = "artist_top";
            if (!localTop.isEmpty()) {
                renderTrackListInto(artistTopList, localTop, false);
            } else {
                showSimpleLoading(artistTopList);
            }
            host.onOpenContainerById(currentArtistHeader.topSongsBrowseId, "playlist", currentArtistHeader.title);
        } else {
            renderTrackListInto(artistTopList, localTop, false);
        }
    }

    private void openArtistAlbums(boolean startOnSingles) {
        if (currentArtistHeader == null) return;
        pushCurrentScreenToBackStack();
        artistAlbumsShowingSingles = startOnSingles;
        artistAlbumsArtistName = currentArtistHeader.title;
        artistAlbumsBrowseId = currentArtistHeader.albumsBrowseId;
        artistSinglesBrowseId = currentArtistHeader.singlesBrowseId;
        artistAlbumsHeaderTitle.setText(artistAlbumsArtistName);
        updateArtistAlbumsTabStyles();
        showScreen(Screen.ARTIST_ALBUMS);

        String targetBrowse = startOnSingles ? artistSinglesBrowseId : artistAlbumsBrowseId;
        List<VelvetBridgeModels.MediaItem> local = filterItemsByGroup(currentArtistItems, startOnSingles ? "singles" : "albums");
        if (targetBrowse != null && !targetBrowse.isEmpty()) {
            pendingContainerTarget = startOnSingles ? "artist_singles" : "artist_albums";
            if (!local.isEmpty()) {
                renderArtistAlbumsGrid(local);
            } else {
                showGridLoading(artistAlbumsGridContainer);
            }
            host.onOpenContainerById(targetBrowse, "album", artistAlbumsArtistName);
        } else {
            renderArtistAlbumsGrid(local);
        }
    }

    private void openPlayer() {
        if (currentScreen == Screen.PLAYER) return;
        hideKeyboard();
        pushCurrentScreenToBackStack();
        showScreen(Screen.PLAYER);
        queueExhausted = false;
        loadingMoreQueue = false;
        queueShortRetryCount = 0;
        boolean landscape = isLandscapeViewport();
        reparentPlayerViews(landscape);
        updatePlayerMediaSize(getEffectiveWidth(), getEffectiveHeight(), landscape);
        renderQueueList();
        host.onBrowse("queue");
        handler.removeCallbacks(delayedQueueRefreshRunnable);
        handler.postDelayed(delayedQueueRefreshRunnable, 900L);
        syncVideoSubscription();
    }

    private void closePlayer() {
        if (currentScreen != Screen.PLAYER) return;
        if (backStack.isEmpty()) {
            showScreen(Screen.HOME);
            renderHome();
        } else {
            navigateBack();
        }
        syncVideoSubscription();
    }

    private void showScreen(Screen screen) {
        currentScreen = screen;
        boolean isPlayer = screen == Screen.PLAYER;
        browseChromeRoot.setVisibility(isPlayer ? GONE : VISIBLE);
        playerRoot.setVisibility(isPlayer ? VISIBLE : GONE);

        homeRoot.setVisibility(screen == Screen.HOME ? VISIBLE : GONE);
        searchRoot.setVisibility(screen == Screen.SEARCH ? VISIBLE : GONE);
        libraryRoot.setVisibility(screen == Screen.LIBRARY ? VISIBLE : GONE);
        historyRoot.setVisibility(screen == Screen.HISTORY ? VISIBLE : GONE);
        containerRoot.setVisibility(screen == Screen.CONTAINER_DETAIL ? VISIBLE : GONE);
        artistRoot.setVisibility(screen == Screen.ARTIST_DETAIL ? VISIBLE : GONE);
        artistTopRoot.setVisibility(screen == Screen.ARTIST_TOP_SONGS ? VISIBLE : GONE);
        artistAlbumsRoot.setVisibility(screen == Screen.ARTIST_ALBUMS ? VISIBLE : GONE);

        boolean hasActive = currentMedia != null && (!currentMedia.title.isEmpty() || currentMedia.isPlaying());
        miniPlayerBar.setVisibility(!isPlayer && hasActive ? VISIBLE : GONE);
        updateFooterStyles();
        syncVideoSubscription();
    }

    // ===== Renderers =====

    private void showHomeLoading() {
        homeBody.removeAllViews();
        TextView tv = makeText(13.5f, YTM_TEXT_SEC, false);
        tv.setText(R.string.bridge_loading);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(16), dp(40), dp(16), dp(40));
        homeBody.addView(tv, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
    }

    private void renderHome() {
        homeBody.removeAllViews();
        List<VelvetBridgeModels.MediaItem> chips = filterItemsByGroup(homeItems, "home_chip");
        List<VelvetBridgeModels.MediaItem> grid = filterItemsByGroup(homeItems, "grid");
        List<VelvetBridgeModels.MediaItem> mixes = filterItemsByGroup(homeItems, "mixes");
        List<VelvetBridgeModels.MediaItem> mixtapes = filterItemsByGroup(homeItems, "mixtapes");
        Map<String, List<VelvetBridgeModels.MediaItem>> extraShelves = new LinkedHashMap<>();
        for (VelvetBridgeModels.MediaItem it : homeItems) {
            if (it.group != null && it.group.startsWith("shelf:")) {
                String shelfName = it.group.substring("shelf:".length()).trim();
                if (!shelfName.isEmpty()) {
                    List<VelvetBridgeModels.MediaItem> list = extraShelves.get(shelfName);
                    if (list == null) {
                        list = new ArrayList<>();
                        extraShelves.put(shelfName, list);
                    }
                    list.add(it);
                }
            }
        }

        // Fallback if backend returned ungrouped items
        if (grid.isEmpty() && mixes.isEmpty() && mixtapes.isEmpty() && !homeItems.isEmpty()) {
            for (VelvetBridgeModels.MediaItem it : homeItems) {
                if ("chip".equalsIgnoreCase(it.kind)) continue;
                if (it.isContainer() && mixtapes.size() < 12) mixtapes.add(it);
                else if (grid.size() < 26) grid.add(it);
                else if (mixes.size() < 12) mixes.add(it);
            }
        }

        // Top mood/activity filter chips from FEmusic_home
        if (!chips.isEmpty()) {
            HorizontalScrollView chipScroll = new HorizontalScrollView(getContext());
            chipScroll.setHorizontalScrollBarEnabled(false);
            chipScroll.setPadding(dp(14), dp(2), dp(14), dp(8));
            chipScroll.setClipToPadding(false);
            LinearLayout chipRow = new LinearLayout(getContext());
            chipRow.setOrientation(LinearLayout.HORIZONTAL);
            for (int i = 0; i < chips.size(); i++) {
                final VelvetBridgeModels.MediaItem c = chips.get(i);
                final boolean selected = c.id.equals(activeHomeChipId);
                TextView tv = makeChip(c.title);
                tv.setTextColor(selected ? YTM_BG : YTM_TEXT);
                tv.setBackground(roundedShape(selected ? YTM_TEXT : YTM_SURFACE, selected ? Color.TRANSPARENT : YTM_BORDER, 8));
                tv.setOnClickListener(v -> {
                    if (selected) {
                        activeHomeChipId = "";
                        showHomeLoading();
                        host.onBrowse("ytm_home");
                    } else {
                        activeHomeChipId = c.id;
                        showHomeLoading();
                        host.onBrowse("ytm_home_chip:" + c.id);
                    }
                });
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, dp(32));
                if (i < chips.size() - 1) clp.setMarginEnd(dp(8));
                chipRow.addView(tv, clp);
            }
            chipScroll.addView(chipRow);
            homeBody.addView(chipScroll);
        }

        if (grid.isEmpty() && mixes.isEmpty() && mixtapes.isEmpty() && extraShelves.isEmpty()) {
            TextView empty = makeText(13.5f, YTM_TEXT_SEC, false);
            empty.setText(R.string.bridge_empty_items);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(dp(16), dp(40), dp(16), dp(40));
            homeBody.addView(empty);
            return;
        }

        // Section 1: 3-page 3x3 Speed Dial carousel with dots & 27th Random ("...") tile
        if (!grid.isEmpty()) {
            final int cols = isLandscapeViewport() ? 5 : 3;
            final int rows = isLandscapeViewport() ? 2 : 3;
            final int perPage = cols * rows;
            final int maxRealTiles = isLandscapeViewport() ? Math.min(grid.size(), perPage * 2 - 1) : Math.min(grid.size(), 26);
            final int totalSlots = maxRealTiles + 1; // +1 for random-song "..." tile at last slot
            final int pageCount = Math.max(1, (totalSlots + perPage - 1) / perPage);
            final int availW = Math.max(dp(260), getEffectiveWidth() - dp(28));
            final int gap = dp(8);
            final int tileSize = Math.max(dp(68), (availW - gap * (cols - 1)) / cols);

            final List<VelvetBridgeModels.MediaItem> randomPool = new ArrayList<>();
            for (VelvetBridgeModels.MediaItem it : grid) {
                if (!it.isContainer()) randomPool.add(it);
            }
            for (VelvetBridgeModels.MediaItem it : mixes) {
                if (!it.isContainer()) randomPool.add(it);
            }

            final HorizontalScrollView carouselScroll = new HorizontalScrollView(getContext());
            carouselScroll.setHorizontalScrollBarEnabled(false);
            carouselScroll.setPadding(dp(14), dp(6), dp(14), dp(6));
            carouselScroll.setClipToPadding(false);

            LinearLayout pagesRow = new LinearLayout(getContext());
            pagesRow.setOrientation(LinearLayout.HORIZONTAL);
            final int pageStepW = availW + dp(14);

            for (int p = 0; p < pageCount; p++) {
                LinearLayout pageGrid = new LinearLayout(getContext());
                pageGrid.setOrientation(LinearLayout.VERTICAL);
                int startIdx = p * perPage;
                LinearLayout row = null;
                for (int slot = 0; slot < perPage; slot++) {
                    int globalIdx = startIdx + slot;
                    if (globalIdx >= totalSlots) break;
                    if (slot % cols == 0) {
                        row = new LinearLayout(getContext());
                        row.setOrientation(LinearLayout.HORIZONTAL);
                        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(availW, LayoutParams.WRAP_CONTENT);
                        if (slot > 0) rlp.topMargin = gap;
                        pageGrid.addView(row, rlp);
                    }
                    View tile;
                    if (globalIdx == maxRealTiles) {
                        tile = makeRandomGridTile(randomPool);
                    } else {
                        tile = makeHomeGridTile(grid.get(globalIdx), tileSize);
                    }
                    LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(tileSize, tileSize);
                    if (slot % cols < cols - 1) tlp.setMarginEnd(gap);
                    row.addView(tile, tlp);
                }
                LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(availW, LayoutParams.WRAP_CONTENT);
                if (p < pageCount - 1) plp.setMarginEnd(dp(14));
                pagesRow.addView(pageGrid, plp);
            }
            carouselScroll.addView(pagesRow);
            homeBody.addView(carouselScroll);

            // Page indicator dots ("• • •") + clean snap-to-page on release
            if (pageCount > 1) {
                LinearLayout dotsRow = new LinearLayout(getContext());
                dotsRow.setOrientation(LinearLayout.HORIZONTAL);
                dotsRow.setGravity(Gravity.CENTER);
                dotsRow.setPadding(0, dp(4), 0, dp(10));
                final View[] dots = new View[pageCount];
                for (int p = 0; p < pageCount; p++) {
                    View dot = new View(getContext());
                    dot.setBackground(roundedShape(p == 0 ? YTM_TEXT : 0x55FFFFFF, Color.TRANSPARENT, 999));
                    LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dp(p == 0 ? 7 : 6), dp(p == 0 ? 7 : 6));
                    if (p < pageCount - 1) dlp.setMarginEnd(dp(6));
                    dots[p] = dot;
                    dotsRow.addView(dot, dlp);
                }
                homeBody.addView(dotsRow);

                carouselScroll.setOnTouchListener((v, ev) -> {
                    if (ev.getActionMasked() == MotionEvent.ACTION_UP || ev.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                        carouselScroll.post(() -> {
                            int targetPage = Math.max(0, Math.min(pageCount - 1, Math.round(carouselScroll.getScrollX() / (float) pageStepW)));
                            carouselScroll.smoothScrollTo(targetPage * pageStepW, 0);
                            for (int i = 0; i < dots.length; i++) {
                                dots[i].setBackground(roundedShape(i == targetPage ? YTM_TEXT : 0x55FFFFFF, Color.TRANSPARENT, 999));
                            }
                        });
                    }
                    return false;
                });
            }
        }

        // Section 2: Mixes de músicas (4-row horizontal pages + "Tocar tudo" pill)
        if (!mixes.isEmpty()) {
            LinearLayout hdr = new LinearLayout(getContext());
            hdr.setOrientation(LinearLayout.HORIZONTAL);
            hdr.setGravity(Gravity.CENTER_VERTICAL);
            hdr.setPadding(dp(14), dp(10), dp(14), dp(10));
            TextView title = makeText(20f, YTM_TEXT, true);
            title.setText(R.string.bridge_ytm_mixes_title);
            hdr.addView(title, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
            TextView playAll = makeOutlinedPill(getContext().getString(R.string.bridge_ytm_play_all));
            playAll.setOnClickListener(v -> {
                if (homePlayAllUri != null && !homePlayAllUri.isEmpty()) {
                    host.onPlayItem(new VelvetBridgeModels.MediaItem("mixes", title.getText().toString(), "", "", null, homePlayAllUri, "track"));
                    openPlayer();
                } else if (!mixes.isEmpty()) {
                    playTrack(mixes.get(0));
                }
            });
            hdr.addView(playAll);
            homeBody.addView(hdr);

            HorizontalScrollView hScroll = new HorizontalScrollView(getContext());
            hScroll.setHorizontalScrollBarEnabled(false);
            hScroll.setPadding(dp(14), 0, dp(14), dp(18));
            hScroll.setClipToPadding(false);
            LinearLayout pagesRow = new LinearLayout(getContext());
            pagesRow.setOrientation(LinearLayout.HORIZONTAL);

            int pageW = Math.min(dp(340), Math.max(dp(250), Math.round(getEffectiveWidth() * (isLandscapeViewport() ? 0.52f : 0.84f))));
            for (int i = 0; i < mixes.size(); i += 4) {
                LinearLayout col = new LinearLayout(getContext());
                col.setOrientation(LinearLayout.VERTICAL);
                for (int j = i; j < Math.min(mixes.size(), i + 4); j++) {
                    col.addView(makeTrackRow(mixes.get(j), -1, true, false));
                }
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(pageW, LayoutParams.WRAP_CONTENT);
                if (i + 4 < mixes.size()) clp.setMarginEnd(dp(14));
                pagesRow.addView(col, clp);
            }
            hScroll.addView(pagesRow);
            homeBody.addView(hScroll);
        }

        // Section 3: Mixtapes criadas para você (horizontal square cards)
        if (!mixtapes.isEmpty()) {
            TextView title = makeText(20f, YTM_TEXT, true);
            title.setText(R.string.bridge_ytm_mixtapes_title);
            title.setPadding(dp(14), dp(8), dp(14), dp(10));
            homeBody.addView(title);

            HorizontalScrollView hScroll = new HorizontalScrollView(getContext());
            hScroll.setHorizontalScrollBarEnabled(false);
            hScroll.setPadding(dp(14), 0, dp(14), dp(16));
            hScroll.setClipToPadding(false);
            LinearLayout cardsRow = new LinearLayout(getContext());
            cardsRow.setOrientation(LinearLayout.HORIZONTAL);
            int cardW = dp(144);
            for (int i = 0; i < mixtapes.size(); i++) {
                final VelvetBridgeModels.MediaItem item = mixtapes.get(i);
                View card = makeSquareShelfCard(item, cardW);
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(cardW, LayoutParams.WRAP_CONTENT);
                if (i < mixtapes.size() - 1) clp.setMarginEnd(dp(12));
                cardsRow.addView(card, clp);
            }
            hScroll.addView(cardsRow);
            homeBody.addView(hScroll);
        }

        // Section 4+: Extra real shelves returned directly from YouTube Music Home
        for (Map.Entry<String, List<VelvetBridgeModels.MediaItem>> entry : extraShelves.entrySet()) {
            List<VelvetBridgeModels.MediaItem> list = entry.getValue();
            if (list.isEmpty()) continue;
            TextView title = makeText(19f, YTM_TEXT, true);
            title.setText(entry.getKey());
            title.setPadding(dp(14), dp(10), dp(14), dp(10));
            homeBody.addView(title);

            HorizontalScrollView hScroll = new HorizontalScrollView(getContext());
            hScroll.setHorizontalScrollBarEnabled(false);
            hScroll.setPadding(dp(14), 0, dp(14), dp(16));
            hScroll.setClipToPadding(false);
            LinearLayout cardsRow = new LinearLayout(getContext());
            cardsRow.setOrientation(LinearLayout.HORIZONTAL);
            int cardW = dp(136);
            for (int i = 0; i < list.size(); i++) {
                View card = makeSquareShelfCard(list.get(i), cardW);
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(cardW, LayoutParams.WRAP_CONTENT);
                if (i < list.size() - 1) clp.setMarginEnd(dp(12));
                cardsRow.addView(card, clp);
            }
            hScroll.addView(cardsRow);
            homeBody.addView(hScroll);
        }
    }

    private View makeRandomGridTile(final List<VelvetBridgeModels.MediaItem> pool) {
        LinearLayout tile = new LinearLayout(getContext());
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setGravity(Gravity.CENTER);
        tile.setBackground(new RippleDrawable(
                ColorStateList.valueOf(YTM_RIPPLE),
                roundedShape(YTM_SURFACE, YTM_BORDER, 8),
                roundedShape(Color.WHITE, Color.TRANSPARENT, 8)));
        tile.setOnClickListener(v -> {
            if (!pool.isEmpty()) {
                VelvetBridgeModels.MediaItem pick = pool.get(random.nextInt(pool.size()));
                playTrack(pick);
            }
        });

        LinearLayout dots = new LinearLayout(getContext());
        dots.setOrientation(LinearLayout.HORIZONTAL);
        dots.setGravity(Gravity.CENTER);
        for (int i = 0; i < 3; i++) {
            View d = new View(getContext());
            d.setBackground(roundedShape(YTM_TEXT, Color.TRANSPARENT, 999));
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dp(6), dp(6));
            if (i < 2) dlp.setMarginEnd(dp(5));
            dots.addView(d, dlp);
        }
        tile.addView(dots);

        TextView lbl = makeText(11.5f, YTM_TEXT, true);
        lbl.setText(R.string.bridge_ytm_random_tile);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(8);
        tile.addView(lbl, lp);
        return tile;
    }

    private View makeHomeGridTile(final VelvetBridgeModels.MediaItem item, int size) {
        FrameLayout tile = new FrameLayout(getContext());
        boolean active = isCurrentTrack(item);
        tile.setBackground(roundedShape(YTM_SURFACE, active ? YTM_TEXT : Color.TRANSPARENT, 8));
        tile.setClipToOutline(true);
        tile.setOnClickListener(v -> {
            if (item.isContainer()) openContainer(item);
            else playTrack(item);
        });
        tile.setOnLongClickListener(v -> {
            if (!item.isContainer()) {
                showContextMenu(item);
                return true;
            }
            return false;
        });

        ImageView img = new ImageView(getContext());
        img.setScaleType(ImageView.ScaleType.CENTER_CROP);
        tile.addView(img, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        loadImageInto(img, item.thumbnailUrl, R.drawable.ic_velvet_app_ytmusic, 18, false);

        // Bottom dark scrim for legible white title
        View scrim = new View(getContext());
        GradientDrawable grad = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x00000000, 0xCC000000});
        scrim.setBackground(grad);
        tile.addView(scrim, new LayoutParams(LayoutParams.MATCH_PARENT, Math.round(size * 0.45f), Gravity.BOTTOM));

        LinearLayout bottomRow = new LinearLayout(getContext());
        bottomRow.setOrientation(LinearLayout.HORIZONTAL);
        bottomRow.setGravity(Gravity.CENTER_VERTICAL);
        bottomRow.setPadding(dp(7), dp(4), dp(6), dp(6));

        TextView label = makeText(11.5f, YTM_TEXT, true);
        label.setText(item.title);
        label.setMaxLines(1);
        label.setEllipsize(TextUtils.TruncateAt.END);
        bottomRow.addView(label, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));

        if (item.isContainer()) {
            ImageView chev = new ImageView(getContext());
            chev.setImageResource(R.drawable.ic_velvet_chevron_right);
            chev.setColorFilter(YTM_TEXT);
            bottomRow.addView(chev, new LinearLayout.LayoutParams(dp(14), dp(14)));
        }
        tile.addView(bottomRow, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));
        return tile;
    }

    private View makeSquareShelfCard(final VelvetBridgeModels.MediaItem item, int cardW) {
        LinearLayout card = new LinearLayout(getContext());
        card.setOrientation(LinearLayout.VERTICAL);
        card.setOnClickListener(v -> {
            if (item.isContainer()) openContainer(item);
            else playTrack(item);
        });
        card.setOnLongClickListener(v -> {
            if (!item.isContainer()) {
                showContextMenu(item);
                return true;
            }
            return false;
        });

        ImageView img = new ImageView(getContext());
        img.setScaleType(ImageView.ScaleType.CENTER_CROP);
        img.setBackground(roundedShape(YTM_SURFACE, Color.TRANSPARENT, 8));
        img.setClipToOutline(true);
        card.addView(img, new LinearLayout.LayoutParams(cardW, cardW));
        loadImageInto(img, item.thumbnailUrl, R.drawable.ic_velvet_app_ytmusic, 28, "artist".equalsIgnoreCase(item.kind));

        TextView title = makeText(13.5f, YTM_TEXT, true);
        title.setText(item.title);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        tlp.topMargin = dp(6);
        card.addView(title, tlp);

        if (!item.subtitle.isEmpty()) {
            TextView sub = makeText(11.5f, YTM_TEXT_SEC, false);
            sub.setText(item.subtitle);
            sub.setMaxLines(1);
            sub.setEllipsize(TextUtils.TruncateAt.END);
            card.addView(sub, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        }
        return card;
    }

    private void renderSearchResults() {
        searchList.removeAllViews();
        if (searchItems.isEmpty()) {
            TextView tv = makeText(13f, YTM_TEXT_SEC, false);
            tv.setText(lastSearchQuery.isEmpty() ? R.string.bridge_ytm_search_hint : R.string.bridge_empty_items);
            tv.setGravity(Gravity.CENTER);
            tv.setPadding(dp(16), dp(36), dp(16), dp(36));
            searchList.addView(tv);
            return;
        }
        for (VelvetBridgeModels.MediaItem item : searchItems) {
            if (item.isContainer()) searchList.addView(makeContainerRow(item));
            else searchList.addView(makeTrackRow(item, -1, true, false));
        }
    }

    private void renderLibraryList() {
        libraryList.removeAllViews();
        List<VelvetBridgeModels.MediaItem> filtered = new ArrayList<>();
        for (VelvetBridgeModels.MediaItem it : libraryItems) {
            if ("all".equals(activeLibraryFilter) || activeLibraryFilter.equalsIgnoreCase(it.kind)) {
                filtered.add(it);
            }
        }
        if (filtered.isEmpty()) {
            TextView tv = makeText(13.5f, YTM_TEXT_SEC, false);
            tv.setText(R.string.bridge_empty_items);
            tv.setGravity(Gravity.CENTER);
            tv.setPadding(dp(16), dp(36), dp(16), dp(36));
            libraryList.addView(tv);
            return;
        }
        for (VelvetBridgeModels.MediaItem it : filtered) {
            if (it.isContainer()) libraryList.addView(makeContainerRow(it));
            else libraryList.addView(makeTrackRow(it, -1, true, false));
        }
    }

    private void renderHistoryList() {
        historyList.removeAllViews();
        if (historyItems.isEmpty()) {
            TextView tv = makeText(13.5f, YTM_TEXT_SEC, false);
            tv.setText(R.string.bridge_empty_items);
            tv.setGravity(Gravity.CENTER);
            tv.setPadding(dp(16), dp(36), dp(16), dp(36));
            historyList.addView(tv);
            return;
        }
        String lastGroup = null;
        for (VelvetBridgeModels.MediaItem it : historyItems) {
            String grp = (it.group != null && !it.group.isEmpty()) ? it.group : getContext().getString(R.string.bridge_ytm_history_title);
            if (!grp.equals(lastGroup)) {
                lastGroup = grp;
                TextView hdr = makeText(19f, YTM_TEXT, true);
                hdr.setText(grp);
                hdr.setPadding(0, dp(14), 0, dp(8));
                historyList.addView(hdr);
            }
            if (it.isContainer()) historyList.addView(makeContainerRow(it));
            else historyList.addView(makeTrackRow(it, -1, true, false));
        }
    }

    private void renderContainerDetail() {
        containerBody.removeAllViews();
        containerScroll.scrollTo(0, 0);
        containerStickyBar.setBackgroundColor(0x00030303);
        containerStickyTitle.setAlpha(0f);

        final VelvetBridgeModels.ContainerHeader hdr = currentContainer;
        final String titleStr = hdr != null ? hdr.title : "";
        containerStickyTitle.setText(titleStr);
        final boolean isAlbum = hdr != null && "album".equalsIgnoreCase(hdr.kind);

        // Hero cover with dark bottom gradient
        FrameLayout hero = new FrameLayout(getContext());
        int heroH = dp(isLandscapeViewport() ? 220 : 300);
        ImageView heroImg = new ImageView(getContext());
        heroImg.setScaleType(ImageView.ScaleType.CENTER_CROP);
        hero.addView(heroImg, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        loadImageInto(heroImg, hdr != null ? hdr.thumbnailUrl : null, R.drawable.ic_velvet_app_ytmusic, 56, false);

        View heroGrad = new View(getContext());
        heroGrad.setBackground(new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x44030303, 0x22030303, 0xEE030303, 0xFF030303}));
        hero.addView(heroGrad, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        LinearLayout heroText = new LinearLayout(getContext());
        heroText.setOrientation(LinearLayout.VERTICAL);
        heroText.setGravity(Gravity.CENTER_HORIZONTAL);
        heroText.setPadding(dp(20), 0, dp(20), dp(14));
        TextView heroTitle = makeText(24f, YTM_TEXT, true);
        heroTitle.setText(titleStr);
        heroTitle.setGravity(Gravity.CENTER);
        heroTitle.setMaxLines(2);
        heroText.addView(heroTitle);
        if (hdr != null && !hdr.subtitle.isEmpty()) {
            TextView heroSub = makeText(13f, YTM_TEXT_SEC, false);
            heroSub.setText(hdr.subtitle);
            heroSub.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams hsLp = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
            hsLp.topMargin = dp(4);
            heroText.addView(heroSub, hsLp);
        }
        hero.addView(heroText, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));
        containerBody.addView(hero, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, heroH));

        // Action row: STRICTLY 2 buttons (Save + Play)
        LinearLayout actions = new LinearLayout(getContext());
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.CENTER_VERTICAL);
        actions.setPadding(dp(18), dp(6), dp(18), dp(14));

        final boolean[] isSaved = {hdr != null && hdr.saved};
        final ImageButton saveBtn = makeIconButton(
                isSaved[0] ? R.drawable.ic_velvet_bookmark_filled : R.drawable.ic_velvet_library,
                R.string.bridge_ytm_save, YTM_TEXT);
        saveBtn.setBackground(new RippleDrawable(
                ColorStateList.valueOf(YTM_RIPPLE),
                roundedShape(YTM_SURFACE, YTM_BORDER, 999),
                roundedShape(Color.WHITE, Color.TRANSPARENT, 999)));
        saveBtn.setOnClickListener(v -> {
            isSaved[0] = !isSaved[0];
            saveBtn.setImageResource(isSaved[0] ? R.drawable.ic_velvet_bookmark_filled : R.drawable.ic_velvet_library);
            String pid = (hdr != null && hdr.savePlaylistId != null && !hdr.savePlaylistId.isEmpty())
                    ? hdr.savePlaylistId : (hdr != null ? hdr.id : "");
            host.onCommand("save_container", (isSaved[0] ? "save|" : "unsave|") + pid);
        });
        actions.addView(saveBtn, new LinearLayout.LayoutParams(dp(48), dp(48)));

        View spacer = new View(getContext());
        actions.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));

        ImageButton playBtn = makeIconButton(R.drawable.ic_velvet_play, R.string.bridge_cd_play, YTM_BG);
        playBtn.setPadding(dp(14), dp(14), dp(14), dp(14));
        playBtn.setBackground(new RippleDrawable(
                ColorStateList.valueOf(0x33000000),
                roundedShape(YTM_TEXT, Color.TRANSPARENT, 999),
                roundedShape(Color.WHITE, Color.TRANSPARENT, 999)));
        playBtn.setOnClickListener(v -> {
            if (hdr != null && hdr.playAllUri != null && !hdr.playAllUri.isEmpty()) {
                host.onPlayItem(new VelvetBridgeModels.MediaItem(hdr.id, hdr.title, hdr.subtitle, "", hdr.thumbnailUrl, hdr.playAllUri, "track"));
                openPlayer();
            } else if (!currentContainerItems.isEmpty()) {
                playTrack(currentContainerItems.get(0));
            }
        });
        actions.addView(playBtn, new LinearLayout.LayoutParams(dp(56), dp(56)));
        containerBody.addView(actions);

        // Track list (numbered for albums; cover thumbnails for mixtapes/playlists)
        LinearLayout tracksWrap = new LinearLayout(getContext());
        tracksWrap.setOrientation(LinearLayout.VERTICAL);
        tracksWrap.setPadding(dp(14), 0, dp(10), 0);
        renderTrackListInto(tracksWrap, currentContainerItems, isAlbum);
        containerBody.addView(tracksWrap);
    }

    private void renderArtistDetail() {
        artistBody.removeAllViews();
        artistScroll.scrollTo(0, 0);
        artistStickyBar.setBackgroundColor(0x00030303);
        artistStickyTitle.setAlpha(0f);

        final VelvetBridgeModels.ContainerHeader hdr = currentArtistHeader;
        final String artistName = hdr != null ? hdr.title : "";
        artistStickyTitle.setText(artistName);

        // Hero photo with dark bottom gradient
        FrameLayout hero = new FrameLayout(getContext());
        int heroH = dp(isLandscapeViewport() ? 220 : 300);
        ImageView heroImg = new ImageView(getContext());
        heroImg.setScaleType(ImageView.ScaleType.CENTER_CROP);
        hero.addView(heroImg, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        loadImageInto(heroImg, hdr != null ? hdr.thumbnailUrl : null, R.drawable.ic_velvet_person, 56, false);

        View heroGrad = new View(getContext());
        heroGrad.setBackground(new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x44030303, 0x11030303, 0xDD030303, 0xFF030303}));
        hero.addView(heroGrad, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        LinearLayout heroInfo = new LinearLayout(getContext());
        heroInfo.setOrientation(LinearLayout.VERTICAL);
        heroInfo.setPadding(dp(16), 0, dp(16), dp(12));
        TextView nameTv = makeText(30f, YTM_TEXT, true);
        nameTv.setText(artistName);
        nameTv.setMaxLines(2);
        heroInfo.addView(nameTv);
        if (hdr != null && !hdr.subtitle.isEmpty()) {
            TextView subTv = makeText(13f, YTM_TEXT_SEC, false);
            subTv.setText(hdr.subtitle);
            heroInfo.addView(subTv);
        }
        hero.addView(heroInfo, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));
        artistBody.addView(hero, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, heroH));

        // Action row: STRICTLY 2 buttons (Subscribe + Play)
        LinearLayout actions = new LinearLayout(getContext());
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.CENTER_VERTICAL);
        actions.setPadding(dp(16), dp(6), dp(16), dp(16));

        final boolean[] isSub = {hdr != null && hdr.subscribed};
        final TextView subBtn = makeText(13.5f, isSub[0] ? YTM_TEXT : YTM_BG, true);
        subBtn.setText(isSub[0] ? R.string.bridge_yt_subscribed : R.string.bridge_yt_subscribe);
        subBtn.setPadding(dp(18), dp(10), dp(18), dp(10));
        subBtn.setBackground(roundedShape(isSub[0] ? YTM_SURFACE : YTM_TEXT, isSub[0] ? YTM_BORDER : Color.TRANSPARENT, 999));
        subBtn.setOnClickListener(v -> {
            isSub[0] = !isSub[0];
            subBtn.setText(isSub[0] ? R.string.bridge_yt_subscribed : R.string.bridge_yt_subscribe);
            subBtn.setTextColor(isSub[0] ? YTM_TEXT : YTM_BG);
            subBtn.setBackground(roundedShape(isSub[0] ? YTM_SURFACE : YTM_TEXT, isSub[0] ? YTM_BORDER : Color.TRANSPARENT, 999));
            if (hdr != null && !hdr.id.isEmpty()) {
                host.onCommand("subscribe_artist", (isSub[0] ? "subscribe|" : "unsubscribe|") + hdr.id);
            }
        });
        actions.addView(subBtn);

        View spacer = new View(getContext());
        actions.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));

        ImageButton playBtn = makeIconButton(R.drawable.ic_velvet_play, R.string.bridge_cd_play, YTM_BG);
        playBtn.setPadding(dp(14), dp(14), dp(14), dp(14));
        playBtn.setBackground(roundedShape(YTM_TEXT, Color.TRANSPARENT, 999));
        playBtn.setOnClickListener(v -> {
            List<VelvetBridgeModels.MediaItem> top = filterItemsByGroup(currentArtistItems, "top_songs");
            if (!top.isEmpty()) playTrack(top.get(0));
            else if (hdr != null && hdr.playAllUri != null && !hdr.playAllUri.isEmpty()) {
                host.onPlayItem(new VelvetBridgeModels.MediaItem(hdr.id, hdr.title, "", "", hdr.thumbnailUrl, hdr.playAllUri, "track"));
                openPlayer();
            }
        });
        actions.addView(playBtn, new LinearLayout.LayoutParams(dp(54), dp(54)));
        artistBody.addView(actions);

        // Top Songs clickable section header -> opens ARTIST_TOP_SONGS
        List<VelvetBridgeModels.MediaItem> topSongs = filterItemsByGroup(currentArtistItems, "top_songs");
        if (!topSongs.isEmpty()) {
            LinearLayout tsHdr = new LinearLayout(getContext());
            tsHdr.setOrientation(LinearLayout.HORIZONTAL);
            tsHdr.setGravity(Gravity.CENTER_VERTICAL);
            tsHdr.setPadding(dp(16), dp(8), dp(12), dp(8));
            tsHdr.setOnClickListener(v -> openArtistTopSongs());

            TextView tsTitle = makeText(20f, YTM_TEXT, true);
            tsTitle.setText(R.string.bridge_ytm_top_songs);
            tsHdr.addView(tsTitle, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));

            TextView playAllPill = makeOutlinedPill(getContext().getString(R.string.bridge_ytm_play_all));
            playAllPill.setOnClickListener(v -> playTrack(topSongs.get(0)));
            tsHdr.addView(playAllPill);

            ImageView tsChev = new ImageView(getContext());
            tsChev.setImageResource(R.drawable.ic_velvet_chevron_right);
            tsChev.setColorFilter(YTM_TEXT_SEC);
            LinearLayout.LayoutParams tcLp = new LinearLayout.LayoutParams(dp(22), dp(22));
            tcLp.setMarginStart(dp(6));
            tsHdr.addView(tsChev, tcLp);
            artistBody.addView(tsHdr);

            LinearLayout tsWrap = new LinearLayout(getContext());
            tsWrap.setOrientation(LinearLayout.VERTICAL);
            tsWrap.setPadding(dp(14), 0, dp(10), dp(12));
            int limit = Math.min(5, topSongs.size());
            for (int i = 0; i < limit; i++) {
                tsWrap.addView(makeTrackRow(topSongs.get(i), -1, true, false));
            }
            artistBody.addView(tsWrap);
        }

        // Albums clickable section header -> opens ARTIST_ALBUMS
        List<VelvetBridgeModels.MediaItem> albums = filterItemsByGroup(currentArtistItems, "albums");
        if (albums.isEmpty()) albums = filterItemsByGroup(currentArtistItems, "singles");
        if (!albums.isEmpty()) {
            LinearLayout albHdr = new LinearLayout(getContext());
            albHdr.setOrientation(LinearLayout.HORIZONTAL);
            albHdr.setGravity(Gravity.CENTER_VERTICAL);
            albHdr.setPadding(dp(16), dp(10), dp(12), dp(10));
            albHdr.setOnClickListener(v -> openArtistAlbums(false));

            TextView albTitle = makeText(20f, YTM_TEXT, true);
            albTitle.setText(R.string.bridge_ytm_albums);
            albHdr.addView(albTitle, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));

            ImageView albChev = new ImageView(getContext());
            albChev.setImageResource(R.drawable.ic_velvet_chevron_right);
            albChev.setColorFilter(YTM_TEXT_SEC);
            albHdr.addView(albChev, new LinearLayout.LayoutParams(dp(22), dp(22)));
            artistBody.addView(albHdr);

            HorizontalScrollView hScroll = new HorizontalScrollView(getContext());
            hScroll.setHorizontalScrollBarEnabled(false);
            hScroll.setPadding(dp(16), 0, dp(16), dp(16));
            hScroll.setClipToPadding(false);
            LinearLayout albRow = new LinearLayout(getContext());
            albRow.setOrientation(LinearLayout.HORIZONTAL);
            int cardW = dp(152);
            for (int i = 0; i < albums.size(); i++) {
                View card = makeSquareShelfCard(albums.get(i), cardW);
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(cardW, LayoutParams.WRAP_CONTENT);
                if (i < albums.size() - 1) clp.setMarginEnd(dp(12));
                albRow.addView(card, clp);
            }
            hScroll.addView(albRow);
            artistBody.addView(hScroll);
        }
    }

    private void renderArtistAlbumsGrid(List<VelvetBridgeModels.MediaItem> items) {
        artistAlbumsGridContainer.removeAllViews();
        if (items == null || items.isEmpty()) {
            TextView tv = makeText(13.5f, YTM_TEXT_SEC, false);
            tv.setText(R.string.bridge_empty_items);
            tv.setGravity(Gravity.CENTER);
            tv.setPadding(dp(16), dp(36), dp(16), dp(36));
            artistAlbumsGridContainer.addView(tv);
            return;
        }
        int cols = isLandscapeViewport() ? 4 : 2;
        int gap = dp(12);
        int availW = Math.max(dp(260), getEffectiveWidth() - dp(28));
        int cardW = Math.max(dp(100), (availW - gap * (cols - 1)) / cols);

        LinearLayout row = null;
        for (int i = 0; i < items.size(); i++) {
            if (i % cols == 0) {
                row = new LinearLayout(getContext());
                row.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
                if (i > 0) rlp.topMargin = dp(16);
                artistAlbumsGridContainer.addView(row, rlp);
            }
            View card = makeSquareShelfCard(items.get(i), cardW);
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(cardW, LayoutParams.WRAP_CONTENT);
            if (i % cols < cols - 1) clp.setMarginEnd(gap);
            row.addView(card, clp);
        }
    }

    private void renderTrackListInto(LinearLayout parent, List<VelvetBridgeModels.MediaItem> items, boolean numbered) {
        parent.removeAllViews();
        if (items == null || items.isEmpty()) {
            TextView tv = makeText(13f, YTM_TEXT_SEC, false);
            tv.setText(R.string.bridge_empty_items);
            tv.setPadding(dp(8), dp(20), dp(8), dp(20));
            parent.addView(tv);
            return;
        }
        for (int i = 0; i < items.size(); i++) {
            parent.addView(makeTrackRow(items.get(i), numbered ? (i + 1) : -1, true, false));
        }
    }

    private View makeTrackRow(final VelvetBridgeModels.MediaItem item, int trackNum, boolean showMoreBtn, boolean highlightActive) {
        boolean active = highlightActive || isCurrentTrack(item);
        LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(4), dp(7), dp(2), dp(7));
        row.setBackground(new RippleDrawable(
                ColorStateList.valueOf(YTM_RIPPLE),
                active ? roundedShape(YTM_ACTIVE_ROW, Color.TRANSPARENT, 8) : null,
                roundedShape(Color.WHITE, Color.TRANSPARENT, 8)));
        row.setOnClickListener(v -> playTrack(item));
        row.setOnLongClickListener(v -> {
            showContextMenu(item);
            return true;
        });

        if (trackNum > 0) {
            TextView num = makeText(13.5f, active ? YTM_TEXT : YTM_TEXT_SEC, active);
            num.setText(String.valueOf(trackNum));
            num.setGravity(Gravity.CENTER);
            row.addView(num, new LinearLayout.LayoutParams(dp(34), LayoutParams.WRAP_CONTENT));
        } else {
            FrameLayout thumbBox = new FrameLayout(getContext());
            ImageView thumb = new ImageView(getContext());
            thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
            thumb.setBackground(roundedShape(YTM_SURFACE, Color.TRANSPARENT, 6));
            thumb.setClipToOutline(true);
            thumbBox.addView(thumb, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
            loadImageInto(thumb, item.thumbnailUrl, R.drawable.ic_velvet_app_ytmusic, 10, false);

            if (active) {
                View eqScrim = new View(getContext());
                eqScrim.setBackground(roundedShape(0x99000000, Color.TRANSPARENT, 6));
                thumbBox.addView(eqScrim, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
                ImageView eq = new ImageView(getContext());
                eq.setImageResource(R.drawable.ic_velvet_equalizer);
                eq.setColorFilter(YTM_TEXT);
                thumbBox.addView(eq, new LayoutParams(dp(20), dp(20), Gravity.CENTER));
            }
            LinearLayout.LayoutParams tbLp = new LinearLayout.LayoutParams(dp(48), dp(48));
            tbLp.setMarginEnd(dp(12));
            row.addView(thumbBox, tbLp);
        }

        LinearLayout textCol = new LinearLayout(getContext());
        textCol.setOrientation(LinearLayout.VERTICAL);
        TextView title = makeText(14.5f, YTM_TEXT, true);
        title.setText(item.title);
        title.setMaxLines(1);
        title.setEllipsize(TextUtils.TruncateAt.END);
        textCol.addView(title);

        String sub = item.subtitle;
        if (!item.duration.isEmpty() && !sub.contains(item.duration)) {
            sub = sub.isEmpty() ? item.duration : sub + " · " + item.duration;
        }
        if (!sub.isEmpty()) {
            TextView subTv = makeText(12.5f, YTM_TEXT_SEC, false);
            subTv.setText(sub);
            subTv.setMaxLines(1);
            subTv.setEllipsize(TextUtils.TruncateAt.END);
            textCol.addView(subTv);
        }
        row.addView(textCol, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));

        if (showMoreBtn) {
            ImageButton more = makeIconButton(R.drawable.ic_velvet_more_vert, R.string.bridge_ytm_cd_options, YTM_TEXT_SEC);
            more.setPadding(dp(8), dp(8), dp(8), dp(8));
            more.setOnClickListener(v -> showContextMenu(item));
            row.addView(more, new LinearLayout.LayoutParams(dp(36), dp(36)));
        }
        return row;
    }

    private View makeContainerRow(final VelvetBridgeModels.MediaItem item) {
        LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(4), dp(8), dp(8), dp(8));
        row.setBackground(new RippleDrawable(
                ColorStateList.valueOf(YTM_RIPPLE),
                null,
                roundedShape(Color.WHITE, Color.TRANSPARENT, 8)));
        row.setOnClickListener(v -> openContainer(item));

        boolean isArtist = "artist".equalsIgnoreCase(item.kind);
        ImageView thumb = new ImageView(getContext());
        thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
        thumb.setBackground(roundedShape(YTM_SURFACE, Color.TRANSPARENT, isArtist ? 999 : 6));
        thumb.setClipToOutline(true);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(dp(50), dp(50));
        tp.setMarginEnd(dp(12));
        row.addView(thumb, tp);
        loadImageInto(thumb, item.thumbnailUrl, isArtist ? R.drawable.ic_velvet_person : R.drawable.ic_velvet_app_ytmusic, 12, isArtist);

        LinearLayout col = new LinearLayout(getContext());
        col.setOrientation(LinearLayout.VERTICAL);
        TextView title = makeText(14.5f, YTM_TEXT, true);
        title.setText(item.title);
        title.setMaxLines(1);
        title.setEllipsize(TextUtils.TruncateAt.END);
        col.addView(title);
        if (!item.subtitle.isEmpty()) {
            TextView sub = makeText(12.5f, YTM_TEXT_SEC, false);
            sub.setText(item.subtitle);
            sub.setMaxLines(1);
            sub.setEllipsize(TextUtils.TruncateAt.END);
            col.addView(sub);
        }
        row.addView(col, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        return row;
    }

    // ===== Player Layout & Queue with Drag-to-Reorder =====

    private void reparentPlayerViews(boolean landscape) {
        if (lastPlayerLandscape != null && lastPlayerLandscape == landscape) {
            return;
        }
        lastPlayerLandscape = landscape;

        detachFromParent(playerTopBar);
        detachFromParent(playerMediaBox);
        detachFromParent(playerLandscapeMediaSlot);
        detachFromParent(playerMetaBlock);
        detachFromParent(playerRatingRow);
        detachFromParent(playerSeekBlock);
        detachFromParent(playerTransportRow);
        detachFromParent(playerQueueHeaderBlock);
        detachFromParent(playerQueueContainer);
        detachFromParent(playerPortraitTop);
        detachFromParent(playerPortraitQueueScroll);
        detachFromParent(playerLandscapeQueueScroll);

        // Apply compact vs spacious typography & button sizing so controls ALWAYS fit on screen
        playerTitle.setTextSize(landscape ? 15f : 18.5f);
        playerArtist.setTextSize(landscape ? 12f : 13.5f);
        ViewGroup.LayoutParams playBtnLp = playerPlayPauseBtn.getLayoutParams();
        if (playBtnLp != null) {
            int sz = dp(landscape ? 44 : 56);
            playBtnLp.width = sz;
            playBtnLp.height = sz;
            playerPlayPauseBtn.setLayoutParams(playBtnLp);
            playerPlayPauseBtn.setPadding(dp(landscape ? 10 : 14), dp(landscape ? 10 : 14), dp(landscape ? 10 : 14), dp(landscape ? 10 : 14));
        }

        if (landscape) {
            playerPortraitRoot.setVisibility(GONE);
            playerLandscapeRoot.setVisibility(VISIBLE);
            playerLandscapeLeft.removeAllViews();
            playerLandscapeRight.removeAllViews();
            playerLandscapeMediaSlot.removeAllViews();

            playerLandscapeLeft.addView(playerTopBar, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(34)));

            playerLandscapeMediaSlot.addView(playerMediaBox, new FrameLayout.LayoutParams(dp(120), dp(120), Gravity.CENTER));
            LinearLayout.LayoutParams slotLp = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f);
            slotLp.topMargin = dp(2);
            slotLp.bottomMargin = dp(4);
            playerLandscapeLeft.addView(playerLandscapeMediaSlot, slotLp);

            playerLandscapeLeft.addView(playerMetaBlock, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

            LinearLayout.LayoutParams ratLp = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
            ratLp.topMargin = dp(4);
            playerLandscapeLeft.addView(playerRatingRow, ratLp);

            playerLandscapeLeft.addView(playerSeekBlock, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
            playerLandscapeLeft.addView(playerTransportRow, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(48)));

            playerLandscapeRight.addView(playerQueueHeaderBlock, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
            playerLandscapeQueueScroll.removeAllViews();
            playerLandscapeQueueScroll.addView(playerQueueContainer, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
            playerLandscapeRight.addView(playerLandscapeQueueScroll, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f));
            playerLandscapeMediaSlot.post(() -> fitMediaBoxInSlot(playerLandscapeMediaSlot.getWidth(), playerLandscapeMediaSlot.getHeight()));
        } else {
            playerLandscapeRoot.setVisibility(GONE);
            playerPortraitRoot.setVisibility(VISIBLE);
            playerPortraitRoot.removeAllViews();
            playerPortraitTop.removeAllViews();

            // Pinned top area: controls NEVER scroll away when scrolling the queue!
            playerPortraitTop.addView(playerTopBar, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(42)));
            LinearLayout.LayoutParams mbLp = new LinearLayout.LayoutParams(dp(190), dp(190));
            mbLp.topMargin = dp(6);
            mbLp.gravity = Gravity.CENTER_HORIZONTAL;
            playerPortraitTop.addView(playerMediaBox, mbLp);

            LinearLayout.LayoutParams metaLp = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
            metaLp.topMargin = dp(10);
            playerPortraitTop.addView(playerMetaBlock, metaLp);

            LinearLayout.LayoutParams ratLp = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
            ratLp.topMargin = dp(8);
            playerPortraitTop.addView(playerRatingRow, ratLp);

            LinearLayout.LayoutParams skLp = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
            skLp.topMargin = dp(4);
            playerPortraitTop.addView(playerSeekBlock, skLp);

            LinearLayout.LayoutParams trLp = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(60));
            trLp.topMargin = dp(2);
            playerPortraitTop.addView(playerTransportRow, trLp);
            attachSwipeDownToDismiss(playerPortraitTop);

            playerPortraitRoot.addView(playerPortraitTop, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

            LinearLayout.LayoutParams qhLp = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
            qhLp.leftMargin = dp(16);
            qhLp.rightMargin = dp(16);
            qhLp.topMargin = dp(6);
            playerPortraitRoot.addView(playerQueueHeaderBlock, qhLp);

            playerPortraitQueueScroll.removeAllViews();
            playerPortraitQueueScroll.setPadding(dp(16), 0, dp(16), dp(8));
            playerPortraitQueueScroll.setClipToPadding(false);
            playerPortraitQueueScroll.addView(playerQueueContainer, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
            playerPortraitRoot.addView(playerPortraitQueueScroll, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f));
        }
    }

    private void fitMediaBoxInSlot(int slotW, int slotH) {
        if (slotW <= 0 || slotH <= 0) return;
        if (!(playerMediaBox.getLayoutParams() instanceof FrameLayout.LayoutParams)) return;
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) playerMediaBox.getLayoutParams();
        boolean videoMode = "video".equalsIgnoreCase(activeVideoMode);
        if (videoMode) {
            int wByH = Math.round(slotH * 16f / 9f);
            int targetW = Math.min(slotW, wByH);
            lp.width = Math.max(dp(80), targetW);
            lp.height = Math.max(dp(45), Math.round(lp.width * 9f / 16f));
        } else {
            int sq = Math.max(dp(56), Math.min(slotW, slotH));
            lp.width = sq;
            lp.height = sq;
        }
        lp.gravity = Gravity.CENTER;
        playerMediaBox.setLayoutParams(lp);
    }

    private void updatePlayerMediaSize(int w, int h, boolean landscape) {
        if (w <= 0 || h <= 0) return;
        boolean videoMode = "video".equalsIgnoreCase(activeVideoMode);
        if (landscape) {
            int slotW = playerLandscapeMediaSlot.getWidth();
            int slotH = playerLandscapeMediaSlot.getHeight();
            if (slotW > 0 && slotH > 0) {
                fitMediaBoxInSlot(slotW, slotH);
            } else {
                int estH = Math.max(dp(56), h - dp(215));
                int estW = Math.round(w * 0.48f);
                fitMediaBoxInSlot(estW, estH);
            }
            return;
        }
        if (!(playerMediaBox.getLayoutParams() instanceof LinearLayout.LayoutParams)) return;
        LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) playerMediaBox.getLayoutParams();
        int availW = Math.max(dp(180), w - dp(32));
        if (videoMode) {
            int maxVideoH = Math.max(dp(120), Math.round(h * 0.24f));
            int targetW = Math.min(availW, Math.round(maxVideoH * 16f / 9f));
            lp.width = targetW;
            lp.height = Math.round(targetW * 9f / 16f);
        } else {
            int sq = Math.max(dp(130), Math.min(availW, Math.round(h * 0.28f)));
            lp.width = sq;
            lp.height = sq;
        }
        playerMediaBox.setLayoutParams(lp);
    }

    private void removeQueueLoadingFooter() {
        for (int i = playerQueueContainer.getChildCount() - 1; i >= 0; i--) {
            View child = playerQueueContainer.getChildAt(i);
            if ("queue_loading_footer".equals(child.getTag())) {
                playerQueueContainer.removeViewAt(i);
            }
        }
    }

    private void attachQueueLoadMoreListener(final ScrollView scrollView) {
        scrollView.getViewTreeObserver().addOnScrollChangedListener(() -> {
            if (currentScreen != Screen.PLAYER || loadingMoreQueue || queueExhausted || queueItems.isEmpty()) {
                return;
            }
            View child = scrollView.getChildAt(0);
            if (child == null) return;
            int remaining = child.getBottom() - (scrollView.getScrollY() + scrollView.getHeight());
            long now = System.currentTimeMillis();
            if (remaining <= dp(180) && now - lastQueueLoadMoreMs >= 1500L && (hasMoreQueue || queueItems.size() >= 15)) {
                loadingMoreQueue = true;
                prevQueueCountBeforeLoadMore = queueItems.size();
                lastQueueLoadMoreMs = now;
                removeQueueLoadingFooter();
                TextView footerLoading = makeText(12.5f, YTM_TEXT_SEC, false);
                footerLoading.setText(R.string.bridge_loading);
                footerLoading.setGravity(Gravity.CENTER);
                footerLoading.setPadding(dp(8), dp(12), dp(8), dp(14));
                footerLoading.setTag("queue_loading_footer");
                playerQueueContainer.addView(footerLoading, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
                handler.removeCallbacks(queueLoadMoreTimeoutRunnable);
                handler.postDelayed(queueLoadMoreTimeoutRunnable, 5000L);
                host.onBrowse("queue_more");
            }
        });
    }

    private void renderQueueList() {
        playerQueueContainer.removeAllViews();
        queueRowViews.clear();
        playerQueueSubtitle.setText(queueTitle.isEmpty()
                ? (currentMedia != null && !currentMedia.album.isEmpty() ? currentMedia.album : getContext().getString(R.string.bridge_ytm_up_next))
                : queueTitle);

        if (queueItems.isEmpty() && autoplayItems.isEmpty()) {
            TextView tv = makeText(13f, YTM_TEXT_SEC, false);
            tv.setText(R.string.bridge_empty_items);
            tv.setPadding(dp(4), dp(14), dp(4), dp(14));
            playerQueueContainer.addView(tv);
            return;
        }

        // Guarantee AT MOST ONE active indicator in the queue list!
        int activeIdx = -1;
        String curTitle = (currentMedia != null && currentMedia.title != null) ? currentMedia.title.trim() : "";
        String curArtist = (currentMedia != null && currentMedia.artist != null) ? currentMedia.artist.trim().toLowerCase(Locale.ROOT) : "";
        if (!curTitle.isEmpty() && !curArtist.isEmpty()) {
            for (int i = 0; i < queueItems.size(); i++) {
                VelvetBridgeModels.MediaItem it = queueItems.get(i);
                if (curTitle.equalsIgnoreCase(it.title) && it.subtitle != null
                        && (it.subtitle.toLowerCase(Locale.ROOT).contains(curArtist)
                        || curArtist.contains(it.subtitle.toLowerCase(Locale.ROOT)))) {
                    activeIdx = i;
                    break;
                }
            }
        }
        if (activeIdx < 0 && !curTitle.isEmpty()) {
            for (int i = 0; i < queueItems.size(); i++) {
                if (curTitle.equalsIgnoreCase(queueItems.get(i).title)) {
                    activeIdx = i;
                    break;
                }
            }
        }
        if (activeIdx < 0) {
            for (int i = queueItems.size() - 1; i >= 0; i--) {
                if ("current".equalsIgnoreCase(queueItems.get(i).group)) {
                    activeIdx = i;
                    break;
                }
            }
        }

        for (int i = 0; i < queueItems.size(); i++) {
            final VelvetBridgeModels.MediaItem item = queueItems.get(i);
            final boolean isCurrent = (i == activeIdx);
            View row = makeQueueReorderRow(item, i, isCurrent);
            queueRowViews.add(row);
            playerQueueContainer.addView(row);
        }

        if (!autoplayItems.isEmpty()) {
            View div = new View(getContext());
            div.setBackgroundColor(YTM_BORDER);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, Math.max(1, dp(1)));
            dlp.topMargin = dp(12);
            dlp.bottomMargin = dp(10);
            playerQueueContainer.addView(div, dlp);

            TextView recTitle = makeText(12.5f, YTM_TEXT_SEC, true);
            recTitle.setText(R.string.bridge_ytm_recommendations);
            recTitle.setPadding(dp(4), 0, dp(4), dp(6));
            playerQueueContainer.addView(recTitle);

            for (VelvetBridgeModels.MediaItem rec : autoplayItems) {
                playerQueueContainer.addView(makeTrackRow(rec, -1, true, false));
            }
        }

        if (pendingQueueScrollY >= 0) {
            final int sy = pendingQueueScrollY;
            pendingQueueScrollY = -1;
            final ScrollView activeScroll = isLandscapeViewport() ? playerLandscapeQueueScroll : playerPortraitQueueScroll;
            activeScroll.post(() -> activeScroll.scrollTo(0, sy));
        }
    }

    private View makeQueueReorderRow(final VelvetBridgeModels.MediaItem item, final int index, boolean isCurrent) {
        final LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(6), dp(6), dp(2), dp(6));
        row.setBackground(new RippleDrawable(
                ColorStateList.valueOf(YTM_RIPPLE),
                isCurrent ? roundedShape(YTM_ACTIVE_ROW, Color.TRANSPARENT, 8) : null,
                roundedShape(Color.WHITE, Color.TRANSPARENT, 8)));
        row.setOnClickListener(v -> host.onPlayItem(item));
        row.setOnLongClickListener(v -> {
            showContextMenu(item);
            return true;
        });

        FrameLayout thumbBox = new FrameLayout(getContext());
        ImageView thumb = new ImageView(getContext());
        thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
        thumb.setBackground(roundedShape(YTM_SURFACE, Color.TRANSPARENT, 6));
        thumb.setClipToOutline(true);
        thumbBox.addView(thumb, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        loadImageInto(thumb, item.thumbnailUrl, R.drawable.ic_velvet_app_ytmusic, 10, false);
        if (isCurrent) {
            View eqScrim = new View(getContext());
            eqScrim.setBackground(roundedShape(0xAA000000, Color.TRANSPARENT, 6));
            thumbBox.addView(eqScrim, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
            ImageView eq = new ImageView(getContext());
            eq.setImageResource(R.drawable.ic_velvet_equalizer);
            eq.setColorFilter(YTM_TEXT);
            thumbBox.addView(eq, new LayoutParams(dp(20), dp(20), Gravity.CENTER));
        }
        LinearLayout.LayoutParams tbLp = new LinearLayout.LayoutParams(dp(44), dp(44));
        tbLp.setMarginEnd(dp(10));
        row.addView(thumbBox, tbLp);

        LinearLayout col = new LinearLayout(getContext());
        col.setOrientation(LinearLayout.VERTICAL);
        TextView title = makeText(14f, YTM_TEXT, true);
        title.setText(item.title);
        title.setMaxLines(1);
        title.setEllipsize(TextUtils.TruncateAt.END);
        col.addView(title);
        String sub = item.subtitle;
        if (!item.duration.isEmpty() && !sub.contains(item.duration)) {
            sub = sub.isEmpty() ? item.duration : sub + " · " + item.duration;
        }
        TextView subTv = makeText(12f, YTM_TEXT_SEC, false);
        subTv.setText(sub);
        subTv.setMaxLines(1);
        subTv.setEllipsize(TextUtils.TruncateAt.END);
        col.addView(subTv);
        row.addView(col, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));

        // 2-line drag handle '=' for interactive queue reorder
        ImageView handle = new ImageView(getContext());
        handle.setImageResource(R.drawable.ic_velvet_drag_handle);
        handle.setColorFilter(YTM_TEXT_SEC);
        handle.setPadding(dp(10), dp(12), dp(10), dp(12));
        handle.setContentDescription(getContext().getString(R.string.bridge_ytm_cd_reorder));
        handle.setOnTouchListener((v, ev) -> handleQueueDragTouch(row, index, ev));
        row.addView(handle, new LinearLayout.LayoutParams(dp(42), dp(44)));
        return row;
    }

    private boolean handleQueueDragTouch(View row, int idx, MotionEvent ev) {
        if (row == null || queueItems.isEmpty()) return false;
        ViewParent parent = row.getParent();
        ScrollView activeScroll = isLandscapeViewport() ? playerLandscapeQueueScroll : playerPortraitQueueScroll;
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                dragFromIdx = queueRowViews.indexOf(row);
                if (dragFromIdx < 0) dragFromIdx = Math.max(0, Math.min(queueItems.size() - 1, idx));
                dragCurrentIdx = dragFromIdx;
                dragStartRawY = ev.getRawY();
                dragRowHeightPx = Math.max(dp(52), row.getHeight());
                row.setElevation(dp(6));
                row.setBackgroundColor(YTM_SURFACE_HIGH);
                if (parent != null) parent.requestDisallowInterceptTouchEvent(true);
                if (activeScroll != null && activeScroll.getParent() != null) {
                    activeScroll.requestDisallowInterceptTouchEvent(true);
                }
                return true;

            case MotionEvent.ACTION_MOVE:
                if (dragFromIdx < 0 || dragFromIdx >= queueRowViews.size()) return false;
                float dy = ev.getRawY() - dragStartRawY;
                int steps = Math.round(dy / Math.max(1, dragRowHeightPx));
                int target = Math.max(0, Math.min(queueItems.size() - 1, dragFromIdx + steps));
                row.setTranslationY(dy);
                if (target != dragCurrentIdx) {
                    dragCurrentIdx = target;
                    for (int i = 0; i < queueRowViews.size(); i++) {
                        View other = queueRowViews.get(i);
                        if (other == null || other == row) continue;
                        float shift = 0f;
                        if (dragFromIdx < dragCurrentIdx && i > dragFromIdx && i <= dragCurrentIdx) {
                            shift = -dragRowHeightPx;
                        } else if (dragFromIdx > dragCurrentIdx && i >= dragCurrentIdx && i < dragFromIdx) {
                            shift = dragRowHeightPx;
                        }
                        other.animate().translationY(shift).setDuration(120).start();
                    }
                }
                return true;

            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (parent != null) parent.requestDisallowInterceptTouchEvent(false);
                if (activeScroll != null && activeScroll.getParent() != null) {
                    activeScroll.requestDisallowInterceptTouchEvent(false);
                }
                final int from = dragFromIdx;
                final int to = dragCurrentIdx;
                dragFromIdx = -1;
                dragCurrentIdx = -1;
                for (View v : queueRowViews) {
                    if (v != null) {
                        v.animate().cancel();
                        v.setTranslationY(0f);
                        v.setElevation(0f);
                    }
                }
                if (from >= 0 && to >= 0 && from != to
                        && from < queueItems.size() && to < queueItems.size()) {
                    VelvetBridgeModels.MediaItem moved = queueItems.remove(from);
                    queueItems.add(to, moved);
                    host.onCommand("reorder_queue", from + ":" + to);
                    handler.removeCallbacks(delayedQueueRefreshRunnable);
                    handler.postDelayed(delayedQueueRefreshRunnable, 850L);
                }
                // Defer rebuilding queue views so we never remove the view currently dispatching onTouch!
                post(() -> {
                    if (currentScreen == Screen.PLAYER) {
                        renderQueueList();
                    }
                });
                return true;
            default:
                return false;
        }
    }

    private void attachSwipeDownToDismiss(View view) {
        view.setOnTouchListener((v, ev) -> {
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    swipeDownStartY = ev.getRawY();
                    swipeDownStartX = ev.getRawX();
                    swipingDown = false;
                    return false;
                case MotionEvent.ACTION_MOVE:
                    float dy = ev.getRawY() - swipeDownStartY;
                    float dx = Math.abs(ev.getRawX() - swipeDownStartX);
                    if (!swipingDown && dy > dp(24) && dy > dx * 1.4f) {
                        swipingDown = true;
                        playerRoot.setTranslationY(dy * 0.6f);
                        return true;
                    }
                    if (swipingDown && dy > 0) {
                        playerRoot.setTranslationY(dy * 0.7f);
                        return true;
                    }
                    return false;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (swipingDown) {
                        float dyUp = ev.getRawY() - swipeDownStartY;
                        swipingDown = false;
                        playerRoot.animate().translationY(0f).setDuration(160).start();
                        if (dyUp > dp(90)) {
                            closePlayer();
                        }
                        return true;
                    }
                    return false;
                default:
                    return false;
            }
        });
    }

    // ===== Context Menu Bottom Sheet (strictly 3 options) =====

    private void showContextMenu(VelvetBridgeModels.MediaItem item) {
        if (item == null || item.isContainer()) return;
        ctxTargetItem = item;
        ctxTitle.setText(item.title);
        ctxSubtitle.setText(item.subtitle);
        ctxSubtitle.setVisibility(item.subtitle.isEmpty() ? GONE : VISIBLE);
        loadImageInto(ctxThumb, item.thumbnailUrl, R.drawable.ic_velvet_app_ytmusic, 10, false);
        contextSheetScrim.setVisibility(VISIBLE);
        contextSheetCard.setTranslationY(dp(220));
        contextSheetCard.animate().translationY(0f).setDuration(180).start();
    }

    private void hideContextMenu() {
        contextSheetScrim.setVisibility(GONE);
        ctxTargetItem = null;
    }

    private View makeContextRow(int iconRes, int labelRes, Runnable action) {
        LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(4), dp(14), dp(4), dp(14));
        row.setBackground(new RippleDrawable(
                ColorStateList.valueOf(YTM_RIPPLE),
                null,
                roundedShape(Color.WHITE, Color.TRANSPARENT, 10)));
        row.setOnClickListener(v -> action.run());

        ImageView icon = new ImageView(getContext());
        icon.setImageResource(iconRes);
        icon.setColorFilter(YTM_TEXT);
        row.addView(icon, new LinearLayout.LayoutParams(dp(24), dp(24)));

        TextView tv = makeText(15.5f, YTM_TEXT, false);
        tv.setText(labelRes);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        tlp.setMarginStart(dp(16));
        row.addView(tv, tlp);
        return row;
    }

    // ===== Helpers =====

    private void playTrack(VelvetBridgeModels.MediaItem item) {
        if (item == null) return;
        queueExhausted = false;
        loadingMoreQueue = false;
        queueShortRetryCount = 0;
        host.onPlayItem(item);
        handler.removeCallbacks(delayedQueueRefreshRunnable);
        if (currentScreen == Screen.PLAYER) {
            handler.postDelayed(delayedQueueRefreshRunnable, 900L);
        } else {
            openPlayer();
        }
    }

    private void switchVideoMode(String mode) {
        activeVideoMode = mode;
        if (!"video".equalsIgnoreCase(mode)) {
            playerVideoView.setVisibility(GONE);
            playerArtworkView.setVisibility(VISIBLE);
        }
        updateModeToggleUi();
        updatePlayerMediaSize(getEffectiveWidth(), getEffectiveHeight(), isLandscapeViewport());
        host.onCommand("set_video_mode", mode);
        syncVideoSubscription();
    }

    private void updateModeToggleUi() {
        boolean isVideo = "video".equalsIgnoreCase(activeVideoMode);
        modeMusicBtn.setTextColor(!isVideo ? YTM_TEXT : YTM_TEXT_SEC);
        modeMusicBtn.setBackground(!isVideo ? roundedShape(YTM_SURFACE_HIGH, Color.TRANSPARENT, 999) : null);
        modeVideoBtn.setTextColor(isVideo ? YTM_TEXT : YTM_TEXT_SEC);
        modeVideoBtn.setBackground(isVideo ? roundedShape(YTM_SURFACE_HIGH, Color.TRANSPARENT, 999) : null);
        if (!isVideo) {
            playerVideoView.setVisibility(GONE);
        }
    }

    private void syncVideoSubscription() {
        boolean wants = getVisibility() == VISIBLE
                && currentScreen == Screen.PLAYER
                && "video".equalsIgnoreCase(activeVideoMode);
        if (wants && !videoSubscribed) {
            videoSubscribed = true;
            host.onVideoSubscriptionNeeded(true, expanded ? 720 : 540, expanded ? 15 : 12);
        } else if (!wants && videoSubscribed) {
            videoSubscribed = false;
            host.onVideoSubscriptionNeeded(false, 0, 0);
        }
    }

    private void submitSearch() {
        String raw = getSearchInputText();
        if (raw.isEmpty()) return;
        lastSearchQuery = raw;
        hideKeyboard();
        showSimpleLoading(searchList);
        String prefix = SEARCH_FILTER_PREFIXES[activeSearchFilterIdx];
        host.onSearch(prefix + raw);
    }

    private String getSearchInputText() {
        return searchEditText.getText() != null ? searchEditText.getText().toString().trim() : "";
    }

    private void hideKeyboard() {
        searchEditText.clearFocus();
        InputMethodManager imm = (InputMethodManager) getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(searchEditText.getWindowToken(), 0);
    }

    private void updateProgressUi() {
        if (currentMedia == null) return;
        long est = currentMedia.estimatePositionMs(System.currentTimeMillis());
        long dur = currentMedia.durationMs;
        playerElapsedText.setText(formatTime(est));
        playerDurationText.setText(formatTime(dur));
        if (dur > 0L) {
            int permille = (int) Math.min(1000L, Math.round((est * 1000.0) / dur));
            playerSeekBar.setProgress(permille);
            int barW = miniPlayerBar.getWidth();
            if (barW > 0) {
                ViewGroup.LayoutParams mlp = miniProgressFill.getLayoutParams();
                mlp.width = Math.round(barW * (permille / 1000f));
                miniProgressFill.setLayoutParams(mlp);
            }
        } else {
            playerSeekBar.setProgress(0);
        }
    }

    private void startTickingIfNeeded() {
        handler.removeCallbacks(tickRunnable);
        if (getVisibility() == VISIBLE && currentMedia != null && currentMedia.isPlaying()) {
            handler.postDelayed(tickRunnable, 500L);
        }
    }

    private void updateFooterStyles() {
        boolean isHome = currentScreen == Screen.HOME;
        boolean isSearch = currentScreen == Screen.SEARCH;
        boolean isLib = currentScreen == Screen.LIBRARY || currentScreen == Screen.HISTORY;
        footerHomeIcon.setColorFilter(isHome ? YTM_TEXT : YTM_TEXT_SEC);
        footerHomeLabel.setTextColor(isHome ? YTM_TEXT : YTM_TEXT_SEC);
        footerSearchIcon.setColorFilter(isSearch ? YTM_TEXT : YTM_TEXT_SEC);
        footerSearchLabel.setTextColor(isSearch ? YTM_TEXT : YTM_TEXT_SEC);
        footerLibraryIcon.setImageResource(isLib ? R.drawable.ic_velvet_bookmark_filled : R.drawable.ic_velvet_library);
        footerLibraryIcon.setColorFilter(isLib ? YTM_TEXT : YTM_TEXT_SEC);
        footerLibraryLabel.setTextColor(isLib ? YTM_TEXT : YTM_TEXT_SEC);
    }

    private void updateSearchChipStyles() {
        for (int i = 0; i < searchFilterChips.length; i++) {
            boolean sel = i == activeSearchFilterIdx;
            searchFilterChips[i].setTextColor(sel ? YTM_BG : YTM_TEXT);
            searchFilterChips[i].setBackground(roundedShape(sel ? YTM_TEXT : YTM_SURFACE, Color.TRANSPARENT, 8));
        }
    }

    private void updateLibraryChipStyles() {
        for (int i = 0; i < LIBRARY_FILTERS.length; i++) {
            boolean sel = LIBRARY_FILTERS[i].equals(activeLibraryFilter);
            libraryFilterChips[i].setTextColor(sel ? YTM_BG : YTM_TEXT);
            libraryFilterChips[i].setBackground(roundedShape(sel ? YTM_TEXT : YTM_SURFACE, Color.TRANSPARENT, 8));
        }
    }

    private void updateArtistAlbumsTabStyles() {
        artistAlbumsTabBtn.setTextColor(!artistAlbumsShowingSingles ? YTM_BG : YTM_TEXT);
        artistAlbumsTabBtn.setBackground(roundedShape(!artistAlbumsShowingSingles ? YTM_TEXT : YTM_SURFACE, Color.TRANSPARENT, 8));
        artistSinglesTabBtn.setTextColor(artistAlbumsShowingSingles ? YTM_BG : YTM_TEXT);
        artistSinglesTabBtn.setBackground(roundedShape(artistAlbumsShowingSingles ? YTM_TEXT : YTM_SURFACE, Color.TRANSPARENT, 8));
    }

    private boolean isCurrentTrack(VelvetBridgeModels.MediaItem item) {
        if (currentMedia == null || item == null) return false;
        if (currentMedia.title.isEmpty()) return false;
        return currentMedia.title.equalsIgnoreCase(item.title);
    }

    private boolean isLandscapeViewport() {
        int w = lastViewportW > 0 ? lastViewportW : getWidth();
        int h = lastViewportH > 0 ? lastViewportH : getHeight();
        return w > h;
    }

    private int getEffectiveWidth() {
        return lastViewportW > 0 ? lastViewportW : Math.max(dp(360), getWidth());
    }

    private int getEffectiveHeight() {
        return lastViewportH > 0 ? lastViewportH : Math.max(dp(640), getHeight());
    }

    private static List<VelvetBridgeModels.MediaItem> filterItemsByGroup(List<VelvetBridgeModels.MediaItem> all, String group) {
        List<VelvetBridgeModels.MediaItem> out = new ArrayList<>();
        if (all == null) return out;
        for (VelvetBridgeModels.MediaItem it : all) {
            if (group.equalsIgnoreCase(it.group)) out.add(it);
        }
        return out;
    }

    private static String extractVideoIdFromItem(VelvetBridgeModels.MediaItem item) {
        if (item == null) return "";
        if (item.uri != null && item.uri.contains("v=")) {
            String after = item.uri.substring(item.uri.indexOf("v=") + 2);
            int amp = after.indexOf('&');
            return amp >= 0 ? after.substring(0, amp) : after;
        }
        if (item.id.contains("|")) {
            return item.id.substring(item.id.indexOf('|') + 1);
        }
        return item.id;
    }

    private void showSimpleLoading(LinearLayout target) {
        target.removeAllViews();
        TextView tv = makeText(13.5f, YTM_TEXT_SEC, false);
        tv.setText(R.string.bridge_loading);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(16), dp(36), dp(16), dp(36));
        target.addView(tv, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
    }

    private void showGridLoading(LinearLayout target) {
        showSimpleLoading(target);
    }

    private LinearLayout makeSimpleBackBar(String title, Runnable onBack) {
        LinearLayout bar = new LinearLayout(getContext());
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(6), dp(6), dp(14), dp(6));
        ImageButton back = makeIconButton(R.drawable.ic_velvet_back, R.string.bridge_back, YTM_TEXT);
        back.setOnClickListener(v -> onBack.run());
        bar.addView(back, new LinearLayout.LayoutParams(dp(42), dp(42)));
        TextView tv = makeText(19f, YTM_TEXT, true);
        tv.setText(title);
        tv.setMaxLines(1);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        lp.setMarginStart(dp(6));
        bar.addView(tv, lp);
        return bar;
    }

    private LinearLayout makeFooterTab(int iconRes, int labelRes, ImageView iconOut, TextView labelOut, Runnable onClick) {
        LinearLayout tab = new LinearLayout(getContext());
        tab.setOrientation(LinearLayout.VERTICAL);
        tab.setGravity(Gravity.CENTER);
        tab.setBackground(new RippleDrawable(ColorStateList.valueOf(YTM_RIPPLE), null, null));
        tab.setOnClickListener(v -> onClick.run());
        iconOut.setImageResource(iconRes);
        iconOut.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        tab.addView(iconOut, new LinearLayout.LayoutParams(dp(23), dp(23)));
        labelOut.setText(labelRes);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        llp.topMargin = dp(2);
        tab.addView(labelOut, llp);
        return tab;
    }

    private void loadImageInto(ImageView view, String url, int fallbackRes, int fallbackPadDp, boolean circle) {
        if (url == null || url.isEmpty() || !url.startsWith("http")) {
            view.setTag(null);
            view.setImageResource(fallbackRes);
            int p = dp(fallbackPadDp);
            view.setPadding(p, p, p, p);
            return;
        }
        Bitmap cached = imageCache.get(url);
        if (cached != null) {
            view.setTag(url);
            view.setImageBitmap(cached);
            view.setPadding(0, 0, 0, 0);
            return;
        }
        view.setTag(url);
        view.setImageResource(fallbackRes);
        int p = dp(fallbackPadDp);
        view.setPadding(p, p, p, p);

        Request req = new Request.Builder().url(url).header("User-Agent", "Mozilla/5.0").build();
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
                            }
                        });
                    }
                }
            }
        });
    }

    private TextView makeChip(String text) {
        TextView tv = makeText(13f, YTM_TEXT, true);
        tv.setText(text);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(14), 0, dp(14), 0);
        tv.setBackground(roundedShape(YTM_SURFACE, Color.TRANSPARENT, 8));
        return tv;
    }

    private TextView makeOutlinedPill(String text) {
        TextView tv = makeText(12f, YTM_TEXT, true);
        tv.setText(text);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(12), dp(5), dp(12), dp(5));
        tv.setBackground(roundedShape(Color.TRANSPARENT, 0x55FFFFFF, 999));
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
        btn.setPadding(dp(8), dp(8), dp(8), dp(8));
        btn.setContentDescription(getContext().getString(cdRes));
        btn.setBackground(new RippleDrawable(
                ColorStateList.valueOf(YTM_RIPPLE),
                null,
                roundedShape(Color.WHITE, Color.TRANSPARENT, 999)));
        return btn;
    }

    private GradientDrawable roundedShape(int fill, int stroke, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(radiusDp));
        if (stroke != Color.TRANSPARENT) d.setStroke(Math.max(1, dp(1)), stroke);
        return d;
    }

    private GradientDrawable roundedTopShape(int fill, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        float r = dp(radiusDp);
        d.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        return d;
    }

    private static void detachFromParent(View v) {
        if (v != null && v.getParent() instanceof ViewGroup) {
            ((ViewGroup) v.getParent()).removeView(v);
        }
    }

    private int dp(int val) {
        return Math.round(val * getResources().getDisplayMetrics().density);
    }

    private static String formatTime(long ms) {
        long totalSec = Math.max(0L, ms / 1000L);
        long mins = totalSec / 60L;
        long secs = totalSec % 60L;
        return String.format(Locale.US, "%d:%02d", mins, secs);
    }
}
