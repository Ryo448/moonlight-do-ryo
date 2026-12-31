package com.limelight;


import com.limelight.binding.PlatformBinding;
import com.limelight.binding.audio.AndroidAudioRenderer;
import com.limelight.binding.audio.RemoteMicrophone;
import com.limelight.binding.audio.WebRtcMicDiagnostics;
import com.limelight.binding.input.ControllerHandler;
import com.limelight.binding.input.KeyboardTranslator;
import com.limelight.binding.input.capture.InputCaptureManager;
import com.limelight.binding.input.capture.InputCaptureProvider;
import com.limelight.binding.input.touch.AbsoluteTouchContext;
import com.limelight.binding.input.touch.NativeTouchContext;
import com.limelight.binding.input.touch.NativeTouchFrameDispatcher;
import com.limelight.binding.input.touch.RelativeTouchContext;
import com.limelight.binding.input.driver.UsbDriverService;
import com.limelight.binding.input.evdev.EvdevListener;
import com.limelight.binding.input.touch.TouchContext;
import com.limelight.binding.input.virtual_controller.VirtualController;
import com.limelight.binding.video.CrashListener;
import com.limelight.binding.video.MediaCodecDecoderRenderer;
import com.limelight.binding.video.MediaCodecHelper;
import com.limelight.binding.video.PerfOverlayListener;
import com.limelight.bridge.VelvetAppId;
import com.limelight.bridge.VelvetBridgeClient;
import com.limelight.bridge.VelvetBridgeModels;
import com.limelight.nvstream.NvConnection;
import com.limelight.nvstream.NvConnectionListener;
import com.limelight.nvstream.StreamConfiguration;
import com.limelight.nvstream.http.ComputerDetails;
import com.limelight.nvstream.http.NvApp;
import com.limelight.nvstream.http.NvHTTP;
import com.limelight.nvstream.input.KeyboardPacket;
import com.limelight.nvstream.input.MouseButtonPacket;
import com.limelight.nvstream.jni.MoonBridge;
import com.limelight.preferences.GlPreferences;
import com.limelight.preferences.PreferenceConfiguration;
import com.limelight.ui.ExtrasSettingsDialog;
import com.limelight.ui.GameGestures;
import com.limelight.ui.KeyboardSettingsDialog;
import com.limelight.ui.LocalCursorView;
import com.limelight.ui.MicrophoneSettingsDialog;
import com.limelight.ui.ScreenSettingsDialog;
import com.limelight.ui.StreamKeyboardMenu;
import com.limelight.ui.StreamKeyboardPreviewBar;
import com.limelight.ui.StreamView;
import com.limelight.ui.StreamZoomController;
import com.limelight.ui.TouchModeDialog;
import com.limelight.ui.VelvetAppControllerOverlay;
import com.limelight.ui.VelvetYouTubePipOverlay;
import com.limelight.utils.Dialog;
import com.limelight.utils.ServerHelper;
import com.limelight.utils.ShortcutHelper;
import com.limelight.utils.SpinnerDialog;
import com.limelight.utils.UiHelper;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.OnApplyWindowInsetsListener;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import android.Manifest;
import android.annotation.SuppressLint;
import android.annotation.TargetApi;
import android.app.Activity;
import android.app.PictureInPictureParams;
import android.app.Service;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Point;
import android.graphics.Rect;
import android.graphics.Rect;
import android.hardware.input.InputManager;
import android.media.AudioManager;
import android.net.ConnectivityManager;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.SystemClock;
import android.util.Rational;
import android.util.Log;
import android.view.Display;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.View;
import android.view.View.OnGenericMotionListener;
import android.view.View.OnSystemUiVisibilityChangeListener;
import android.view.View.OnTouchListener;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.view.inputmethod.InputMethodManager;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayInputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
// import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.Locale;
import java.util.Objects;


public class Game extends Activity implements SurfaceHolder.Callback,
        OnGenericMotionListener, OnTouchListener, NvConnectionListener, EvdevListener,
        OnSystemUiVisibilityChangeListener, GameGestures, StreamView.InputCallbacks,
        PerfOverlayListener, UsbDriverService.UsbDriverStateListener, View.OnKeyListener {
    private int lastButtonState = 0;

    // Only 2 touches are supported
    private final TouchContext[] touchContextMap = new TouchContext[2];
    private long multiFingerDownTime = 0;

    private static final int REFERENCE_HORIZ_RES = 1280;
    private static final int REFERENCE_VERT_RES = 720;

    private static final int STYLUS_DOWN_DEAD_ZONE_DELAY = 100;
    private static final int STYLUS_DOWN_DEAD_ZONE_RADIUS = 20;

    private static final int STYLUS_UP_DEAD_ZONE_DELAY = 150;
    private static final int STYLUS_UP_DEAD_ZONE_RADIUS = 50;

    private static final int MULTI_FINGER_TAP_THRESHOLD = 300;
    private static final int REQUEST_STREAM_MICROPHONE = 27;

    private ControllerHandler controllerHandler;
    private KeyboardTranslator keyboardTranslator;
    private VirtualController virtualController;
    private StreamKeyboardMenu streamKeyboardMenu;
    private VelvetAppControllerOverlay velvetAppControllerOverlay;
    private VelvetYouTubePipOverlay velvetYouTubePipOverlay;
    private VelvetBridgeClient velvetBridgeClient;
    private String bridgeHost;
    private int bridgePort;
    private int bridgeHttpsPort;
    private String bridgeHostUuid;
    private boolean appControllerExpanded = false;
    private boolean youtubeOverlayOpen = false;
    private StreamKeyboardPreviewBar keyboardPreviewBar;
    private StreamZoomController streamZoomController;
    private LocalCursorView localCursorView;
    private View.OnLayoutChangeListener streamViewCursorLayoutListener;
    private View.OnLayoutChangeListener streamViewportLayoutListener;
    private int lastConfigurationOrientation = Configuration.ORIENTATION_UNDEFINED;
    private boolean hostSupportsLocalCursor = false;
    private volatile boolean hostSupportsClipboardSync = false;
    private boolean localCursorModeActive = false;
    private boolean localCursorModeSyncedToHost = false;
    private AlertDialog touchModeDialog;
    private AlertDialog keyboardSettingsDialog;
    private AlertDialog screenSettingsDialog;
    private AlertDialog extrasSettingsDialog;
    private MicrophoneSettingsDialog microphoneSettingsDialog;
    private final RemoteMicrophone remoteMicrophone = new RemoteMicrophone(
            () -> runOnUiThread(this::onMicrophoneCaptureError),
            () -> runOnUiThread(this::updateMicrophoneCapture));
    private boolean hostSupportsMicrophone;
    private boolean microphoneEnabled;
    private boolean microphoneMuted;
    private boolean requestingMicrophonePermission;
    private boolean streamActivityResumed;
    private int microphoneGain = 100;
    private int microphoneError;
    private View streamViewport;
    private FrameLayout rootOverlayContainer;
    private ViewTreeObserver.OnGlobalLayoutListener legacyImeLayoutListener;
    private double baseDesiredAspectRatio;
    private int currentImeBottom = 0;
    private int currentPreviewLeftInset = 0;
    private int currentPreviewRightInset = 0;
    private int currentNavBottomInset = 0;
    private boolean imeVisible = false;
    private boolean keyboardSessionActive = false;
    private boolean imeHasBeenVisibleInSession = false;
    private boolean keyboardPortraitOverride = false;
    private boolean pendingShowKeyboardAfterRotation = false;
    private boolean touchLockedTouchesCancelled = false;
    private final Runnable showKeyboardFallbackRunnable = new Runnable() {
        @Override
        public void run() {
            if (pendingShowKeyboardAfterRotation) {
                pendingShowKeyboardAfterRotation = false;
                showSoftKeyboardForCurrentMode();
            }
        }
    };

    private PreferenceConfiguration prefConfig;
    private SharedPreferences tombstonePrefs;

    private NvConnection conn;
    private SpinnerDialog spinner;
    private boolean displayedFailureDialog = false;
    private boolean connecting = false;
    private boolean connected = false;
    private boolean autoEnterPip = false;
    private boolean surfaceCreated = false;
    private boolean attemptedConnection = false;
    private int suppressPipRefCount = 0;
    private String pcName;
    private String appName;
    private NvApp app;
    private float desiredRefreshRate;

    private InputCaptureProvider inputCaptureProvider;
    private int modifierFlags = 0;
    private volatile int latchedModifiers;
    private int sharedPhysicalModifiers;
    private boolean grabbedInput = true;
    private boolean cursorVisible = false;
    private boolean waitingForAllModifiersUp = false;
    private int specialKeyCode = KeyEvent.KEYCODE_UNKNOWN;
    private StreamView streamView;
    private long lastAbsTouchUpTime = 0;
    private long lastAbsTouchDownTime = 0;
    private float lastAbsTouchUpX, lastAbsTouchUpY;
    private float lastAbsTouchDownX, lastAbsTouchDownY;

    private boolean isHidingOverlays;
    private TextView notificationOverlayView;
    private int requestedNotificationOverlayVisibility = View.GONE;
    private TextView performanceOverlayView;

    private MediaCodecDecoderRenderer decoderRenderer;
    private boolean reportedCrash;

    private WifiManager.WifiLock highPerfWifiLock;
    private WifiManager.WifiLock lowLatencyWifiLock;
    private final NativeTouchFrameDispatcher nativeTouchDispatcher = new NativeTouchFrameDispatcher(new NativeTouchFrameDispatcher.TouchSink() {
        @Override
        public boolean isMultiTouchFrameSupported() {
            return conn != null && connected && conn.isMultiTouchFrameSupported();
        }

        @Override
        public int sendTouchFrame(byte frameKind, int generation, int timestampUs, int contactCount,
                                  int[] pointerIds, byte[] states, short[] rotations,
                                  float[] xs, float[] ys, float[] pressures,
                                  float[] areaMajors, float[] areaMinors) {
            if (conn == null || !connected) {
                return MoonBridge.LI_ERR_UNSUPPORTED;
            }
            return conn.sendTouchFrame(frameKind, generation, timestampUs, contactCount,
                    pointerIds, states, rotations, xs, ys, pressures, areaMajors, areaMinors);
        }

        @Override
        public int sendLegacyTouchEvent(byte eventType, int pointerId, float x, float y,
                                        float pressureOrDistance, float contactAreaMajor,
                                        float contactAreaMinor, short rotation) {
            if (conn == null || !connected) {
                return MoonBridge.LI_ERR_UNSUPPORTED;
            }
            return conn.sendTouchEvent(eventType, pointerId, x, y, pressureOrDistance,
                    contactAreaMajor, contactAreaMinor, rotation);
        }
    });

    private boolean connectedToUsbDriverService = false;
    private ServiceConnection usbDriverServiceConnection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName componentName, IBinder iBinder) {
            UsbDriverService.UsbDriverBinder binder = (UsbDriverService.UsbDriverBinder) iBinder;
            binder.setListener(controllerHandler);
            binder.setStateListener(Game.this);
            binder.start();
            connectedToUsbDriverService = true;
        }

        @Override
        public void onServiceDisconnected(ComponentName componentName) {
            connectedToUsbDriverService = false;
        }
    };

    public static final String EXTRA_HOST = "Host";
    public static final String EXTRA_PORT = "Port";
    public static final String EXTRA_HTTPS_PORT = "HttpsPort";
    public static final String EXTRA_APP_NAME = "AppName";
    public static final String EXTRA_APP_ID = "AppId";
    public static final String EXTRA_UNIQUEID = "UniqueId";
    public static final String EXTRA_PC_UUID = "UUID";
    public static final String EXTRA_PC_NAME = "PcName";
    public static final String EXTRA_APP_HDR = "HDR";
    public static final String EXTRA_SERVER_CERT = "ServerCert";
    public static final String EXTRA_SPECTATOR = "Spectator";
    private boolean spectatorMode;


    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        spectatorMode = getIntent().getBooleanExtra(EXTRA_SPECTATOR, false);

        UiHelper.setLocale(this);

        // We don't want a title bar
        requestWindowFeature(Window.FEATURE_NO_TITLE);

        // Full-screen
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);

        // If we're going to use immersive mode, we want to have
        // the entire screen
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE |
                        View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION |
                        View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);

        getWindow().addFlags(WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN);

        // Listen for UI visibility events
        getWindow().getDecorView().setOnSystemUiVisibilityChangeListener(this);

        // Change volume button behavior
        setVolumeControlStream(AudioManager.STREAM_MUSIC);

        // Inflate the content
        setContentView(R.layout.activity_game);

        // Start the spinner
        spinner = SpinnerDialog.displayDialog(this, getResources().getString(R.string.conn_establishing_title),
                getResources().getString(R.string.conn_establishing_msg), true);

        // Read the stream preferences
        prefConfig = PreferenceConfiguration.readPreferences(this);
        tombstonePrefs = Game.this.getSharedPreferences("DecoderTombstone", 0);
        // Set flat region size for long press / tap jitter elimination.
        float defaultTapJitterPx = Math.round(6f * getResources().getDisplayMetrics().density);
        NativeTouchContext.INTIAL_ZONE_PIXELS = prefConfig.longPressflatRegionPixels > 0
                ? prefConfig.longPressflatRegionPixels
                : defaultTapJitterPx;
        NativeTouchContext.ENABLE_ENHANCED_TOUCH = prefConfig.enableEnhancedTouch;
        if(prefConfig.enhancedTouchOnWhichSide){
            NativeTouchContext.ENHANCED_TOUCH_ON_RIGHT = -1;
        }else{
            NativeTouchContext.ENHANCED_TOUCH_ON_RIGHT = 1;
        }
        NativeTouchContext.ENHANCED_TOUCH_ZONE_DIVIDER = prefConfig.enhanceTouchZoneDivider * 0.01f;
        NativeTouchContext.POINTER_VELOCITY_FACTOR = prefConfig.pointerVelocityFactor * 0.01f;
        // NativeTouchContext.POINTER_FIXED_X_VELOCITY = prefConfig.pointerFixedXVelocity;

        // Enter landscape unless we're on a square screen
        lastConfigurationOrientation = getResources().getConfiguration().orientation;
        setPreferredOrientationForCurrentDisplay();

        if (prefConfig.stretchVideo || shouldIgnoreInsetsForResolution(prefConfig.width, prefConfig.height)) {
            // Allow the activity to layout under notches if the fill-screen option
            // was turned on by the user or it's a full-screen native resolution
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                getWindow().getAttributes().layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
            }
            else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                getWindow().getAttributes().layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            }
        }

        // Listen for non-touch events on the game surface
        streamViewport = findViewById(R.id.streamViewport);
        streamView = findViewById(R.id.surfaceView);
        localCursorView = findViewById(R.id.localCursorView);
        rootOverlayContainer = findViewById(android.R.id.content);
        streamZoomController = new StreamZoomController(this, streamViewport, streamView);
        if (streamViewport != null) {
            streamViewportLayoutListener = new View.OnLayoutChangeListener() {
                @Override
                public void onLayoutChange(View v, int left, int top, int right, int bottom,
                                           int oldLeft, int oldTop, int oldRight, int oldBottom) {
                    if ((right - left) != (oldRight - oldLeft) || (bottom - top) != (oldBottom - oldTop)) {
                        streamViewport.post(new Runnable() {
                            @Override
                            public void run() {
                                syncStreamViewLayoutAndZoom();
                            }
                        });
                    }
                }
            };
            streamViewport.addOnLayoutChangeListener(streamViewportLayoutListener);
        }
        if (localCursorView != null) {
            localCursorView.attachStreamView(streamView);
            localCursorView.setVideoResolution(prefConfig.width, prefConfig.height);
            streamViewCursorLayoutListener = new View.OnLayoutChangeListener() {
                @Override
                public void onLayoutChange(View v, int left, int top, int right, int bottom,
                                           int oldLeft, int oldTop, int oldRight, int oldBottom) {
                    boolean boundsChanged = left != oldLeft || top != oldTop || right != oldRight || bottom != oldBottom;
                    if (boundsChanged && streamZoomController != null) {
                        updateStreamZoomBaseCrop();
                        recenterOrReclampZoom();
                    }
                    if (localCursorView != null && localCursorView.isLocalCursorEnabled()) {
                        localCursorView.invalidate();
                    }
                }
            };
            streamView.addOnLayoutChangeListener(streamViewCursorLayoutListener);
            streamZoomController.setTransformListener(new StreamZoomController.TransformListener() {
                @Override
                public void onTransformChanged() {
                    if (localCursorView != null && localCursorView.isLocalCursorEnabled()) {
                        localCursorView.invalidate();
                    }
                }
            });
        }
        streamView.setOnGenericMotionListener(this);
        streamView.setOnKeyListener(this);
        streamView.setInputCallbacks(this);

        // Listen for touch events on the background touch view to enable trackpad mode
        // to work on areas outside of the StreamView itself. We use a separate View
        // for this rather than just handling it at the Activity level, because that
        // allows proper touch splitting, which the OSC relies upon.
        View backgroundTouchView = findViewById(R.id.backgroundTouchView);
        backgroundTouchView.setOnTouchListener(this);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            // Request unbuffered input event dispatching for all input classes we handle here.
            // Without this, input events are buffered to be delivered in lock-step with VBlank,
            // artificially increasing input latency while streaming.
            streamView.requestUnbufferedDispatch(
                    InputDevice.SOURCE_CLASS_BUTTON | // Keyboards
                    InputDevice.SOURCE_CLASS_JOYSTICK | // Gamepads
                    InputDevice.SOURCE_CLASS_POINTER | // Touchscreens and mice (w/o pointer capture)
                    InputDevice.SOURCE_CLASS_POSITION | // Touchpads
                    InputDevice.SOURCE_CLASS_TRACKBALL // Mice (pointer capture)
            );
            backgroundTouchView.requestUnbufferedDispatch(
                    InputDevice.SOURCE_CLASS_BUTTON | // Keyboards
                    InputDevice.SOURCE_CLASS_JOYSTICK | // Gamepads
                    InputDevice.SOURCE_CLASS_POINTER | // Touchscreens and mice (w/o pointer capture)
                    InputDevice.SOURCE_CLASS_POSITION | // Touchpads
                    InputDevice.SOURCE_CLASS_TRACKBALL // Mice (pointer capture)
            );
        }

        notificationOverlayView = findViewById(R.id.notificationOverlay);

        performanceOverlayView = findViewById(R.id.performanceOverlay);

        inputCaptureProvider = InputCaptureManager.getInputCaptureProvider(this, this);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            streamView.setOnCapturedPointerListener(new View.OnCapturedPointerListener() {
                @Override
                public boolean onCapturedPointer(View view, MotionEvent motionEvent) {
                    return handleMotionEvent(view, motionEvent);
                }
            });
        }

        // Warn the user if they're on a metered connection
        ConnectivityManager connMgr = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        if (connMgr.isActiveNetworkMetered()) {
            displayTransientMessage(getResources().getString(R.string.conn_metered));
        }

        // Make sure Wi-Fi is fully powered up
        WifiManager wifiMgr = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        try {
            highPerfWifiLock = wifiMgr.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "Moonlight High Perf Lock");
            highPerfWifiLock.setReferenceCounted(false);
            highPerfWifiLock.acquire();

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                lowLatencyWifiLock = wifiMgr.createWifiLock(WifiManager.WIFI_MODE_FULL_LOW_LATENCY, "Moonlight Low Latency Lock");
                lowLatencyWifiLock.setReferenceCounted(false);
                lowLatencyWifiLock.acquire();
            }
        } catch (SecurityException e) {
            // Some Samsung Galaxy S10+/S10e devices throw a SecurityException from
            // WifiLock.acquire() even though we have android.permission.WAKE_LOCK in our manifest.
            e.printStackTrace();
        }

        appName = Game.this.getIntent().getStringExtra(EXTRA_APP_NAME);
        pcName = Game.this.getIntent().getStringExtra(EXTRA_PC_NAME);

        String host = Game.this.getIntent().getStringExtra(EXTRA_HOST);
        int port = Game.this.getIntent().getIntExtra(EXTRA_PORT, NvHTTP.DEFAULT_HTTP_PORT);
        int httpsPort = Game.this.getIntent().getIntExtra(EXTRA_HTTPS_PORT, 0); // 0 is treated as unknown
        bridgeHost = host;
        bridgePort = port;
        bridgeHttpsPort = httpsPort;
        bridgeHostUuid = Game.this.getIntent().getStringExtra(EXTRA_PC_UUID);
        int appId = Game.this.getIntent().getIntExtra(EXTRA_APP_ID, StreamConfiguration.INVALID_APP_ID);
        String uniqueId = Game.this.getIntent().getStringExtra(EXTRA_UNIQUEID);
        boolean appSupportsHdr = Game.this.getIntent().getBooleanExtra(EXTRA_APP_HDR, false);
        byte[] derCertData = Game.this.getIntent().getByteArrayExtra(EXTRA_SERVER_CERT);

        app = new NvApp(appName != null ? appName : "app", appId, appSupportsHdr);

        X509Certificate serverCert = null;
        try {
            if (derCertData != null) {
                serverCert = (X509Certificate) CertificateFactory.getInstance("X.509")
                        .generateCertificate(new ByteArrayInputStream(derCertData));
            }
        } catch (CertificateException e) {
            e.printStackTrace();
        }

        if (appId == StreamConfiguration.INVALID_APP_ID) {
            finish();
            return;
        }

        // Initialize the MediaCodec helper before creating the decoder
        GlPreferences glPrefs = GlPreferences.readPreferences(this);
        MediaCodecHelper.initialize(this, glPrefs.glRenderer);

        // Check if the user has enabled HDR
        boolean willStreamHdr = false;
        if (prefConfig.enableHdr) {
            // Start our HDR checklist
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                Display display = getWindowManager().getDefaultDisplay();
                Display.HdrCapabilities hdrCaps = display.getHdrCapabilities();

                // We must now ensure our display is compatible with HDR10
                if (hdrCaps != null) {
                    // getHdrCapabilities() returns null on Lenovo Lenovo Mirage Solo (vega), Android 8.0
                    for (int hdrType : hdrCaps.getSupportedHdrTypes()) {
                        if (hdrType == Display.HdrCapabilities.HDR_TYPE_HDR10) {
                            willStreamHdr = true;
                            break;
                        }
                    }
                }

                if (!willStreamHdr) {
                    // Nope, no HDR for us :(
                    Toast.makeText(this, "Display does not support HDR10", Toast.LENGTH_LONG).show();
                }
            }
            else {
                Toast.makeText(this, "HDR requires Android 7.0 or later", Toast.LENGTH_LONG).show();
            }
        }

        // Check if the user has enabled performance stats overlay
        if (prefConfig.enablePerfOverlay) {
            performanceOverlayView.setVisibility(View.VISIBLE);
        }

        decoderRenderer = new MediaCodecDecoderRenderer(
                this,
                prefConfig,
                new CrashListener() {
                    @Override
                    public void notifyCrash(Exception e) {
                        // The MediaCodec instance is going down due to a crash
                        // let's tell the user something when they open the app again

                        // We must use commit because the app will crash when we return from this function
                        tombstonePrefs.edit().putInt("CrashCount", tombstonePrefs.getInt("CrashCount", 0) + 1).commit();
                        reportedCrash = true;
                    }
                },
                tombstonePrefs.getInt("CrashCount", 0),
                connMgr.isActiveNetworkMetered(),
                willStreamHdr,
                glPrefs.glRenderer,
                this);

        // Don't stream HDR if the decoder can't support it
        if (willStreamHdr && !decoderRenderer.isHevcMain10Hdr10Supported() && !decoderRenderer.isAv1Main10Supported()) {
            willStreamHdr = false;
            Toast.makeText(this, "Decoder does not support HDR10 profile", Toast.LENGTH_LONG).show();
        }

        // Display a message to the user if HEVC was forced on but we still didn't find a decoder
        if (prefConfig.videoFormat == PreferenceConfiguration.FormatOption.FORCE_HEVC && !decoderRenderer.isHevcSupported()) {
            Toast.makeText(this, "No HEVC decoder found", Toast.LENGTH_LONG).show();
        }

        // Display a message to the user if AV1 was forced on but we still didn't find a decoder
        if (prefConfig.videoFormat == PreferenceConfiguration.FormatOption.FORCE_AV1 && !decoderRenderer.isAv1Supported()) {
            Toast.makeText(this, "No AV1 decoder found", Toast.LENGTH_LONG).show();
        }

        // H.264 is always supported
        int supportedVideoFormats = MoonBridge.VIDEO_FORMAT_H264;
        if (decoderRenderer.isHevcSupported()) {
            supportedVideoFormats |= MoonBridge.VIDEO_FORMAT_H265;
            if (willStreamHdr && decoderRenderer.isHevcMain10Hdr10Supported()) {
                supportedVideoFormats |= MoonBridge.VIDEO_FORMAT_H265_MAIN10;
            }
        }
        if (decoderRenderer.isAv1Supported()) {
            supportedVideoFormats |= MoonBridge.VIDEO_FORMAT_AV1_MAIN8;
            if (willStreamHdr && decoderRenderer.isAv1Main10Supported()) {
                supportedVideoFormats |= MoonBridge.VIDEO_FORMAT_AV1_MAIN10;
            }
        }

        int gamepadMask = ControllerHandler.getAttachedControllerMask(this);
        if (!prefConfig.multiController) {
            // Always set gamepad 1 present for when multi-controller is
            // disabled for games that don't properly support detection
            // of gamepads removed and replugged at runtime.
            gamepadMask = 1;
        }
        if (prefConfig.onscreenController) {
            // If we're using OSC, always set at least gamepad 1.
            gamepadMask |= 1;
        }

        // Set to the optimal mode for streaming
        float displayRefreshRate = prepareDisplayForRendering();
        LimeLog.info("Display refresh rate: "+displayRefreshRate);

        // If the user requested frame pacing using a capped FPS, we will need to change our
        // desired FPS setting here in accordance with the active display refresh rate.
        int roundedRefreshRate = Math.round(displayRefreshRate);
        int chosenFrameRate = prefConfig.fps; //将此处chosenFrameRate赋值为5时， 视频刷新率降低到5，但直接观察远端桌面可知，触控刷新率并未下降，窗口仍可流畅拖动。
        if (prefConfig.framePacing == PreferenceConfiguration.FRAME_PACING_CAP_FPS) {
            if (prefConfig.fps >= roundedRefreshRate) {
                if (prefConfig.fps > roundedRefreshRate + 3) {
                    // Use frame drops when rendering above the screen frame rate
                    prefConfig.framePacing = PreferenceConfiguration.FRAME_PACING_BALANCED;
                    LimeLog.info("Using drop mode for FPS > Hz");
                } else if (roundedRefreshRate <= 49) {
                    // Let's avoid clearly bogus refresh rates and fall back to legacy rendering
                    prefConfig.framePacing = PreferenceConfiguration.FRAME_PACING_BALANCED;
                    LimeLog.info("Bogus refresh rate: " + roundedRefreshRate);
                }
                else {
                    chosenFrameRate = roundedRefreshRate - 1;
                    LimeLog.info("Adjusting FPS target for screen to " + chosenFrameRate);
                }
            }
        }

        StreamConfiguration config = new StreamConfiguration.Builder()
                .setResolution(prefConfig.width, prefConfig.height)
                .setLaunchRefreshRate(prefConfig.fps)
                .setRefreshRate(chosenFrameRate)  //将此处chosenFrameRate替换为5时， 视频刷新率降低到5，但直接观察远端桌面可知，触控刷新率并未下降，窗口仍可流畅拖动。
                .setApp(app)
                .setBitrate(prefConfig.bitrate)
                .setEnableSops(prefConfig.enableSops && !spectatorMode)
                .enableLocalAudioPlayback(prefConfig.playHostAudio)
                .setMaxPacketSize(1392)
                .setRemoteConfiguration(StreamConfiguration.STREAM_CFG_AUTO) // NvConnection will perform LAN and VPN detection
                .setSupportedVideoFormats(supportedVideoFormats)
                .setAttachedGamepadMask(spectatorMode ? 0 : gamepadMask)
                .setClientRefreshRateX100((int)(displayRefreshRate * 100))
                .setAudioConfiguration(prefConfig.audioConfiguration)
                .setColorSpace(decoderRenderer.getPreferredColorSpace())
                .setColorRange(decoderRenderer.getPreferredColorRange())
                .setPersistGamepadsAfterDisconnect(!spectatorMode && !prefConfig.multiController)
                .build();

        // Initialize the connection
        conn = new NvConnection(getApplicationContext(),
                new ComputerDetails.AddressTuple(host, port),
                httpsPort, uniqueId, config,
                PlatformBinding.getCryptoProvider(this), serverCert);
        if (spectatorMode) {
            conn.startAsSpectator();
        }
        controllerHandler = new ControllerHandler(this, conn, this, prefConfig);
        keyboardTranslator = new KeyboardTranslator();

        InputManager inputManager = (InputManager) getSystemService(Context.INPUT_SERVICE);
        inputManager.registerInputDeviceListener(keyboardTranslator, null);

        // Initialize touch contexts
        initTouchContexts();

        if (prefConfig.onscreenController) {
            // create virtual onscreen controller
            virtualController = new VirtualController(controllerHandler,
                    rootOverlayContainer,
                    this);
            virtualController.refreshLayout();
            if (!spectatorMode) {
                virtualController.show();
            }
        }

        if (prefConfig.usbDriver) {
            // Start the USB driver
            bindService(new Intent(this, UsbDriverService.class),
                    usbDriverServiceConnection, Service.BIND_AUTO_CREATE);
        }

        if (!decoderRenderer.isAvcSupported()) {
            if (spinner != null) {
                spinner.dismiss();
                spinner = null;
            }

            // If we can't find an AVC decoder, we can't proceed
            Dialog.displayDialog(this, getResources().getString(R.string.conn_error_title),
                    "This device or ROM doesn't support hardware accelerated H.264 playback.", true);
            return;
        }

        // The connection will be started when the surface gets created
        streamKeyboardMenu = new StreamKeyboardMenu(this, new StreamKeyboardMenu.Listener() {
            @Override
            public void onShortcut(int keyCode) {
                sendControlShortcut(keyCode);
            }

            @Override
            public void onEscape() {
                if (connected) {
                    pressMenuKey(KeyEvent.KEYCODE_ESCAPE, getModifierState());
                }
            }

            @Override
            public void onTab() {
                if (connected) {
                    pressMenuKey(KeyEvent.KEYCODE_TAB, getModifierState());
                }
            }

            @Override
            public void onDelete() {
                if (connected) {
                    pressMenuKey(KeyEvent.KEYCODE_FORWARD_DEL, getModifierState());
                }
            }

            @Override
            public void onPrintScreen() {
                if (connected) {
                    pressMenuKey(KeyEvent.KEYCODE_SYSRQ, getModifierState());
                }
            }

            @Override
            public void onFunctionKey(int keyCode) {
                if (connected) {
                    pressMenuKey(keyCode, getModifierState());
                }
            }

            @Override
            public void onModifier(StreamKeyboardMenu.Modifier modifier) {
                toggleMenuModifier(modifier);
            }

            @Override
            public void onTouchModeSettings() {
                dismissTouchModeDialog();
                touchModeDialog = TouchModeDialog.show(
                        Game.this,
                        prefConfig.touchMode,
                        prefConfig.showHostCursor,
                        new TouchModeDialog.Listener() {
                            @Override
                            public void onTouchModeSelected(PreferenceConfiguration.TouchMode mode) {
                                applyTouchMode(mode);
                            }

                            @Override
                            public void onShowHostCursorChanged(boolean showHostCursor) {
                                PreferenceConfiguration.writeShowHostCursor(Game.this, showHostCursor);
                                prefConfig.showHostCursor = showHostCursor;
                                if (streamKeyboardMenu != null) {
                                    streamKeyboardMenu.setTouchMode(prefConfig.touchMode, prefConfig.showHostCursor);
                                }
                                updateLocalCursorMode();
                            }
                        },
                        new Runnable() {
                            @Override
                            public void run() {
                                touchModeDialog = null;
                                hideSystemUi(100);
                            }
                        });
            }

            @Override
            public void onKeyboardSettings() {
                dismissKeyboardSettingsDialog();
                keyboardSettingsDialog = KeyboardSettingsDialog.show(
                        Game.this,
                        prefConfig,
                        new KeyboardSettingsDialog.Listener() {
                            @Override
                            public void onTriggerModeChanged(PreferenceConfiguration.KeyboardTriggerMode mode) {
                                PreferenceConfiguration.writeKeyboardTriggerMode(Game.this, mode);
                                prefConfig.keyboardTriggerMode = mode;
                                if (streamKeyboardMenu != null) {
                                    streamKeyboardMenu.setShowFloatingKeyboardButton(
                                            mode == PreferenceConfiguration.KeyboardTriggerMode.FLOATING_BUTTON);
                                }
                            }

                            @Override
                            public void onInputModeChanged(PreferenceConfiguration.KeyboardInputMode mode) {
                                PreferenceConfiguration.writeKeyboardInputMode(Game.this, mode);
                                prefConfig.keyboardInputMode = mode;
                                if (streamKeyboardMenu != null) {
                                    streamKeyboardMenu.setKeyboardInputMode(mode);
                                }
                                if (keyboardPreviewBar != null) {
                                    keyboardPreviewBar.setInputMode(mode);
                                    if (keyboardSessionActive || imeVisible) {
                                        showSoftKeyboardForCurrentMode();
                                    }
                                }
                            }

                            @Override
                            public void onLockTouchChanged(boolean locked) {
                                PreferenceConfiguration.writeKeyboardLockTouch(Game.this, locked);
                                prefConfig.lockTouchWhileTyping = locked;
                                touchLockedTouchesCancelled = false;
                                if (streamZoomController != null) {
                                    streamZoomController.cancelFreePinch();
                                    if (!locked && !prefConfig.allowScreenZoom) {
                                        streamZoomController.reset();
                                    } else {
                                        recenterOrReclampZoom();
                                    }
                                }
                            }

                            @Override
                            public void onOrientationChanged(PreferenceConfiguration.KeyboardOrientation orientation) {
                                PreferenceConfiguration.writeKeyboardOrientation(Game.this, orientation);
                                prefConfig.keyboardOrientation = orientation;
                                if (keyboardSessionActive || imeVisible) {
                                    if (orientation == PreferenceConfiguration.KeyboardOrientation.PORTRAIT) {
                                        keyboardPortraitOverride = true;
                                        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT);
                                    } else if (keyboardPortraitOverride) {
                                        keyboardPortraitOverride = false;
                                        setPreferredOrientationForCurrentDisplay();
                                    }
                                }
                            }
                        },
                        new Runnable() {
                            @Override
                            public void run() {
                                keyboardSettingsDialog = null;
                                hideSystemUi(100);
                            }
                        });
            }

            @Override
            public void onScreenSettings() {
                dismissScreenSettingsDialog();
                screenSettingsDialog = ScreenSettingsDialog.show(
                        Game.this,
                        prefConfig,
                        spectatorMode,
                        new ScreenSettingsDialog.Listener() {
                            @Override
                            public void onAllowScreenZoomChanged(boolean allowZoom) {
                                PreferenceConfiguration.writeAllowScreenZoom(Game.this, allowZoom);
                                prefConfig.allowScreenZoom = allowZoom;
                                if (streamKeyboardMenu != null) {
                                    streamKeyboardMenu.setScreenSettings(
                                            prefConfig.screenOrientation, prefConfig.allowScreenZoom);
                                }
                                if (!allowZoom && streamZoomController != null) {
                                    streamZoomController.cancelFreePinch();
                                    if (!isTouchLockedForKeyboard()) {
                                        streamZoomController.reset();
                                    }
                                }
                            }

                            @Override
                            public void onFit16by9Changed(boolean fit16by9) {
                                PreferenceConfiguration.writeScreenFit16by9(Game.this, fit16by9);
                                prefConfig.fit16by9 = fit16by9;
                                syncStreamViewLayoutAndZoom();
                            }

                            @Override
                            public void onScreenOrientationChanged(PreferenceConfiguration.ScreenOrientation orientation) {
                                PreferenceConfiguration.writeScreenOrientation(Game.this, orientation);
                                prefConfig.screenOrientation = orientation;
                                if (orientation == PreferenceConfiguration.ScreenOrientation.LANDSCAPE) {
                                    keyboardPortraitOverride = false;
                                }
                                if (streamKeyboardMenu != null) {
                                    streamKeyboardMenu.setScreenSettings(
                                            prefConfig.screenOrientation, prefConfig.allowScreenZoom);
                                }
                                if (streamZoomController != null) {
                                    streamZoomController.reset();
                                }
                                setPreferredOrientationForCurrentDisplay();
                                updateStreamViewAspectRatio();
                                if (streamViewport != null) {
                                    streamViewport.post(new Runnable() {
                                        @Override
                                        public void run() {
                                            syncStreamViewLayoutAndZoom();
                                        }
                                    });
                                }
                            }
                        },
                        new Runnable() {
                            @Override
                            public void run() {
                                screenSettingsDialog = null;
                                hideSystemUi(100);
                            }
                        });
            }

            @Override
            public void onMicrophoneSettings() {
                showMicrophoneSettings();
            }

            @Override
            public void onExtrasSettings() {
                dismissExtrasSettingsDialog();
                extrasSettingsDialog = ExtrasSettingsDialog.show(
                        Game.this,
                        prefConfig,
                        hostSupportsClipboardSync,
                        new ExtrasSettingsDialog.Listener() {
                            @Override
                            public void onSyncClipboardChanged(boolean enabled) {
                                prefConfig.syncClipboard = enabled;
                                PreferenceConfiguration.writeSyncClipboard(Game.this, enabled);
                                if (streamKeyboardMenu != null) {
                                    streamKeyboardMenu.setExtrasSummary(enabled);
                                }
                                syncHostClipboardMode();
                            }
                        },
                        new Runnable() {
                            @Override
                            public void run() {
                                extrasSettingsDialog = null;
                                hideSystemUi(100);
                            }
                        });
            }

            @Override
            public void onToggleKeyboard() {
                toggleKeyboard();
            }

            @Override
            public void onUnlockControls() {
                if (!connected || !spectatorMode) {
                    return;
                }
                spectatorMode = false;
                conn.unlockSpectatorControls();
                streamKeyboardMenu.setSpectatorMode(false);
                if (virtualController != null && !isHidingOverlays) {
                    virtualController.show();
                }
                setInputGrabState(true);
                updateLocalCursorMode();
                syncHostClipboardMode();
            }

            @Override
            public void onSpectatorPictureInPicture() {
                enterSpectatorPictureInPicture();
            }

            @Override
            public void onSubmitBridgePin(String pin) {
                if (velvetBridgeClient != null) {
                    velvetBridgeClient.submitPin(pin);
                }
            }

            @Override
            public void onRefreshBridgeApps() {
                if (velvetBridgeClient != null) {
                    velvetBridgeClient.refreshApps();
                }
            }

            @Override
            public void onRemoteAppSelected(VelvetAppId appId) {
                openRemoteAppController(appId);
            }
        });
        streamKeyboardMenu.setTouchMode(prefConfig.touchMode, prefConfig.showHostCursor);
        streamKeyboardMenu.setKeyboardInputMode(prefConfig.keyboardInputMode);
        streamKeyboardMenu.setScreenSettings(prefConfig.screenOrientation, prefConfig.allowScreenZoom);
        streamKeyboardMenu.setExtrasSummary(prefConfig.syncClipboard);
        streamKeyboardMenu.setShowFloatingKeyboardButton(
                prefConfig.keyboardTriggerMode == PreferenceConfiguration.KeyboardTriggerMode.FLOATING_BUTTON);
        streamKeyboardMenu.setSpectatorMode(spectatorMode);
        streamKeyboardMenu.setVisibility(View.GONE);
        streamKeyboardMenu.setTranslationZ(getResources().getDisplayMetrics().density);
        rootOverlayContainer.addView(streamKeyboardMenu, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        setupVelvetBridge();
        setupKeyboardPreviewAndImeTracking();
        streamView.getHolder().addCallback(this);
    }

    private void setupVelvetBridge() {
        velvetAppControllerOverlay = new VelvetAppControllerOverlay(this, new VelvetAppControllerOverlay.Listener() {
            @Override
            public void onCommand(VelvetAppId appId, String command) {
                if (velvetBridgeClient != null) {
                    velvetBridgeClient.sendMediaCommand(appId, command);
                }
            }

            @Override
            public void onCommand(VelvetAppId appId, String command, long value) {
                if (velvetBridgeClient != null) {
                    velvetBridgeClient.sendMediaCommand(appId, command, value);
                }
            }

            @Override
            public void onCommand(VelvetAppId appId, String command, boolean value) {
                if (velvetBridgeClient != null) {
                    velvetBridgeClient.sendMediaCommand(appId, command, value);
                }
            }

            @Override
            public void onCommand(VelvetAppId appId, String command, String value) {
                if (velvetBridgeClient != null) {
                    velvetBridgeClient.sendMediaCommand(appId, command, value);
                }
            }

            @Override
            public void onWindowAction(VelvetAppId appId, String action) {
                if (velvetBridgeClient != null) {
                    velvetBridgeClient.controlAppWindow(appId, action);
                }
            }

            @Override
            public void onOpenInstallPage(VelvetAppId appId) {
                if (velvetBridgeClient != null) {
                    velvetBridgeClient.openInstallPage(appId);
                }
            }

            @Override
            public void onRecheckApps() {
                if (velvetBridgeClient != null) {
                    velvetBridgeClient.refreshApps();
                }
            }

            @Override
            public void onBrowse(VelvetAppId appId, String section) {
                if (velvetBridgeClient != null) {
                    velvetBridgeClient.browse(appId, section);
                }
            }

            @Override
            public void onSearch(VelvetAppId appId, String query) {
                if (velvetBridgeClient != null) {
                    velvetBridgeClient.search(appId, query);
                }
            }

            @Override
            public void onPlayItem(VelvetAppId appId, VelvetBridgeModels.MediaItem item) {
                if (velvetBridgeClient != null && item != null) {
                    velvetBridgeClient.playItem(appId, item.id, item.uri);
                }
            }

            @Override
            public void onOpenContainer(VelvetAppId appId, VelvetBridgeModels.MediaItem item) {
                if (velvetBridgeClient != null && item != null) {
                    velvetBridgeClient.openContainer(appId, item.uri, item.id);
                }
            }

            @Override
            public void onVideoSubscribe(VelvetAppId appId, int maxWidth, int fps) {
                if (velvetBridgeClient != null) {
                    velvetBridgeClient.subscribeVideo(appId, maxWidth, fps);
                }
            }

            @Override
            public void onVideoUnsubscribe() {
                if (velvetBridgeClient != null) {
                    velvetBridgeClient.unsubscribeVideo();
                }
            }

            @Override
            public void onVideoKeyframeRequest(VelvetAppId appId) {
                if (velvetBridgeClient != null) {
                    velvetBridgeClient.requestVideoKeyframe(appId);
                }
            }

            @Override
            public void onEnterYouTubePip(android.graphics.Bitmap lastVideoFrame) {
                if (velvetAppControllerOverlay != null) {
                    velvetAppControllerOverlay.dismissForPip();
                }
                if (velvetYouTubePipOverlay != null && velvetBridgeClient != null) {
                    VelvetBridgeModels.MediaPlaybackState media = velvetBridgeClient.getMediaState(VelvetAppId.YOUTUBE);
                    android.graphics.Bitmap art = media != null ? velvetBridgeClient.getCachedArtwork(media.artworkHash) : null;
                    velvetYouTubePipOverlay.show(media, art, lastVideoFrame);
                    velvetBridgeClient.subscribeVideo(VelvetAppId.YOUTUBE, 1280, 60);
                }
                appControllerExpanded = false;
                youtubeOverlayOpen = false;
                setPreferredOrientationForCurrentDisplay();
                if (!spectatorMode && connected) {
                    setInputGrabState(true);
                }
            }

            @Override
            public void onYouTubeVisibilityChanged(boolean visible) {
                youtubeOverlayOpen = visible;
                setPreferredOrientationForCurrentDisplay();
            }

            @Override
            public void onExpandedChanged(boolean expanded) {
                appControllerExpanded = expanded;
                if (expanded) {
                    setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR);
                } else {
                    setPreferredOrientationForCurrentDisplay();
                }
            }

            @Override
            public void onSearchFocusChanged(boolean focused) {
                if (!spectatorMode && connected) {
                    setInputGrabState(!focused);
                }
            }

            @Override
            public void onClosed() {
                youtubeOverlayOpen = false;
                setPreferredOrientationForCurrentDisplay();
                if (!spectatorMode && connected) {
                    setInputGrabState(true);
                }
            }
        });
        velvetAppControllerOverlay.setTranslationZ(getResources().getDisplayMetrics().density * 4f);
        rootOverlayContainer.addView(velvetAppControllerOverlay, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        velvetYouTubePipOverlay = new VelvetYouTubePipOverlay(this, new VelvetYouTubePipOverlay.Listener() {
            @Override
            public void onCommand(VelvetAppId appId, String command) {
                if (velvetBridgeClient != null) {
                    velvetBridgeClient.sendMediaCommand(appId, command);
                }
            }

            @Override
            public void onReopenYouTube() {
                if (velvetYouTubePipOverlay != null) {
                    velvetYouTubePipOverlay.dismiss();
                }
                if (velvetBridgeClient == null || velvetAppControllerOverlay == null || !velvetBridgeClient.isPaired()) {
                    return;
                }
                VelvetBridgeModels.RemoteAppInfo info = velvetBridgeClient.getAppInfo(VelvetAppId.YOUTUBE);
                VelvetBridgeModels.MediaPlaybackState media = velvetBridgeClient.getMediaState(VelvetAppId.YOUTUBE);
                android.graphics.Bitmap art = media != null ? velvetBridgeClient.getCachedArtwork(media.artworkHash) : null;
                velvetAppControllerOverlay.showYouTubeOnWatch(info, media, art);
            }

            @Override
            public void onDismissPip() {
                if (velvetYouTubePipOverlay != null) {
                    velvetYouTubePipOverlay.dismiss();
                }
                if (velvetBridgeClient != null) {
                    velvetBridgeClient.unsubscribeVideo();
                }
            }

            @Override
            public void onKeyframeRequested() {
                if (velvetBridgeClient != null) {
                    velvetBridgeClient.requestVideoKeyframe(VelvetAppId.YOUTUBE);
                }
            }
        });
        velvetYouTubePipOverlay.setTranslationZ(getResources().getDisplayMetrics().density * 5f);
        FrameLayout.LayoutParams pipLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.START);
        rootOverlayContainer.addView(velvetYouTubePipOverlay, pipLp);

        velvetBridgeClient = new VelvetBridgeClient(this, new VelvetBridgeClient.Listener() {
            @Override
            public void onBridgeStatusChanged(VelvetBridgeModels.BridgeStatus status, boolean submittingPin) {
                if (streamKeyboardMenu != null) {
                    streamKeyboardMenu.setBridgeState(status.agentOnline, status.paired, status.lastError, submittingPin);
                }
                if (!status.agentOnline) {
                    if (velvetAppControllerOverlay != null && velvetAppControllerOverlay.getVisibility() == View.VISIBLE) {
                        velvetAppControllerOverlay.dismiss();
                    }
                    if (velvetYouTubePipOverlay != null && velvetYouTubePipOverlay.isShowing()) {
                        velvetYouTubePipOverlay.dismiss();
                    }
                }
            }

            @Override
            public void onAppsUpdated(java.util.List<VelvetBridgeModels.RemoteAppInfo> apps) {
                if (streamKeyboardMenu != null) {
                    streamKeyboardMenu.setBridgeApps(apps);
                }
                if (velvetAppControllerOverlay != null && apps != null) {
                    for (VelvetBridgeModels.RemoteAppInfo info : apps) {
                        velvetAppControllerOverlay.updateAppInfo(info);
                    }
                }
            }

            @Override
            public void onMediaStateUpdated(VelvetBridgeModels.MediaPlaybackState state, android.graphics.Bitmap artwork) {
                if (velvetAppControllerOverlay != null) {
                    velvetAppControllerOverlay.applyMediaState(state, artwork);
                }
                if (velvetYouTubePipOverlay != null && velvetYouTubePipOverlay.isShowing() && state != null && state.appId == VelvetAppId.YOUTUBE) {
                    velvetYouTubePipOverlay.applyMediaState(state, artwork);
                }
            }

            @Override
            public void onAppItemsReceived(VelvetBridgeModels.AppItemsPayload payload) {
                if (velvetAppControllerOverlay != null) {
                    velvetAppControllerOverlay.showItems(payload);
                }
            }

            @Override
            public void onInstallPageOpened(VelvetAppId appId, boolean ok, String url) {
                Toast.makeText(
                        Game.this,
                        ok ? R.string.bridge_install_opened_toast : R.string.bridge_install_failed_toast,
                        Toast.LENGTH_SHORT
                ).show();
            }

            @Override
            public void onVideoFrameReceived(VelvetAppId appId, android.graphics.Bitmap frame) {
                if (velvetAppControllerOverlay != null) {
                    velvetAppControllerOverlay.applyVideoFrame(appId, frame);
                }
                if (velvetYouTubePipOverlay != null && velvetYouTubePipOverlay.isShowing() && appId == VelvetAppId.YOUTUBE) {
                    velvetYouTubePipOverlay.applyVideoFrame(frame);
                }
            }

            @Override
            public void onVideoH264Received(VelvetAppId appId, byte[] packet, int offset, int length, int width, int height, boolean keyFrame) {
                if (velvetAppControllerOverlay != null) {
                    velvetAppControllerOverlay.applyVideoH264(appId, packet, offset, length, width, height, keyFrame);
                }
                if (velvetYouTubePipOverlay != null && velvetYouTubePipOverlay.isShowing() && appId == VelvetAppId.YOUTUBE) {
                    velvetYouTubePipOverlay.applyH264Packet(packet, offset, length, width, height, keyFrame);
                }
            }
        });
    }

    private void openRemoteAppController(VelvetAppId appId) {
        if (velvetBridgeClient == null || velvetAppControllerOverlay == null || !velvetBridgeClient.isPaired()) {
            return;
        }
        if (appId == VelvetAppId.YOUTUBE && velvetYouTubePipOverlay != null && velvetYouTubePipOverlay.isShowing()) {
            velvetYouTubePipOverlay.dismiss();
        }
        VelvetBridgeModels.RemoteAppInfo info = velvetBridgeClient.getAppInfo(appId);
        VelvetBridgeModels.MediaPlaybackState media = velvetBridgeClient.getMediaState(appId);
        android.graphics.Bitmap art = media != null ? velvetBridgeClient.getCachedArtwork(media.artworkHash) : null;
        if (info != null && info.installed) {
            velvetBridgeClient.launchApp(appId, true);
        }
        velvetAppControllerOverlay.showApp(appId, info, media, art);
    }

    private void setPreferredOrientationForCurrentDisplay() {
        if (appControllerExpanded || youtubeOverlayOpen) {
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR);
            return;
        }
        if (keyboardPortraitOverride ||
                prefConfig.screenOrientation == PreferenceConfiguration.ScreenOrientation.PORTRAIT) {
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT);
            return;
        }
        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE);
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);

        boolean orientationChanged = newConfig.orientation != lastConfigurationOrientation;
        lastConfigurationOrientation = newConfig.orientation;
        if (orientationChanged && streamZoomController != null) {
            streamZoomController.reset();
        }

        // Set requested orientation for possible new screen size
        setPreferredOrientationForCurrentDisplay();
        if (velvetAppControllerOverlay != null) {
            velvetAppControllerOverlay.onParentConfigurationChanged();
        }
        if (velvetYouTubePipOverlay != null) {
            velvetYouTubePipOverlay.onParentConfigurationChanged();
        }
        if (rootOverlayContainer != null) {
            ViewCompat.requestApplyInsets(rootOverlayContainer);
        }
        updateStreamViewAspectRatio();
        if (streamViewport != null) {
            streamViewport.post(new Runnable() {
                @Override
                public void run() {
                    syncStreamViewLayoutAndZoom();
                }
            });
        }

        if (pendingShowKeyboardAfterRotation &&
                newConfig.orientation == Configuration.ORIENTATION_PORTRAIT) {
            pendingShowKeyboardAfterRotation = false;
            streamView.removeCallbacks(showKeyboardFallbackRunnable);
            streamView.post(new Runnable() {
                @Override
                public void run() {
                    showSoftKeyboardForCurrentMode();
                }
            });
        }

        if (virtualController != null) {
            // Refresh layout of OSC for possible new screen size
            virtualController.refreshLayout();
        }

        // Hide on-screen overlays in PiP mode
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            if (isInPictureInPictureMode()) {
                isHidingOverlays = true;
                updateMicrophoneCapture();
                hideStreamKeyboardMenu();

                if (virtualController != null) {
                    virtualController.hide();
                }

                performanceOverlayView.setVisibility(View.GONE);
                notificationOverlayView.setVisibility(View.GONE);

                // Disable sensors while in PiP mode
                controllerHandler.disableSensors();

                // Update GameManager state to indicate we're in PiP (still gaming, but interruptible)
                UiHelper.notifyStreamEnteringPiP(this);
                updateLocalCursorMode();
            }
            else {
                isHidingOverlays = false;
                updateMicrophoneCapture();
                if (connected && streamKeyboardMenu != null) {
                    streamKeyboardMenu.setVisibility(View.VISIBLE);
                }

                // Restore overlays to previous state when leaving PiP

                if (virtualController != null) {
                    if (!spectatorMode) {
                        virtualController.show();
                    }
                }

                if (prefConfig.enablePerfOverlay) {
                    performanceOverlayView.setVisibility(View.VISIBLE);
                }

                notificationOverlayView.setVisibility(requestedNotificationOverlayVisibility);

                // Enable sensors again after exiting PiP
                controllerHandler.enableSensors();

                // Update GameManager state to indicate we're out of PiP (gaming, non-interruptible)
                UiHelper.notifyStreamExitingPiP(this);
                updateLocalCursorMode();
            }
        }
    }

    @TargetApi(Build.VERSION_CODES.O)
    private PictureInPictureParams getPictureInPictureParams(boolean autoEnter) {
        PictureInPictureParams.Builder builder =
                new PictureInPictureParams.Builder()
                        .setAspectRatio(new Rational(prefConfig.width, prefConfig.height))
                        .setSourceRectHint(new Rect(
                                streamView.getLeft(), streamView.getTop(),
                                streamView.getRight(), streamView.getBottom()));

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setAutoEnterEnabled(autoEnter);
            builder.setSeamlessResizeEnabled(true);
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (appName != null) {
                builder.setTitle(appName);
                if (pcName != null) {
                    builder.setSubtitle(pcName);
                }
            }
            else if (pcName != null) {
                builder.setTitle(pcName);
            }
        }

        return builder.build();
    }

    private void enterSpectatorPictureInPicture() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && connected &&
                getPackageManager().hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) {
            try {
                if (enterPictureInPictureMode(getPictureInPictureParams(false))) {
                    return;
                }
            } catch (IllegalStateException | IllegalArgumentException | SecurityException e) {
                LimeLog.warning("Unable to enter picture-in-picture: " + e.getMessage());
            }
        }
        Toast.makeText(this, R.string.stream_spectator_pip_unavailable, Toast.LENGTH_SHORT).show();
    }

    private void updatePipAutoEnter() {
        if (!prefConfig.enablePip) {
            return;
        }

        boolean autoEnter = connected && suppressPipRefCount == 0;

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            setPictureInPictureParams(getPictureInPictureParams(autoEnter));
        }
        else {
            autoEnterPip = autoEnter;
        }
    }

    public void setMetaKeyCaptureState(boolean enabled) {
        // This uses custom APIs present on some Samsung devices to allow capture of
        // meta key events while streaming.
        try {
            Class<?> semWindowManager = Class.forName("com.samsung.android.view.SemWindowManager");
            Method getInstanceMethod = semWindowManager.getMethod("getInstance");
            Object manager = getInstanceMethod.invoke(null);

            if (manager != null) {
                Class<?>[] parameterTypes = new Class<?>[2];
                parameterTypes[0] = ComponentName.class;
                parameterTypes[1] = boolean.class;
                Method requestMetaKeyEventMethod = semWindowManager.getDeclaredMethod("requestMetaKeyEvent", parameterTypes);
                requestMetaKeyEventMethod.invoke(manager, this.getComponentName(), enabled);
            }
            else {
                LimeLog.warning("SemWindowManager.getInstance() returned null");
            }
        } catch (ClassNotFoundException e) {
            e.printStackTrace();
        } catch (NoSuchMethodException e) {
            e.printStackTrace();
        } catch (InvocationTargetException e) {
            e.printStackTrace();
        } catch (IllegalAccessException e) {
            e.printStackTrace();
        }
    }

    @Override
    public void onUserLeaveHint() {
        super.onUserLeaveHint();

        // PiP is only supported on Oreo and later, and we don't need to manually enter PiP on
        // Android S and later. On Android R, we will use onPictureInPictureRequested() instead.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            if (autoEnterPip) {
                try {
                    // This has thrown all sorts of weird exceptions on Samsung devices
                    // running Oreo. Just eat them and close gracefully on leave, rather
                    // than crashing.
                    enterPictureInPictureMode(getPictureInPictureParams(false));
                } catch (Exception e) {
                    e.printStackTrace();
                }
            }
        }
    }

    @Override
    @TargetApi(Build.VERSION_CODES.R)
    public boolean onPictureInPictureRequested() {
        // Enter PiP when requested unless we're on Android 12 which supports auto-enter.
        if (autoEnterPip && Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            enterPictureInPictureMode(getPictureInPictureParams(false));
        }
        return true;
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);

        // We can't guarantee the state of modifiers keys which may have
        // lifted while focus was not on us. Clear the modifier state.
        this.modifierFlags = 0;

        // With Android native pointer capture, capture is lost when focus is lost,
        // so it must be requested again when focus is regained.
        inputCaptureProvider.onWindowFocusChanged(hasFocus);

        if (!hasFocus) {
            cancelActiveNativeTouches(true);
        }
    }

    private boolean isRefreshRateEqualMatch(float refreshRate) {
        return refreshRate >= prefConfig.fps &&
                refreshRate <= prefConfig.fps + 3;
    }

    private boolean isRefreshRateGoodMatch(float refreshRate) {
        return refreshRate >= prefConfig.fps &&
                Math.round(refreshRate) % prefConfig.fps <= 3;
    }

    private boolean shouldIgnoreInsetsForResolution(int width, int height) {
        // Never ignore insets for non-native resolutions
        if (!PreferenceConfiguration.isNativeResolution(width, height)) {
            return false;
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Display display = getWindowManager().getDefaultDisplay();
            for (Display.Mode candidate : display.getSupportedModes()) {
                // Ignore insets if this is an exact match for the display resolution
                if ((width == candidate.getPhysicalWidth() && height == candidate.getPhysicalHeight()) ||
                        (height == candidate.getPhysicalWidth() && width == candidate.getPhysicalHeight())) {
                    return true;
                }
            }
        }

        return false;
    }

    private boolean mayReduceRefreshRate() {
        return prefConfig.framePacing == PreferenceConfiguration.FRAME_PACING_CAP_FPS ||
                prefConfig.framePacing == PreferenceConfiguration.FRAME_PACING_MAX_SMOOTHNESS ||
                (prefConfig.framePacing == PreferenceConfiguration.FRAME_PACING_BALANCED && prefConfig.reduceRefreshRate);
    }

    private float prepareDisplayForRendering() {
        Display display = getWindowManager().getDefaultDisplay();
        WindowManager.LayoutParams windowLayoutParams = getWindow().getAttributes();
        float displayRefreshRate;

        // On M, we can explicitly set the optimal display mode
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Display.Mode bestMode = display.getMode();
            boolean isNativeResolutionStream = PreferenceConfiguration.isNativeResolution(prefConfig.width, prefConfig.height);
            boolean refreshRateIsGood = isRefreshRateGoodMatch(bestMode.getRefreshRate());
            boolean refreshRateIsEqual = isRefreshRateEqualMatch(bestMode.getRefreshRate());

            LimeLog.info("Current display mode: "+bestMode.getPhysicalWidth()+"x"+
                    bestMode.getPhysicalHeight()+"x"+bestMode.getRefreshRate());

            for (Display.Mode candidate : display.getSupportedModes()) {
                boolean refreshRateReduced = candidate.getRefreshRate() < bestMode.getRefreshRate();
                boolean resolutionReduced = candidate.getPhysicalWidth() < bestMode.getPhysicalWidth() ||
                        candidate.getPhysicalHeight() < bestMode.getPhysicalHeight();
                boolean resolutionFitsStream = candidate.getPhysicalWidth() >= prefConfig.width &&
                        candidate.getPhysicalHeight() >= prefConfig.height;

                LimeLog.info("Examining display mode: "+candidate.getPhysicalWidth()+"x"+
                        candidate.getPhysicalHeight()+"x"+candidate.getRefreshRate());

                if (candidate.getPhysicalWidth() > 4096 && prefConfig.width <= 4096) {
                    // Avoid resolutions options above 4K to be safe
                    continue;
                }

                // On non-4K streams, we force the resolution to never change unless it's above
                // 60 FPS, which may require a resolution reduction due to HDMI bandwidth limitations,
                // or it's a native resolution stream.
                if (prefConfig.width < 3840 && prefConfig.fps <= 60 && !isNativeResolutionStream) {
                    if (display.getMode().getPhysicalWidth() != candidate.getPhysicalWidth() ||
                            display.getMode().getPhysicalHeight() != candidate.getPhysicalHeight()) {
                        continue;
                    }
                }

                // Make sure the resolution doesn't regress unless if it's over 60 FPS
                // where we may need to reduce resolution to achieve the desired refresh rate.
                if (resolutionReduced && !(prefConfig.fps > 60 && resolutionFitsStream)) {
                    continue;
                }

                if (mayReduceRefreshRate() && refreshRateIsEqual && !isRefreshRateEqualMatch(candidate.getRefreshRate())) {
                    // If we had an equal refresh rate and this one is not, skip it. In min latency
                    // mode, we want to always prefer the highest frame rate even though it may cause
                    // microstuttering.
                    continue;
                }
                else if (refreshRateIsGood) {
                    // We've already got a good match, so if this one isn't also good, it's not
                    // worth considering at all.
                    if (!isRefreshRateGoodMatch(candidate.getRefreshRate())) {
                        continue;
                    }

                    if (mayReduceRefreshRate()) {
                        // User asked for the lowest possible refresh rate, so don't raise it if we
                        // have a good match already
                        if (candidate.getRefreshRate() > bestMode.getRefreshRate()) {
                            continue;
                        }
                    }
                    else {
                        // User asked for the highest possible refresh rate, so don't reduce it if we
                        // have a good match already
                        if (refreshRateReduced) {
                            continue;
                        }
                    }
                }
                else if (!isRefreshRateGoodMatch(candidate.getRefreshRate())) {
                    // We didn't have a good match and this match isn't good either, so just don't
                    // reduce the refresh rate.
                    if (refreshRateReduced) {
                        continue;
                    }
                } else {
                    // We didn't have a good match and this match is good. Prefer this refresh rate
                    // even if it reduces the refresh rate. Lowering the refresh rate can be beneficial
                    // when streaming a 60 FPS stream on a 90 Hz device. We want to select 60 Hz to
                    // match the frame rate even if the active display mode is 90 Hz.
                }

                bestMode = candidate;
                refreshRateIsGood = isRefreshRateGoodMatch(candidate.getRefreshRate());
                refreshRateIsEqual = isRefreshRateEqualMatch(candidate.getRefreshRate());
            }

            LimeLog.info("Best display mode: "+bestMode.getPhysicalWidth()+"x"+
                    bestMode.getPhysicalHeight()+"x"+bestMode.getRefreshRate());

            // Only apply new window layout parameters if we've actually changed the display mode
            if (display.getMode().getModeId() != bestMode.getModeId()) {
                // If we only changed refresh rate and we're on an OS that supports Surface.setFrameRate()
                // use that instead of using preferredDisplayModeId to avoid the possibility of triggering
                // bugs that can cause the system to switch from 4K60 to 4K24 on Chromecast 4K.
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                        display.getMode().getPhysicalWidth() != bestMode.getPhysicalWidth() ||
                        display.getMode().getPhysicalHeight() != bestMode.getPhysicalHeight()) {
                    // Apply the display mode change
                    windowLayoutParams.preferredDisplayModeId = bestMode.getModeId();
                    getWindow().setAttributes(windowLayoutParams);
                }
                else {
                    LimeLog.info("Using setFrameRate() instead of preferredDisplayModeId due to matching resolution");
                }
            }
            else {
                LimeLog.info("Current display mode is already the best display mode");
            }

            displayRefreshRate = bestMode.getRefreshRate();
        }
        // On L, we can at least tell the OS that we want a refresh rate
        else {
            float bestRefreshRate = display.getRefreshRate();
            for (float candidate : display.getSupportedRefreshRates()) {
                LimeLog.info("Examining refresh rate: "+candidate);

                if (candidate > bestRefreshRate) {
                    // Ensure the frame rate stays around 60 Hz for <= 60 FPS streams
                    if (prefConfig.fps <= 60) {
                        if (candidate >= 63) {
                            continue;
                        }
                    }

                    bestRefreshRate = candidate;
                }
            }

            LimeLog.info("Selected refresh rate: "+bestRefreshRate);
            windowLayoutParams.preferredRefreshRate = bestRefreshRate;
            displayRefreshRate = bestRefreshRate;

            // Apply the refresh rate change
            getWindow().setAttributes(windowLayoutParams);
        }

        // Until Marshmallow, we can't ask for a 4K display mode, so we'll
        // need to hint the OS to provide one.
        boolean aspectRatioMatch = false;
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
            // We'll calculate whether we need to scale by aspect ratio. If not, we'll use
            // setFixedSize so we can handle 4K properly. The only known devices that have
            // >= 4K screens have exactly 4K screens, so we'll be able to hit this good path
            // on these devices. On Marshmallow, we can start changing to 4K manually but no
            // 4K devices run 6.0 at the moment.
            Point screenSize = new Point(0, 0);
            display.getSize(screenSize);

            double screenAspectRatio = ((double)screenSize.y) / screenSize.x;
            double streamAspectRatio = ((double)prefConfig.height) / prefConfig.width;
            if (Math.abs(screenAspectRatio - streamAspectRatio) < 0.001) {
                LimeLog.info("Stream has compatible aspect ratio with output display");
                aspectRatioMatch = true;
            }
        }

        if (prefConfig.stretchVideo || aspectRatioMatch) {
            // Set the surface to the size of the video
            streamView.getHolder().setFixedSize(prefConfig.width, prefConfig.height);
            baseDesiredAspectRatio = 0.0;
        }
        else {
            // Set the surface to scale based on the aspect ratio of the stream
            baseDesiredAspectRatio = (double)prefConfig.width / (double)prefConfig.height;
        }
        updateStreamViewAspectRatio();

        // Set the desired refresh rate that will get passed into setFrameRate() later
        desiredRefreshRate = displayRefreshRate;

        if (getPackageManager().hasSystemFeature(PackageManager.FEATURE_TELEVISION) ||
                getPackageManager().hasSystemFeature(PackageManager.FEATURE_LEANBACK)) {
            // TVs may take a few moments to switch refresh rates, and we can probably assume
            // it will be eventually activated.
            // TODO: Improve this
            return displayRefreshRate;
        }
        else {
            // Use the lower of the current refresh rate and the selected refresh rate.
            // The preferred refresh rate may not actually be applied (ex: Battery Saver mode).
            return Math.min(getWindowManager().getDefaultDisplay().getRefreshRate(), displayRefreshRate);
        }
    }

    @SuppressLint("InlinedApi")
    private final Runnable hideSystemUi = new Runnable() {
            @Override
            public void run() {
                // TODO: Do we want to use WindowInsetsController here on R+ instead of
                // SYSTEM_UI_FLAG_IMMERSIVE_STICKY? They seem to do the same thing as of S...

                // In multi-window mode on N+, we need to drop our layout flags or we'll
                // be drawing underneath the system UI.
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && isInMultiWindowMode()) {
                    Game.this.getWindow().getDecorView().setSystemUiVisibility(
                            View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
                }
                else {
                    // Use immersive mode
                    Game.this.getWindow().getDecorView().setSystemUiVisibility(
                            View.SYSTEM_UI_FLAG_LAYOUT_STABLE |
                            View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION |
                            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN |
                            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION |
                            View.SYSTEM_UI_FLAG_FULLSCREEN |
                            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
                }
            }
    };

    private void hideSystemUi(int delay) {
        Handler h = getWindow().getDecorView().getHandler();
        if (h != null) {
            h.removeCallbacks(hideSystemUi);
            h.postDelayed(hideSystemUi, delay);
        }
    }

    @Override
    @TargetApi(Build.VERSION_CODES.N)
    public void onMultiWindowModeChanged(boolean isInMultiWindowMode) {
        super.onMultiWindowModeChanged(isInMultiWindowMode);

        // In multi-window, we don't want to use the full-screen layout
        // flag. It will cause us to collide with the system UI.
        // This function will also be called for PiP so we can cover
        // that case here too.
        if (isInMultiWindowMode) {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
            decoderRenderer.notifyVideoBackground();
        }
        else {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
            decoderRenderer.notifyVideoForeground();
        }

        // Correct the system UI visibility flags
        hideSystemUi(50);
    }

    @Override
    protected void onDestroy() {
        // A permission prompt can defer onStop cleanup, but destruction always ends the stream.
        if (connecting || connected) {
            stopConnection();
        }
        remoteMicrophone.setCapturing(false);
        dismissMicrophoneSettings();
        dismissTouchModeDialog();
        dismissKeyboardSettingsDialog();
        dismissScreenSettingsDialog();
        dismissExtrasSettingsDialog();
        if (velvetBridgeClient != null) {
            velvetBridgeClient.disconnect();
        }
        if (velvetAppControllerOverlay != null) {
            velvetAppControllerOverlay.dismiss();
        }
        if (velvetYouTubePipOverlay != null) {
            velvetYouTubePipOverlay.dismiss();
        }
        youtubeOverlayOpen = false;
        if (streamViewport != null && streamViewportLayoutListener != null) {
            streamViewport.removeOnLayoutChangeListener(streamViewportLayoutListener);
            streamViewportLayoutListener = null;
        }
        if (streamView != null) {
            streamView.removeCallbacks(showKeyboardFallbackRunnable);
            if (streamViewCursorLayoutListener != null) {
                streamView.removeOnLayoutChangeListener(streamViewCursorLayoutListener);
                streamViewCursorLayoutListener = null;
            }
        }
        if (legacyImeLayoutListener != null) {
            getWindow().getDecorView().getViewTreeObserver().removeOnGlobalLayoutListener(legacyImeLayoutListener);
            legacyImeLayoutListener = null;
        }
        super.onDestroy();

        if (controllerHandler != null) {
            controllerHandler.destroy();
        }
        if (keyboardTranslator != null) {
            InputManager inputManager = (InputManager) getSystemService(Context.INPUT_SERVICE);
            inputManager.unregisterInputDeviceListener(keyboardTranslator);
        }

        if (lowLatencyWifiLock != null) {
            lowLatencyWifiLock.release();
        }
        if (highPerfWifiLock != null) {
            highPerfWifiLock.release();
        }

        if (connectedToUsbDriverService) {
            // Unbind from the discovery service
            unbindService(usbDriverServiceConnection);
        }

        // Destroy the capture provider
        inputCaptureProvider.destroy();
    }

    @Override
    public void onBackPressed() {
        if (velvetAppControllerOverlay != null && velvetAppControllerOverlay.handleBackPressed()) {
            return;
        }
        if (streamKeyboardMenu == null || !streamKeyboardMenu.closeMenus()) {
            super.onBackPressed();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        streamActivityResumed = true;
        updateMicrophoneCapture();

        if (connected && !isFinishing()) {
            updateLocalCursorMode();
        }
    }

    @Override
    protected void onPause() {
        streamActivityResumed = false;
        updateMicrophoneCapture();
        disableLocalCursorMode();
        cancelActiveNativeTouches(true);

        if (isFinishing()) {
            // Stop any further input device notifications before we lose focus (and pointer capture)
            if (controllerHandler != null) {
                controllerHandler.stop();
            }

            // Ungrab input to prevent further input device notifications
            setInputGrabState(false);
        }

        super.onPause();
    }

    @Override
    protected void onStop() {
        super.onStop();

        if (requestingMicrophonePermission && !isFinishing()) {
            return;
        }

        SpinnerDialog.closeDialogs(this);
        Dialog.closeDialogs();

        if (virtualController != null) {
            virtualController.hide();
        }

        if (conn != null) {
            int videoFormat = decoderRenderer.getActiveVideoFormat();

            displayedFailureDialog = true;
            stopConnection();

            if (prefConfig.enableLatencyToast) {
                int averageEndToEndLat = decoderRenderer.getAverageEndToEndLatency();
                int averageDecoderLat = decoderRenderer.getAverageDecoderLatency();
                String message = null;
                if (averageEndToEndLat > 0) {
                    message = getResources().getString(R.string.conn_client_latency)+" "+averageEndToEndLat+" ms";
                    if (averageDecoderLat > 0) {
                        message += " ("+getResources().getString(R.string.conn_client_latency_hw)+" "+averageDecoderLat+" ms)";
                    }
                }
                else if (averageDecoderLat > 0) {
                    message = getResources().getString(R.string.conn_hardware_latency)+" "+averageDecoderLat+" ms";
                }

                // Add the video codec to the post-stream toast
                if (message != null) {
                    message += " [";

                    if ((videoFormat & MoonBridge.VIDEO_FORMAT_MASK_H264) != 0) {
                        message += "H.264";
                    }
                    else if ((videoFormat & MoonBridge.VIDEO_FORMAT_MASK_H265) != 0) {
                        message += "HEVC";
                    }
                    else if ((videoFormat & MoonBridge.VIDEO_FORMAT_MASK_AV1) != 0) {
                        message += "AV1";
                    }
                    else {
                        message += "UNKNOWN";
                    }

                    if ((videoFormat & MoonBridge.VIDEO_FORMAT_MASK_10BIT) != 0) {
                        message += " HDR";
                    }

                    message += "]";
                }

                if (message != null) {
                    Toast.makeText(this, message, Toast.LENGTH_LONG).show();
                }
            }

            // Clear the tombstone count if we terminated normally
            if (!reportedCrash && tombstonePrefs.getInt("CrashCount", 0) != 0) {
                tombstonePrefs.edit()
                        .putInt("CrashCount", 0)
                        .putInt("LastNotifiedCrashCount", 0)
                        .apply();
            }
        }

        finish();
    }

    private void setInputGrabState(boolean grab) {
        if (grab && spectatorMode) {
            return;
        }
        // Grab/ungrab the mouse cursor
        if (grab) {
            inputCaptureProvider.enableCapture();

            // Enabling capture may hide the cursor again, so
            // we will need to show it again.
            if (cursorVisible) {
                inputCaptureProvider.showCursor();
            }
        }
        else {
            inputCaptureProvider.disableCapture();
            releaseMenuModifiers();
        }

        // Grab/ungrab system keyboard shortcuts
        setMetaKeyCaptureState(grab);

        grabbedInput = grab;
    }

    private final Runnable toggleGrab = new Runnable() {
        @Override
        public void run() {
            setInputGrabState(!grabbedInput);
        }
    };

    // Returns true if the key stroke was consumed
    private boolean handleSpecialKeys(int androidKeyCode, boolean down) {
        int modifierMask = 0;
        int nonModifierKeyCode = KeyEvent.KEYCODE_UNKNOWN;

        if (androidKeyCode == KeyEvent.KEYCODE_CTRL_LEFT ||
            androidKeyCode == KeyEvent.KEYCODE_CTRL_RIGHT) {
            modifierMask = KeyboardPacket.MODIFIER_CTRL;
        }
        else if (androidKeyCode == KeyEvent.KEYCODE_SHIFT_LEFT ||
                 androidKeyCode == KeyEvent.KEYCODE_SHIFT_RIGHT) {
            modifierMask = KeyboardPacket.MODIFIER_SHIFT;
        }
        else if (androidKeyCode == KeyEvent.KEYCODE_ALT_LEFT ||
                 androidKeyCode == KeyEvent.KEYCODE_ALT_RIGHT) {
            modifierMask = KeyboardPacket.MODIFIER_ALT;
        }
        else if (androidKeyCode == KeyEvent.KEYCODE_META_LEFT ||
                androidKeyCode == KeyEvent.KEYCODE_META_RIGHT) {
            modifierMask = KeyboardPacket.MODIFIER_META;
        }
        else {
            nonModifierKeyCode = androidKeyCode;
        }

        if (down) {
            this.modifierFlags |= modifierMask;
        }
        else {
            this.modifierFlags &= ~modifierMask;
        }

        // Handle the special combos on the key up
        if (waitingForAllModifiersUp || specialKeyCode != KeyEvent.KEYCODE_UNKNOWN) {
            if (specialKeyCode == androidKeyCode) {
                // If this is a key up for the special key itself, eat that because the host never saw the original key down
                return true;
            }
            else if (modifierFlags != 0) {
                // While we're waiting for modifiers to come up, eat all key downs and allow all key ups to pass
                return down;
            }
            else {
                // When all modifiers are up, perform the special action
                switch (specialKeyCode) {
                    // Toggle input grab
                    case KeyEvent.KEYCODE_Z:
                        Handler h = getWindow().getDecorView().getHandler();
                        if (h != null) {
                            h.postDelayed(toggleGrab, 250);
                        }
                        break;

                    // Quit
                    case KeyEvent.KEYCODE_Q:
                        finish();
                        break;

                    // Toggle cursor visibility
                    case KeyEvent.KEYCODE_C:
                        if (!grabbedInput) {
                            inputCaptureProvider.enableCapture();
                            grabbedInput = true;
                        }
                        cursorVisible = !cursorVisible;
                        if (cursorVisible) {
                            inputCaptureProvider.showCursor();
                        } else {
                            inputCaptureProvider.hideCursor();
                        }
                        break;

                    default:
                        break;
                }

                // Reset special key state
                specialKeyCode = KeyEvent.KEYCODE_UNKNOWN;
                waitingForAllModifiersUp = false;
            }
        }
        // Check if Ctrl+Alt+Shift is down when a non-modifier key is pressed
        else if ((modifierFlags & (KeyboardPacket.MODIFIER_CTRL | KeyboardPacket.MODIFIER_ALT | KeyboardPacket.MODIFIER_SHIFT)) ==
                (KeyboardPacket.MODIFIER_CTRL | KeyboardPacket.MODIFIER_ALT | KeyboardPacket.MODIFIER_SHIFT) &&
                (down && nonModifierKeyCode != KeyEvent.KEYCODE_UNKNOWN)) {
            switch (androidKeyCode) {
                case KeyEvent.KEYCODE_Z:
                case KeyEvent.KEYCODE_Q:
                case KeyEvent.KEYCODE_C:
                    // Remember that a special key combo was activated, so we can consume all key
                    // events until the modifiers come up
                    specialKeyCode = androidKeyCode;
                    waitingForAllModifiersUp = true;
                    return true;

                default:
                    // This isn't a special combo that we consume on the client side
                    return false;
            }
        }

        // Not a special combo
        return false;
    }

    // We cannot simply use modifierFlags for all key event processing, because
    // some IMEs will not generate real key events for pressing Shift. Instead
    // they will simply send key events with isShiftPressed() returning true,
    // and we will need to send the modifier flag ourselves.
    private byte getModifierState(KeyEvent event) {
        // Start with the global modifier state to ensure we cover the case
        // detailed in https://github.com/moonlight-stream/moonlight-android/issues/840
        byte modifier = getModifierState();
        if (event.isShiftPressed()) {
            modifier |= KeyboardPacket.MODIFIER_SHIFT;
        }
        if (event.isCtrlPressed()) {
            modifier |= KeyboardPacket.MODIFIER_CTRL;
        }
        if (event.isAltPressed()) {
            modifier |= KeyboardPacket.MODIFIER_ALT;
        }
        if (event.isMetaPressed()) {
            modifier |= KeyboardPacket.MODIFIER_META;
        }
        return modifier;
    }

    private byte getModifierState() {
        return (byte) (modifierFlags | latchedModifiers);
    }

    private synchronized void toggleMenuModifier(StreamKeyboardMenu.Modifier modifier) {
        if (!connected) {
            return;
        }
        setMenuModifier(modifier, (latchedModifiers & modifier.mask) == 0);
        streamKeyboardMenu.setHeldModifiers(latchedModifiers);
    }

    private void setMenuModifier(StreamKeyboardMenu.Modifier modifier, boolean held) {
        if (held) {
            latchedModifiers |= modifier.mask;
        }
        else {
            latchedModifiers &= ~modifier.mask;
        }
        if ((sharedPhysicalModifiers & modifier.mask) == 0) {
            sendMenuKey(modifier.keyCode, held, getModifierState());
        }
    }

    private synchronized void releaseMenuModifiers() {
        if (latchedModifiers != 0) {
            for (StreamKeyboardMenu.Modifier modifier : StreamKeyboardMenu.Modifier.values()) {
                if ((latchedModifiers & modifier.mask) != 0) {
                    setMenuModifier(modifier, false);
                }
            }
            streamKeyboardMenu.setHeldModifiers(0);
        }
    }

    private void initTouchContexts() {
        for (int i = 0; i < touchContextMap.length; i++) {
            if (prefConfig.touchMode == PreferenceConfiguration.TouchMode.TRACKPAD) {
                RelativeTouchContext relativeTouchContext = new RelativeTouchContext(conn, i,
                        REFERENCE_HORIZ_RES, REFERENCE_VERT_RES,
                        streamView, prefConfig, localCursorView);
                relativeTouchContext.setLocalCursorEnabled(localCursorModeActive);
                touchContextMap[i] = relativeTouchContext;
            } else {
                touchContextMap[i] = new AbsoluteTouchContext(conn, i, streamView);
            }
        }
    }

    private void syncTouchContextsLocalCursorState() {
        for (TouchContext touchContext : touchContextMap) {
            if (touchContext instanceof RelativeTouchContext) {
                ((RelativeTouchContext) touchContext).setLocalCursorEnabled(localCursorModeActive);
            }
        }
    }

    private void sendLocalCursorPositionToHost() {
        if (conn == null || !connected || localCursorView == null) {
            return;
        }
        int refW = prefConfig.width > 0 ? prefConfig.width : (streamView != null ? streamView.getWidth() : 0);
        int refH = prefConfig.height > 0 ? prefConfig.height : (streamView != null ? streamView.getHeight() : 0);
        if (refW <= 0 || refH <= 0) {
            return;
        }
        refW = Math.min(refW, Short.MAX_VALUE);
        refH = Math.min(refH, Short.MAX_VALUE);
        short hostX = (short) Math.max(0, Math.min(refW, Math.round(localCursorView.getNormalizedX() * refW)));
        short hostY = (short) Math.max(0, Math.min(refH, Math.round(localCursorView.getNormalizedY() * refH)));
        conn.sendMousePosition(hostX, hostY, (short) refW, (short) refH);
    }

    static boolean shouldEnableLocalCursor(
            boolean connected,
            boolean spectatorMode,
            boolean hostSupportsLocalCursor,
            boolean showHostCursor,
            PreferenceConfiguration.TouchMode touchMode,
            boolean isHidingOverlays) {
        return connected && !spectatorMode &&
                hostSupportsLocalCursor &&
                !showHostCursor &&
                touchMode == PreferenceConfiguration.TouchMode.TRACKPAD &&
                !isHidingOverlays;
    }

    private void updateLocalCursorMode() {
        boolean shouldEnable = shouldEnableLocalCursor(
                connected,
                spectatorMode,
                hostSupportsLocalCursor,
                prefConfig.showHostCursor,
                prefConfig.touchMode,
                isHidingOverlays);

        boolean needsHostSync = connected && hostSupportsLocalCursor && !localCursorModeSyncedToHost;
        if (shouldEnable == localCursorModeActive && !needsHostSync) {
            syncTouchContextsLocalCursorState();
            return;
        }

        localCursorModeActive = shouldEnable;
        if (localCursorView != null) {
            localCursorView.setLocalCursorEnabled(shouldEnable);
        }
        syncTouchContextsLocalCursorState();

        if (conn != null && connected && hostSupportsLocalCursor) {
            int result = conn.sendLocalCursorMode(shouldEnable);
            localCursorModeSyncedToHost = (result == 0);
            if (shouldEnable) {
                sendLocalCursorPositionToHost();
            }
        }
    }

    private void disableLocalCursorMode() {
        boolean wasActive = localCursorModeActive;
        localCursorModeActive = false;
        if (localCursorView != null) {
            localCursorView.setLocalCursorEnabled(false);
        }
        syncTouchContextsLocalCursorState();
        if ((wasActive || !localCursorModeSyncedToHost) && conn != null && connected && hostSupportsLocalCursor) {
            int result = conn.sendLocalCursorMode(false);
            localCursorModeSyncedToHost = (result == 0);
        }
    }

    private void dismissTouchModeDialog() {
        if (touchModeDialog != null && touchModeDialog.isShowing()) {
            touchModeDialog.dismiss();
        }
        touchModeDialog = null;
    }

    private void dismissKeyboardSettingsDialog() {
        if (keyboardSettingsDialog != null && keyboardSettingsDialog.isShowing()) {
            keyboardSettingsDialog.dismiss();
        }
        keyboardSettingsDialog = null;
    }

    private void dismissScreenSettingsDialog() {
        if (screenSettingsDialog != null && screenSettingsDialog.isShowing()) {
            screenSettingsDialog.dismiss();
        }
        screenSettingsDialog = null;
    }

    private void dismissExtrasSettingsDialog() {
        if (extrasSettingsDialog != null && extrasSettingsDialog.isShowing()) {
            extrasSettingsDialog.dismiss();
        }
        extrasSettingsDialog = null;
    }

    private void showMicrophoneSettings() {
        dismissMicrophoneSettings();
        microphoneSettingsDialog = new MicrophoneSettingsDialog(this, microphoneGain,
                new MicrophoneSettingsDialog.Listener() {
                    @Override
                    public void onEnabledChanged(boolean enabled) {
                        microphoneError = 0;
                        if (enabled && !hasMicrophonePermission()) {
                            requestingMicrophonePermission = true;
                            updateMicrophoneCapture();
                            ActivityCompat.requestPermissions(Game.this,
                                    new String[]{Manifest.permission.RECORD_AUDIO}, REQUEST_STREAM_MICROPHONE);
                        } else {
                            microphoneEnabled = enabled;
                            updateMicrophoneCapture();
                        }
                    }

                    @Override
                    public void onMutedChanged(boolean muted) {
                        microphoneMuted = muted;
                        updateMicrophoneCapture();
                    }

                    @Override
                    public void onGainChanged(int gain) {
                        microphoneGain = gain;
                        remoteMicrophone.setGain(gain);
                    }

                    @Override
                    public void onExportDiagnostics() {
                        String versionName = null;
                        try {
                            versionName = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
                        } catch (PackageManager.NameNotFoundException ignored) {
                        }
                        WebRtcMicDiagnostics.exportAndShare(Game.this, versionName, remoteMicrophone.getDiagnostics());
                    }
                }, closedDialog -> {
                    if (microphoneSettingsDialog == closedDialog) {
                        microphoneSettingsDialog = null;
                        hideSystemUi(100);
                    }
                });
        updateMicrophoneCapture();
        microphoneSettingsDialog.show();
    }

    private void dismissMicrophoneSettings() {
        if (microphoneSettingsDialog != null) {
            microphoneSettingsDialog.dismiss();
            microphoneSettingsDialog = null;
        }
    }

    private boolean hasMicrophonePermission() {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED;
    }

    private void updateMicrophoneCapture() {
        boolean supported = connected && hostSupportsMicrophone;
        if (microphoneEnabled && !hasMicrophonePermission()) {
            microphoneEnabled = false;
            microphoneError = R.string.stream_microphone_permission;
        }
        boolean sessionActive = supported && microphoneEnabled && streamActivityResumed && !isHidingOverlays;
        remoteMicrophone.setMuted(microphoneMuted);
        remoteMicrophone.setCapturing(sessionActive);

        boolean transmitting = sessionActive && !microphoneMuted;
        int summary = R.string.stream_microphone_off;
        int status = requestingMicrophonePermission ? R.string.stream_microphone_permission : microphoneError;
        if (!supported) {
            summary = R.string.stream_microphone_unavailable_short;
            status = R.string.stream_microphone_unavailable;
        } else if (microphoneEnabled && microphoneMuted) {
            summary = R.string.stream_microphone_muted;
        } else if (transmitting) {
            if (remoteMicrophone.isUsingWebRtc()) {
                summary = remoteMicrophone.isWebRtcConnected()
                        ? R.string.stream_microphone_connected
                        : R.string.stream_microphone_connecting;
            } else {
                summary = R.string.stream_microphone_on;
            }
        }
        if (streamKeyboardMenu != null) {
            streamKeyboardMenu.setMicrophoneSummary(summary);
        }
        if (microphoneSettingsDialog != null) {
            microphoneSettingsDialog.update(supported, microphoneEnabled, microphoneMuted,
                    requestingMicrophonePermission, status == 0 ? summary : status);
        }
    }

    private void onMicrophoneCaptureError() {
        if (!connected || !microphoneEnabled || remoteMicrophone.isRequested()) {
            return;
        }
        microphoneEnabled = false;
        microphoneError = R.string.stream_microphone_error;
        updateMicrophoneCapture();
        if (microphoneSettingsDialog == null && streamActivityResumed) {
            Toast.makeText(this, microphoneError, Toast.LENGTH_LONG).show();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions,
                                           @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_STREAM_MICROPHONE && requestingMicrophonePermission) {
            requestingMicrophonePermission = false;
            microphoneEnabled = !isFinishing() && connected && hostSupportsMicrophone && hasMicrophonePermission();
            microphoneError = microphoneEnabled ? 0 : R.string.stream_microphone_permission;
            updateMicrophoneCapture();
        }
    }

    private void syncHostClipboardMode() {
        if (!spectatorMode && conn != null && connected && hostSupportsClipboardSync && prefConfig != null) {
            conn.sendClipboardSyncMode(prefConfig.syncClipboard);
        }
    }

    private void setupKeyboardPreviewAndImeTracking() {
        keyboardPreviewBar = new StreamKeyboardPreviewBar(this, new StreamKeyboardPreviewBar.Listener() {
            @Override
            public void onHideKeyboard() {
                closeKeyboardSession();
            }

            @Override
            public void onSendComposedText(String text) {
                sendComposedTextToPc(text);
            }

            @Override
            public void onImmediateBackspace() {
                if (connected) {
                    pressMenuKey(KeyEvent.KEYCODE_DEL, getModifierState());
                }
            }

            @Override
            public void onImmediateEnter() {
                if (connected) {
                    pressMenuKey(KeyEvent.KEYCODE_ENTER, getModifierState());
                }
            }
        });
        keyboardPreviewBar.setVisibility(View.GONE);
        keyboardPreviewBar.setTranslationZ(getResources().getDisplayMetrics().density * 2f);
        FrameLayout.LayoutParams previewParams = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        rootOverlayContainer.addView(keyboardPreviewBar, previewParams);

        keyboardPreviewBar.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int left, int top, int right, int bottom,
                                       int oldLeft, int oldTop, int oldRight, int oldBottom) {
                if (keyboardSessionActive || imeVisible) {
                    updateStreamViewportForKeyboard();
                }
            }
        });

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            ViewCompat.setOnApplyWindowInsetsListener(rootOverlayContainer, new OnApplyWindowInsetsListener() {
                @NonNull
                @Override
                public WindowInsetsCompat onApplyWindowInsets(@NonNull View v, @NonNull WindowInsetsCompat windowInsets) {
                    int imeBottom = windowInsets.getInsets(WindowInsetsCompat.Type.ime()).bottom;
                    Insets visibleEdges = windowInsets.getInsets(
                            WindowInsetsCompat.Type.systemBars() |
                                    WindowInsetsCompat.Type.displayCutout() |
                                    WindowInsetsCompat.Type.ime());
                    Insets visibleNav = windowInsets.getInsets(WindowInsetsCompat.Type.navigationBars());
                    Insets stableNav = windowInsets.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.navigationBars());
                    int leftInset = Math.max(visibleEdges.left, stableNav.left);
                    int rightInset = Math.max(visibleEdges.right, stableNav.right);
                    int navBottom = Math.max(visibleNav.bottom, stableNav.bottom);
                    handleKeyboardInsetsChanged(imeBottom, leftInset, rightInset, navBottom);
                    return windowInsets;
                }
            });
            ViewCompat.requestApplyInsets(rootOverlayContainer);
        } else {
            final View decorView = getWindow().getDecorView();
            legacyImeLayoutListener = new ViewTreeObserver.OnGlobalLayoutListener() {
                private final Rect visibleFrame = new Rect();
                private int lastLegacyImeBottom = -1;
                private int lastLegacyLeftInset = -1;
                private int lastLegacyRightInset = -1;
                private int lastLegacyNavBottom = -1;

                @Override
                public void onGlobalLayout() {
                    decorView.getWindowVisibleDisplayFrame(visibleFrame);
                    int screenHeight = decorView.getHeight();
                    int diff = screenHeight - visibleFrame.bottom;
                    int imeBottom = diff > screenHeight * 0.15f ? diff : 0;
                    int leftInset = Math.max(0, visibleFrame.left);
                    int rightInset = Math.max(0, decorView.getWidth() - visibleFrame.right);
                    int navBottom = imeBottom == 0 ? Math.max(0, diff) : 0;
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                        android.view.WindowInsets rootInsets = decorView.getRootWindowInsets();
                        if (rootInsets != null) {
                            leftInset = Math.max(leftInset, rootInsets.getStableInsetLeft());
                            rightInset = Math.max(rightInset, rootInsets.getStableInsetRight());
                            navBottom = Math.max(navBottom, rootInsets.getStableInsetBottom());
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && rootInsets.getDisplayCutout() != null) {
                                leftInset = Math.max(leftInset, rootInsets.getDisplayCutout().getSafeInsetLeft());
                                rightInset = Math.max(rightInset, rootInsets.getDisplayCutout().getSafeInsetRight());
                            }
                        }
                    }
                    if (imeBottom != lastLegacyImeBottom ||
                            leftInset != lastLegacyLeftInset ||
                            rightInset != lastLegacyRightInset ||
                            navBottom != lastLegacyNavBottom) {
                        lastLegacyImeBottom = imeBottom;
                        lastLegacyLeftInset = leftInset;
                        lastLegacyRightInset = rightInset;
                        lastLegacyNavBottom = navBottom;
                        handleKeyboardInsetsChanged(imeBottom, leftInset, rightInset, navBottom);
                    }
                }
            };
            decorView.getViewTreeObserver().addOnGlobalLayoutListener(legacyImeLayoutListener);
        }
    }

    private void handleKeyboardInsetsChanged(int imeBottom, int leftInset, int rightInset, int navBottom) {
        currentPreviewLeftInset = Math.max(0, leftInset);
        currentPreviewRightInset = Math.max(0, rightInset);
        currentNavBottomInset = Math.max(0, navBottom);
        if (keyboardPreviewBar != null) {
            keyboardPreviewBar.setHorizontalInsets(currentPreviewLeftInset, currentPreviewRightInset);
        }
        handleImeHeightChanged(imeBottom);
    }

    private void handleImeHeightChanged(int imeBottom) {
        currentImeBottom = Math.max(0, imeBottom);
        boolean nowVisible = currentImeBottom > 0;

        if (nowVisible) {
            imeVisible = true;
            imeHasBeenVisibleInSession = true;
            if (!keyboardSessionActive) {
                keyboardSessionActive = true;
                keyboardPreviewBar.clearText();
            }
            keyboardPreviewBar.setInputMode(prefConfig.keyboardInputMode);
            if (keyboardPreviewBar.getVisibility() != View.VISIBLE) {
                keyboardPreviewBar.setVisibility(View.VISIBLE);
            }
            updateStreamViewportForKeyboard();
        } else {
            imeVisible = false;
            if (imeHasBeenVisibleInSession) {
                onKeyboardClosed();
            } else if (keyboardSessionActive) {
                updateStreamViewportForKeyboard();
            }
        }
    }

    private void updateStreamViewportForKeyboard() {
        if (keyboardPreviewBar == null || streamViewport == null) {
            return;
        }
        int previewHeight = keyboardPreviewBar.getVisibility() == View.VISIBLE
                ? keyboardPreviewBar.getHeight()
                : 0;

        keyboardPreviewBar.setHorizontalInsets(currentPreviewLeftInset, currentPreviewRightInset);
        int previewBottomMargin = Math.max(currentImeBottom, currentNavBottomInset);

        FrameLayout.LayoutParams previewLp = (FrameLayout.LayoutParams) keyboardPreviewBar.getLayoutParams();
        if (previewLp.bottomMargin != previewBottomMargin) {
            previewLp.bottomMargin = previewBottomMargin;
            keyboardPreviewBar.setLayoutParams(previewLp);
        }

        int viewportBottomMargin = (keyboardSessionActive || imeVisible)
                ? previewBottomMargin + previewHeight
                : 0;
        FrameLayout.LayoutParams viewportLp = (FrameLayout.LayoutParams) streamViewport.getLayoutParams();
        if (viewportLp.bottomMargin != viewportBottomMargin) {
            viewportLp.bottomMargin = viewportBottomMargin;
            streamViewport.setLayoutParams(viewportLp);
        }

        if (keyboardSessionActive || imeVisible) {
            updateStreamViewAspectRatio();
        }

        if (streamKeyboardMenu != null) {
            streamKeyboardMenu.setExtraBottomInset(viewportBottomMargin);
        }
        if (streamZoomController != null) {
            streamViewport.post(new Runnable() {
                @Override
                public void run() {
                    recenterOrReclampZoom();
                }
            });
        }
    }

    private void openKeyboardSession() {
        keyboardSessionActive = true;
        imeHasBeenVisibleInSession = false;
        touchLockedTouchesCancelled = false;
        keyboardPreviewBar.clearText();
        keyboardPreviewBar.setInputMode(prefConfig.keyboardInputMode);
        keyboardPreviewBar.setVisibility(View.VISIBLE);
        if (rootOverlayContainer != null) {
            ViewCompat.requestApplyInsets(rootOverlayContainer);
        }
        updateStreamViewportForKeyboard();

        if (prefConfig.keyboardOrientation == PreferenceConfiguration.KeyboardOrientation.PORTRAIT &&
                getResources().getConfiguration().orientation != Configuration.ORIENTATION_PORTRAIT) {
            keyboardPortraitOverride = true;
            pendingShowKeyboardAfterRotation = true;
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT);
            streamView.removeCallbacks(showKeyboardFallbackRunnable);
            streamView.postDelayed(showKeyboardFallbackRunnable, 400);
        } else {
            if (prefConfig.keyboardOrientation == PreferenceConfiguration.KeyboardOrientation.PORTRAIT) {
                keyboardPortraitOverride = true;
            }
            showSoftKeyboardForCurrentMode();
        }
    }

    private void showSoftKeyboardForCurrentMode() {
        final View targetView = (prefConfig.keyboardInputMode == PreferenceConfiguration.KeyboardInputMode.COMPOSE &&
                keyboardPreviewBar != null)
                ? keyboardPreviewBar.getComposeEditText()
                : streamView;
        targetView.setFocusableInTouchMode(true);
        targetView.requestFocus();
        targetView.post(new Runnable() {
            @Override
            public void run() {
                InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
                if (imm != null) {
                    imm.showSoftInput(targetView, InputMethodManager.SHOW_IMPLICIT);
                }
            }
        });
    }

    private void closeKeyboardSession() {
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) {
            View focusView = getCurrentFocus();
            if (focusView == null) {
                focusView = streamView;
            }
            imm.hideSoftInputFromWindow(focusView.getWindowToken(), 0);
        }
        onKeyboardClosed();
    }

    private void onKeyboardClosed() {
        keyboardSessionActive = false;
        imeHasBeenVisibleInSession = false;
        pendingShowKeyboardAfterRotation = false;
        touchLockedTouchesCancelled = false;
        streamView.removeCallbacks(showKeyboardFallbackRunnable);

        if (keyboardPreviewBar != null) {
            keyboardPreviewBar.clearText();
            keyboardPreviewBar.setVisibility(View.GONE);
        }
        if (streamViewport != null) {
            FrameLayout.LayoutParams viewportLp = (FrameLayout.LayoutParams) streamViewport.getLayoutParams();
            if (viewportLp.bottomMargin != 0) {
                viewportLp.bottomMargin = 0;
                streamViewport.setLayoutParams(viewportLp);
            }
        }
        updateStreamViewAspectRatio();
        streamView.requestFocus();

        if (streamKeyboardMenu != null) {
            streamKeyboardMenu.setExtraBottomInset(0);
        }
        if (streamZoomController != null && streamViewport != null) {
            if (!prefConfig.allowScreenZoom) {
                streamZoomController.reset();
            } else {
                streamViewport.post(new Runnable() {
                    @Override
                    public void run() {
                        recenterOrReclampZoom();
                    }
                });
            }
        }
        if (keyboardPortraitOverride) {
            keyboardPortraitOverride = false;
            setPreferredOrientationForCurrentDisplay();
        }
        hideSystemUi(150);
    }

    private void sendComposedTextToPc(String text) {
        if (!connected || conn == null || text == null || text.isEmpty()) {
            return;
        }
        String[] lines = text.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            if (!lines[i].isEmpty()) {
                handleTextInput(lines[i]);
            }
            if (i < lines.length - 1) {
                pressMenuKey(KeyEvent.KEYCODE_ENTER, (byte) 0);
            }
        }
    }

    private void applyTouchMode(PreferenceConfiguration.TouchMode mode) {
        if (mode == null) {
            return;
        }
        for (TouchContext touchContext : touchContextMap) {
            if (touchContext != null) {
                touchContext.cancelTouch();
                touchContext.setPointerCount(0);
            }
        }
        if (prefConfig.touchMode == PreferenceConfiguration.TouchMode.NATIVE_TOUCH &&
                mode != PreferenceConfiguration.TouchMode.NATIVE_TOUCH) {
            cancelActiveNativeTouches(true);
        }

        PreferenceConfiguration.writeTouchMode(this, mode);
        prefConfig.touchMode = mode;
        prefConfig.touchscreenTrackpad = (mode == PreferenceConfiguration.TouchMode.TRACKPAD);
        initTouchContexts();
        updateLocalCursorMode();

        if (streamZoomController != null) {
            streamZoomController.cancelFreePinch();
            if (mode == PreferenceConfiguration.TouchMode.TRACKPAD &&
                    streamZoomController.isZoomed() &&
                    localCursorView != null) {
                streamZoomController.centerOnNormalizedPoint(
                        (float) localCursorView.getNormalizedX(),
                        (float) localCursorView.getNormalizedY());
            }
        }

        if (streamKeyboardMenu != null) {
            streamKeyboardMenu.setTouchMode(mode, prefConfig.showHostCursor);
        }
        String modeLabel = getString(TouchModeDialog.getShortLabelRes(mode));
        displayTransientMessage(getString(R.string.stream_touch_mode_changed, modeLabel));
    }

    private void hideStreamKeyboardMenu() {
        dismissMicrophoneSettings();
        dismissTouchModeDialog();
        dismissKeyboardSettingsDialog();
        dismissScreenSettingsDialog();
        dismissExtrasSettingsDialog();
        if (keyboardSessionActive || imeVisible) {
            closeKeyboardSession();
        }
        releaseMenuModifiers();
        if (streamKeyboardMenu != null) {
            streamKeyboardMenu.closeMenus();
            streamKeyboardMenu.setVisibility(View.GONE);
        }
    }

    private synchronized void sendControlShortcut(int keyCode) {
        if (!connected) {
            return;
        }
        byte previousModifiers = getModifierState();
        byte shortcutModifiers = (byte) (previousModifiers | KeyboardPacket.MODIFIER_CTRL);
        boolean pressControl = previousModifiers != shortcutModifiers;
        if (pressControl) {
            sendMenuKey(KeyEvent.KEYCODE_CTRL_LEFT, true, shortcutModifiers);
        }
        pressMenuKey(keyCode, shortcutModifiers);
        if (pressControl) {
            sendMenuKey(KeyEvent.KEYCODE_CTRL_LEFT, false, previousModifiers);
        }
    }

    private void pressMenuKey(int keyCode, byte modifiers) {
        sendMenuKey(keyCode, true, modifiers);
        sendMenuKey(keyCode, false, modifiers);
    }

    private void sendMenuKey(int keyCode, boolean down, byte modifiers) {
        short translated = keyboardTranslator.translate(keyCode, KeyCharacterMap.VIRTUAL_KEYBOARD);
        if (translated != 0) {
            conn.sendKeyboardInput(translated, down ? KeyboardPacket.KEY_DOWN : KeyboardPacket.KEY_UP,
                    modifiers, (byte) 0);
        }
    }

    private synchronized void sendKeyboardEvent(int keyCode, short translated, boolean down,
                                                byte modifiers, byte flags) {
        int sharedMask = StreamKeyboardMenu.Modifier.maskForKey(keyCode);
        if (down) {
            sharedPhysicalModifiers |= sharedMask;
        }
        else {
            sharedPhysicalModifiers &= ~sharedMask;
        }
        if ((latchedModifiers & sharedMask) == 0) {
            conn.sendKeyboardInput(translated, down ? KeyboardPacket.KEY_DOWN : KeyboardPacket.KEY_UP,
                    modifiers, flags);
        }
    }

    private int getSoftKeyboardCharacter(KeyEvent event) {
        if ((event.getFlags() & KeyEvent.FLAG_SOFT_KEYBOARD) == 0 ||
                event.isCtrlPressed() || event.isAltPressed() || event.isMetaPressed()) {
            return 0;
        }

        int codePoint = event.getUnicodeChar();
        return Character.isValidCodePoint(codePoint) && !Character.isISOControl(codePoint) ? codePoint : 0;
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        return handleKeyDown(event) || super.onKeyDown(keyCode, event);
    }

    @Override
    public boolean handleKeyDown(KeyEvent event) {
        if (spectatorMode) {
            return false;
        }
        // Pass-through virtual navigation keys
        if ((event.getFlags() & KeyEvent.FLAG_VIRTUAL_HARD_KEY) != 0) {
            return false;
        }

        // Handle a synthetic back button event that some Android OS versions
        // create as a result of a right-click. This event WILL repeat if
        // the right mouse button is held down, so we ignore those.
        int eventSource = event.getSource();
        if ((eventSource == InputDevice.SOURCE_MOUSE ||
                eventSource == InputDevice.SOURCE_MOUSE_RELATIVE) &&
                event.getKeyCode() == KeyEvent.KEYCODE_BACK) {

            // Send the right mouse button event if mouse back and forward
            // are disabled. If they are enabled, handleMotionEvent() will take
            // care of this.
            if (!prefConfig.mouseNavButtons) {
                conn.sendMouseButtonDown(MouseButtonPacket.BUTTON_RIGHT);
            }

            // Always return true, otherwise the back press will be propagated
            // up to the parent and finish the activity.
            return true;
        }

        boolean handled = false;

        if (ControllerHandler.isGameControllerDevice(event.getDevice())) {
            // Always try the controller handler first, unless it's an alphanumeric keyboard device.
            // Otherwise, controller handler will eat keyboard d-pad events.
            handled = controllerHandler.handleButtonDown(event);
        }

        // Try the keyboard handler if it wasn't handled as a game controller
        if (!handled) {
            if (keyboardPreviewBar != null && keyboardPreviewBar.isComposeFocused()) {
                return false;
            }
            // Let this method take duplicate key down events
            if (handleSpecialKeys(event.getKeyCode(), true)) {
                return true;
            }

            // Pass through keyboard input if we're not grabbing
            if (!grabbedInput) {
                return false;
            }

            // Some IMEs still send printable text as key events. Use the character selected
            // on Android so it is independent of the host's physical keyboard layout.
            int softKeyboardCharacter = getSoftKeyboardCharacter(event);
            if (softKeyboardCharacter != 0) {
                return handleTextInput(new String(Character.toChars(softKeyboardCharacter)));
            }

            // We'll send it as a raw key event if we have a key mapping, otherwise we'll send it
            // as UTF-8 text (if it's a printable character).
            short translated = keyboardTranslator.translate(event.getKeyCode(), event.getDeviceId());
            if (translated == 0) {
                // Make sure it has a valid Unicode representation and it's not a dead character
                // (which we don't support). If those are true, we can send it as UTF-8 text.
                //
                // NB: We need to be sure this happens before the getRepeatCount() check because
                // UTF-8 events don't auto-repeat on the host side.
                int unicodeChar = event.getUnicodeChar();
                if ((unicodeChar & KeyCharacterMap.COMBINING_ACCENT) == 0 && (unicodeChar & KeyCharacterMap.COMBINING_ACCENT_MASK) != 0) {
                    return handleTextInput(new String(Character.toChars(unicodeChar)));
                }

                return false;
            }

            // Eat repeat down events
            if (event.getRepeatCount() > 0) {
                return true;
            }

            if (keyboardPreviewBar != null &&
                    (keyboardSessionActive || imeVisible) &&
                    prefConfig.keyboardInputMode == PreferenceConfiguration.KeyboardInputMode.INSTANT) {
                if (event.getKeyCode() == KeyEvent.KEYCODE_DEL) {
                    keyboardPreviewBar.backspaceInstantText();
                } else if (event.getKeyCode() == KeyEvent.KEYCODE_ENTER ||
                        event.getKeyCode() == KeyEvent.KEYCODE_NUMPAD_ENTER) {
                    keyboardPreviewBar.appendInstantText("\n");
                }
            }

            sendKeyboardEvent(event.getKeyCode(), translated, true, getModifierState(event),
                    keyboardTranslator.hasNormalizedMapping(event.getKeyCode(), event.getDeviceId()) ? 0 : MoonBridge.SS_KBE_FLAG_NON_NORMALIZED);
        }

        return true;
    }

    @Override
    public boolean onKeyUp(int keyCode, KeyEvent event) {
        return handleKeyUp(event) || super.onKeyUp(keyCode, event);
    }

    @Override
    public boolean handleKeyUp(KeyEvent event) {
        if (spectatorMode) {
            return false;
        }
        // Pass-through virtual navigation keys
        if ((event.getFlags() & KeyEvent.FLAG_VIRTUAL_HARD_KEY) != 0) {
            return false;
        }

        // Handle a synthetic back button event that some Android OS versions
        // create as a result of a right-click.
        int eventSource = event.getSource();
        if ((eventSource == InputDevice.SOURCE_MOUSE ||
                eventSource == InputDevice.SOURCE_MOUSE_RELATIVE) &&
                event.getKeyCode() == KeyEvent.KEYCODE_BACK) {

            // Send the right mouse button event if mouse back and forward
            // are disabled. If they are enabled, handleMotionEvent() will take
            // care of this.
            if (!prefConfig.mouseNavButtons) {
                conn.sendMouseButtonUp(MouseButtonPacket.BUTTON_RIGHT);
            }

            // Always return true, otherwise the back press will be propagated
            // up to the parent and finish the activity.
            return true;
        }

        boolean handled = false;
        if (ControllerHandler.isGameControllerDevice(event.getDevice())) {
            // Always try the controller handler first, unless it's an alphanumeric keyboard device.
            // Otherwise, controller handler will eat keyboard d-pad events.
            handled = controllerHandler.handleButtonUp(event);
        }

        // Try the keyboard handler if it wasn't handled as a game controller
        if (!handled) {
            if (keyboardPreviewBar != null && keyboardPreviewBar.isComposeFocused()) {
                return false;
            }
            if (handleSpecialKeys(event.getKeyCode(), false)) {
                return true;
            }

            // Pass through keyboard input if we're not grabbing
            if (!grabbedInput) {
                return false;
            }

            if (getSoftKeyboardCharacter(event) != 0) {
                return true;
            }

            short translated = keyboardTranslator.translate(event.getKeyCode(), event.getDeviceId());
            if (translated == 0) {
                // If we sent this event as UTF-8 on key down, also report that it was handled
                // when we get the key up event for it.
                int unicodeChar = event.getUnicodeChar();
                return (unicodeChar & KeyCharacterMap.COMBINING_ACCENT) == 0 && (unicodeChar & KeyCharacterMap.COMBINING_ACCENT_MASK) != 0;
            }

            sendKeyboardEvent(event.getKeyCode(), translated, false, getModifierState(event),
                    keyboardTranslator.hasNormalizedMapping(event.getKeyCode(), event.getDeviceId()) ? 0 : MoonBridge.SS_KBE_FLAG_NON_NORMALIZED);
        }

        return true;
    }

    @Override
    public boolean onKeyMultiple(int keyCode, int repeatCount, KeyEvent event) {
        return handleKeyMultiple(event) || super.onKeyMultiple(keyCode, repeatCount, event);
    }

    private boolean handleKeyMultiple(KeyEvent event) {
        if (spectatorMode) {
            return false;
        }
        // We can receive keys from a software keyboard that don't correspond to any existing
        // KEYCODE value. Android will give those to us as an ACTION_MULTIPLE KeyEvent.
        //
        // Despite the fact that the Android docs say this is unused since API level 29, these
        // events are still sent as of Android 13 for the above case.
        //
        // For other cases of ACTION_MULTIPLE, we will not report those as handled so hopefully
        // they will be passed to us again as regular singular key events.
        if (event.getKeyCode() != KeyEvent.KEYCODE_UNKNOWN || event.getCharacters() == null) {
            return false;
        }

        return handleTextInput(event.getCharacters());
    }

    @Override
    public boolean handleTextInput(String text) {
        if (!grabbedInput || conn == null || text.isEmpty()) {
            return false;
        }

        if (keyboardPreviewBar != null &&
                (keyboardSessionActive || imeVisible) &&
                prefConfig.keyboardInputMode == PreferenceConfiguration.KeyboardInputMode.INSTANT) {
            keyboardPreviewBar.appendInstantText(text);
        }

        // The Android IME can commit letters without emitting key events. With a
        // menu modifier held, send mappable text as keys so the host can apply it.
        if (latchedModifiers != 0) {
            KeyEvent[] events = KeyCharacterMap.load(KeyCharacterMap.VIRTUAL_KEYBOARD).getEvents(text.toCharArray());
            if (events != null) {
                for (KeyEvent event : events) {
                    int keyCode = event.getKeyCode();
                    if ((getModifierState() & StreamKeyboardMenu.Modifier.maskForKey(keyCode)) == 0) {
                        sendMenuKey(keyCode, event.getAction() == KeyEvent.ACTION_DOWN, getModifierState(event));
                    }
                }
                return true;
            }
        }
        conn.sendUtf8Text(text);
        return true;
    }

    private TouchContext getTouchContext(int actionIndex)
    {
        if (actionIndex < touchContextMap.length) {
            return touchContextMap[actionIndex];
        }
        else {
            return null;
        }
    }

    @Override
    public void toggleKeyboard() {
        LimeLog.info("Toggling keyboard overlay");
        if (keyboardSessionActive || imeVisible) {
            closeKeyboardSession();
        } else {
            openKeyboardSession();
        }
    }

    private byte getLiTouchTypeFromEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN:
                return MoonBridge.LI_TOUCH_EVENT_DOWN;

            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_POINTER_UP:
                if ((event.getFlags() & MotionEvent.FLAG_CANCELED) != 0) {
                    return MoonBridge.LI_TOUCH_EVENT_CANCEL;
                }
                else {
                    return MoonBridge.LI_TOUCH_EVENT_UP;
                }

            case MotionEvent.ACTION_MOVE:
                return MoonBridge.LI_TOUCH_EVENT_MOVE;

            case MotionEvent.ACTION_CANCEL:
                // ACTION_CANCEL applies to *all* pointers in the gesture, so it maps to CANCEL_ALL
                // rather than CANCEL. For a single pointer cancellation, that's indicated via
                // FLAG_CANCELED on a ACTION_POINTER_UP.
                // https://developer.android.com/develop/ui/views/touch-and-input/gestures/multi
                return MoonBridge.LI_TOUCH_EVENT_CANCEL_ALL;

            case MotionEvent.ACTION_HOVER_ENTER:
            case MotionEvent.ACTION_HOVER_MOVE:
                return MoonBridge.LI_TOUCH_EVENT_HOVER;

            case MotionEvent.ACTION_HOVER_EXIT:
                return MoonBridge.LI_TOUCH_EVENT_HOVER_LEAVE;

            case MotionEvent.ACTION_BUTTON_PRESS:
            case MotionEvent.ACTION_BUTTON_RELEASE:
                return MoonBridge.LI_TOUCH_EVENT_BUTTON_ONLY;

            default:
               return -1;
        }
    }


    private float[] getStreamViewRelativeNormalizedXY(View view, MotionEvent event, int pointerIndex, boolean unused) {
        float normalizedX = event.getX(pointerIndex);
        float normalizedY = event.getY(pointerIndex);

        if (streamView.getWidth() <= 0 || streamView.getHeight() <= 0) {
            return new float[] { 0.0f, 0.0f };
        }

        // For the containing background view, convert viewport coordinates into
        // StreamView-local coordinates (accounting for zoom scale/translation).
        if (view != streamView) {
            normalizedX = mapViewportXToStreamView(normalizedX);
            normalizedY = mapViewportYToStreamView(normalizedY);
        }

        normalizedX = Math.max(normalizedX, 0.0f);
        normalizedY = Math.max(normalizedY, 0.0f);

        normalizedX = Math.min(normalizedX, streamView.getWidth());
        normalizedY = Math.min(normalizedY, streamView.getHeight());

        normalizedX /= streamView.getWidth();
        normalizedY /= streamView.getHeight();

        return new float[] { normalizedX, normalizedY };
    }

    private static float normalizeValueInRange(float value, InputDevice.MotionRange range) {
        return (value - range.getMin()) / range.getRange();
    }

    private static float getPressureOrDistance(MotionEvent event, int pointerIndex) {
        InputDevice dev = event.getDevice();
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_HOVER_ENTER:
            case MotionEvent.ACTION_HOVER_MOVE:
            case MotionEvent.ACTION_HOVER_EXIT:
                // Hover events report distance
                if (dev != null) {
                    InputDevice.MotionRange distanceRange = dev.getMotionRange(MotionEvent.AXIS_DISTANCE, event.getSource());
                    if (distanceRange != null) {
                        return normalizeValueInRange(event.getAxisValue(MotionEvent.AXIS_DISTANCE, pointerIndex), distanceRange);
                    }
                }
                return 0.0f;

            default:
                // Other events report pressure
                return event.getPressure(pointerIndex);
        }
    }

    private static short getRotationDegrees(MotionEvent event, int pointerIndex) {
        InputDevice dev = event.getDevice();
        if (dev != null) {
            if (dev.getMotionRange(MotionEvent.AXIS_ORIENTATION, event.getSource()) != null) {
                short rotationDegrees = (short) Math.toDegrees(event.getOrientation(pointerIndex));
                if (rotationDegrees < 0) {
                    rotationDegrees += 360;
                }
                return rotationDegrees;
            }
        }
        return MoonBridge.LI_ROT_UNKNOWN;
    }

    private static float[] polarToCartesian(float r, float theta) {
        return new float[] { (float)(r * Math.cos(theta)), (float)(r * Math.sin(theta)) };
    }

    private static float cartesianToR(float[] point) {
        return (float)Math.sqrt(Math.pow(point[0], 2) + Math.pow(point[1], 2));
    }

    private float[] getStreamViewNormalizedContactArea(MotionEvent event, int pointerIndex) {
        float orientation;

        // If the orientation is unknown, we'll just assume it's at a 45 degree angle and scale it by
        // X and Y scaling factors evenly.
        if (event.getDevice() == null || event.getDevice().getMotionRange(MotionEvent.AXIS_ORIENTATION, event.getSource()) == null) {
            orientation = (float)(Math.PI / 4);
        }
        else {
            orientation = event.getOrientation(pointerIndex);
        }

        float contactAreaMajor, contactAreaMinor;
        switch (event.getActionMasked()) {
            // Hover events report the tool size
            case MotionEvent.ACTION_HOVER_ENTER:
            case MotionEvent.ACTION_HOVER_MOVE:
            case MotionEvent.ACTION_HOVER_EXIT:
                contactAreaMajor = event.getToolMajor(pointerIndex);
                contactAreaMinor = event.getToolMinor(pointerIndex);
                break;

            // Other events report contact area
            default:
                contactAreaMajor = event.getTouchMajor(pointerIndex);
                contactAreaMinor = event.getTouchMinor(pointerIndex);
                break;
        }

        // The contact area major axis is parallel to the orientation, so we simply convert
        // polar to cartesian coordinates using the orientation as theta.
        float[] contactAreaMajorCartesian = polarToCartesian(contactAreaMajor, orientation);

        // The contact area minor axis is perpendicular to the contact area major axis (and thus
        // the orientation), so rotate the orientation angle by 90 degrees.
        float[] contactAreaMinorCartesian = polarToCartesian(contactAreaMinor, (float)(orientation + (Math.PI / 2)));

        // Normalize the contact area to the stream view size
        contactAreaMajorCartesian[0] = Math.min(Math.abs(contactAreaMajorCartesian[0]), streamView.getWidth()) / streamView.getWidth();
        contactAreaMinorCartesian[0] = Math.min(Math.abs(contactAreaMinorCartesian[0]), streamView.getWidth()) / streamView.getWidth();
        contactAreaMajorCartesian[1] = Math.min(Math.abs(contactAreaMajorCartesian[1]), streamView.getHeight()) / streamView.getHeight();
        contactAreaMinorCartesian[1] = Math.min(Math.abs(contactAreaMinorCartesian[1]), streamView.getHeight()) / streamView.getHeight();

        // Convert the normalized values back into polar coordinates
        return new float[] { cartesianToR(contactAreaMajorCartesian), cartesianToR(contactAreaMinorCartesian) };
    }

    private boolean sendPenEventForPointer(View view, MotionEvent event, byte eventType, byte toolType, int pointerIndex) {
        byte penButtons = 0;
        if ((event.getButtonState() & MotionEvent.BUTTON_STYLUS_PRIMARY) != 0) {
            penButtons |= MoonBridge.LI_PEN_BUTTON_PRIMARY;
        }
        if ((event.getButtonState() & MotionEvent.BUTTON_STYLUS_SECONDARY) != 0) {
            penButtons |= MoonBridge.LI_PEN_BUTTON_SECONDARY;
        }

        byte tiltDegrees = MoonBridge.LI_TILT_UNKNOWN;
        InputDevice dev = event.getDevice();
        if (dev != null) {
            if (dev.getMotionRange(MotionEvent.AXIS_TILT, event.getSource()) != null) {
                tiltDegrees = (byte)Math.toDegrees(event.getAxisValue(MotionEvent.AXIS_TILT, pointerIndex));
            }
        }

        float[] normalizedCoords = getStreamViewRelativeNormalizedXY(view, event, pointerIndex, false);
        float[] normalizedContactArea = getStreamViewNormalizedContactArea(event, pointerIndex);
        return conn.sendPenEvent(eventType, toolType, penButtons,
                normalizedCoords[0], normalizedCoords[1],
                getPressureOrDistance(event, pointerIndex),
                normalizedContactArea[0], normalizedContactArea[1],
                getRotationDegrees(event, pointerIndex), tiltDegrees) != MoonBridge.LI_ERR_UNSUPPORTED;
    }

    private static byte convertToolTypeToStylusToolType(MotionEvent event, int pointerIndex) {
        switch (event.getToolType(pointerIndex)) {
            case MotionEvent.TOOL_TYPE_ERASER:
                return MoonBridge.LI_TOOL_TYPE_ERASER;
            case MotionEvent.TOOL_TYPE_STYLUS:
                return MoonBridge.LI_TOOL_TYPE_PEN;
            default:
                return MoonBridge.LI_TOOL_TYPE_UNKNOWN;
        }
    }

    private boolean trySendPenEvent(View view, MotionEvent event) {
        byte eventType = getLiTouchTypeFromEvent(event);
        if (eventType < 0) {
            return false;
        }

        if (event.getActionMasked() == MotionEvent.ACTION_MOVE) {
            // Move events may impact all active pointers
            boolean handledStylusEvent = false;
            for (int i = 0; i < event.getPointerCount(); i++) {
                byte toolType = convertToolTypeToStylusToolType(event, i);
                if (toolType == MoonBridge.LI_TOOL_TYPE_UNKNOWN) {
                    // Not a stylus pointer, so skip it
                    continue;
                }
                else {
                    // This pointer is a stylus, so we'll report that we handled this event
                    handledStylusEvent = true;
                }

                if (!sendPenEventForPointer(view, event, eventType, toolType, i)) {
                    // Pen events aren't supported by the host
                    return false;
                }
            }
            return handledStylusEvent;
        }
        else if (event.getActionMasked() == MotionEvent.ACTION_CANCEL) {
            // Cancel impacts all active pointers
            return conn.sendPenEvent(MoonBridge.LI_TOUCH_EVENT_CANCEL_ALL, MoonBridge.LI_TOOL_TYPE_UNKNOWN, (byte)0,
                    0, 0, 0, 0, 0,
                    MoonBridge.LI_ROT_UNKNOWN, MoonBridge.LI_TILT_UNKNOWN) != MoonBridge.LI_ERR_UNSUPPORTED;
        }
        else {
            // Up, Down, and Hover events are specific to the action index
            byte toolType = convertToolTypeToStylusToolType(event, event.getActionIndex());
            if (toolType == MoonBridge.LI_TOOL_TYPE_UNKNOWN) {
                // Not a stylus event
                return false;
            }
            return sendPenEventForPointer(view, event, eventType, toolType, event.getActionIndex());
        }
    }

    private NativeTouchContext.SurfaceGeometry buildTouchSurfaceGeometry(View view) {
        if (streamView == null) {
            return new NativeTouchContext.SurfaceGeometry(
                    view != null ? view.getWidth() : 0f,
                    view != null ? view.getHeight() : 0f);
        }
        View parentView = (streamView.getParent() instanceof View) ? (View) streamView.getParent() : null;
        float viewportWidth = parentView != null && parentView.getWidth() > 0
                ? parentView.getWidth()
                : (view != null ? view.getWidth() : streamView.getWidth());
        float viewportHeight = parentView != null && parentView.getHeight() > 0
                ? parentView.getHeight()
                : (view != null ? view.getHeight() : streamView.getHeight());
        return new NativeTouchContext.SurfaceGeometry(
                streamView.getWidth(),
                streamView.getHeight(),
                view == streamView,
                streamView.getLeft(),
                streamView.getTop(),
                streamView.getPivotX(),
                streamView.getPivotY(),
                streamView.getScaleX(),
                streamView.getScaleY(),
                streamView.getTranslationX(),
                streamView.getTranslationY(),
                viewportWidth,
                viewportHeight);
    }

    private void cancelActiveNativeTouches(boolean sendToHost) {
        if (sendToHost && conn != null && connected) {
            nativeTouchDispatcher.cancelAll(SystemClock.uptimeMillis());
        } else {
            nativeTouchDispatcher.resetLocalState();
        }
    }

    private boolean hostSupportsNativeTouch() {
        if (conn == null || !connected) {
            return false;
        }
        int flags = conn.getHostFeatureFlags();
        return (flags & (MoonBridge.LI_FF_VELVET_MULTI_TOUCH | MoonBridge.LI_FF_PEN_TOUCH_EVENTS)) != 0;
    }

    private boolean trySendTouchEvent(View view, MotionEvent event) {
        if (!hostSupportsNativeTouch()) {
            return false;
        }

        int actionMasked = event.getActionMasked();
        if (actionMasked == MotionEvent.ACTION_POINTER_DOWN) {
            multiFingerTapChecker(event);
        } else if (actionMasked == MotionEvent.ACTION_UP) {
            if (prefConfig.keyboardTriggerMode == PreferenceConfiguration.KeyboardTriggerMode.THREE_FINGERS &&
                    event.getEventTime() - multiFingerDownTime < MULTI_FINGER_TAP_THRESHOLD) {
                toggleKeyboard();
            }
        }

        if (actionMasked == MotionEvent.ACTION_MOVE && !nativeTouchDispatcher.hasActivePointers()) {
            // Do not resurrect touches cancelled by focus/pinch/keyboard lock and do not fall back to mouse.
            return true;
        }

        return nativeTouchDispatcher.dispatchMotionEvent(event, buildTouchSurfaceGeometry(view));
    }

    private void multiFingerTapChecker (MotionEvent event) {
        if (prefConfig.keyboardTriggerMode == PreferenceConfiguration.KeyboardTriggerMode.THREE_FINGERS &&
                event.getPointerCount() == prefConfig.nativeTouchFingersToToggleKeyboard) {
            // number of fingers to tap is defined by prefConfig.nativeTouchFingersToToggleKeyboard, configurable from 3 to 10, and -1(disabled) in menu.

            // Cancel the first and second touches to avoid
            // erroneous events
            // for (TouchContext aTouchContext : touchContextMap) {
            //    aTouchContext.cancelTouch();
            // }
            multiFingerDownTime = event.getEventTime();
        }
    }

    private boolean isTouchLockedForKeyboard() {
        return (keyboardSessionActive || imeVisible) && prefConfig.lockTouchWhileTyping;
    }

    private boolean isTrackpadScrollActive() {
        return touchContextMap[0] instanceof RelativeTouchContext &&
                ((RelativeTouchContext) touchContextMap[0]).isConfirmedScroll();
    }

    private void recenterOrReclampZoom() {
        if (streamZoomController == null) {
            return;
        }
        if (!isTouchLockedForKeyboard() &&
                prefConfig.touchMode == PreferenceConfiguration.TouchMode.TRACKPAD &&
                streamZoomController.isZoomed() &&
                localCursorView != null) {
            streamZoomController.centerOnNormalizedPoint(
                    (float) localCursorView.getNormalizedX(),
                    (float) localCursorView.getNormalizedY());
        } else {
            streamZoomController.reclamp();
        }
    }

    private boolean isViewportPortrait() {
        if (streamViewport != null && streamViewport.getWidth() > 0 && streamViewport.getHeight() > 0) {
            return streamViewport.getHeight() > streamViewport.getWidth();
        }
        return getResources().getConfiguration().orientation == Configuration.ORIENTATION_PORTRAIT ||
                keyboardPortraitOverride ||
                (prefConfig != null && prefConfig.screenOrientation == PreferenceConfiguration.ScreenOrientation.PORTRAIT);
    }

    private void applyStreamViewLayoutParams(double targetAspectRatio) {
        if (streamView == null || streamViewport == null) {
            return;
        }
        int pw = streamViewport.getWidth();
        int ph = streamViewport.getHeight();
        if (pw <= 0 || ph <= 0) {
            return;
        }
        int desiredW;
        int desiredH;
        if (targetAspectRatio <= 0.0) {
            desiredW = FrameLayout.LayoutParams.MATCH_PARENT;
            desiredH = FrameLayout.LayoutParams.MATCH_PARENT;
        } else if (pw > ph * targetAspectRatio) {
            desiredH = ph;
            desiredW = Math.max(1, (int) Math.round(desiredH * targetAspectRatio));
        } else {
            desiredW = pw;
            desiredH = Math.max(1, (int) Math.round(desiredW / targetAspectRatio));
        }
        ViewGroup.LayoutParams rawLp = streamView.getLayoutParams();
        if (rawLp instanceof FrameLayout.LayoutParams) {
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) rawLp;
            if (lp.width != desiredW || lp.height != desiredH || lp.gravity != Gravity.CENTER) {
                lp.width = desiredW;
                lp.height = desiredH;
                lp.gravity = Gravity.CENTER;
                streamView.setLayoutParams(lp);
            }
        }
    }

    private void updateStreamViewAspectRatio() {
        if (streamView == null || prefConfig == null) {
            return;
        }
        double targetAspectRatio = baseDesiredAspectRatio;
        if (prefConfig.width > 0 && prefConfig.height > 0) {
            boolean isPortrait = isViewportPortrait();
            boolean orientationMatchesStream = (isPortrait && prefConfig.height >= prefConfig.width) ||
                    (!isPortrait && prefConfig.width >= prefConfig.height);
            if (!orientationMatchesStream) {
                targetAspectRatio = (double) prefConfig.width / (double) prefConfig.height;
            } else if (!prefConfig.stretchVideo && (keyboardSessionActive || imeVisible)) {
                targetAspectRatio = (double) prefConfig.width / (double) prefConfig.height;
            }
        }
        if (Math.abs(streamView.getDesiredAspectRatio() - targetAspectRatio) > 0.0001) {
            streamView.setDesiredAspectRatio(targetAspectRatio);
            streamView.requestLayout();
        }
        applyStreamViewLayoutParams(targetAspectRatio);
    }

    private void updateStreamZoomBaseCrop() {
        if (streamZoomController == null || streamView == null || streamViewport == null || prefConfig == null) {
            return;
        }
        float activeWidthFraction = 1.0f;
        float baseScale = 1.0f;
        if (prefConfig.fit16by9 && prefConfig.width > 0 && prefConfig.height > 0) {
            double streamAspect = (double) prefConfig.width / (double) prefConfig.height;
            double target16by9 = 16.0 / 9.0;
            if (streamAspect > target16by9 + 0.01) {
                int pw = streamViewport.getWidth();
                int ph = streamViewport.getHeight();
                int vw = streamView.getWidth();
                int vh = streamView.getHeight();
                if (pw > 0 && ph > 0 && vw > 0 && vh > 0) {
                    float frac = (float) (target16by9 / streamAspect);
                    float activeW = vw * frac;
                    float scaleToFitW = pw / Math.max(1.0f, activeW);
                    float scaleToFitH = ph / (float) vh;
                    float candidateScale = Math.min(scaleToFitW, scaleToFitH);
                    if (candidateScale > 1.005f) {
                        baseScale = candidateScale;
                        activeWidthFraction = frac;
                    }
                }
            }
        }
        streamZoomController.setBaseCrop(baseScale, activeWidthFraction);
    }

    private void syncStreamViewLayoutAndZoom() {
        updateStreamViewAspectRatio();
        updateStreamZoomBaseCrop();
        recenterOrReclampZoom();
        if (localCursorView != null && localCursorView.isLocalCursorEnabled()) {
            localCursorView.invalidate();
        }
    }

    private float mapViewportXToStreamView(float viewportX) {
        if (streamView == null) {
            return viewportX;
        }
        float pivotX = streamView.getPivotX();
        float scaleX = Math.max(0.01f, streamView.getScaleX());
        return (viewportX - streamView.getLeft() - streamView.getTranslationX() - pivotX) / scaleX + pivotX;
    }

    private float mapViewportYToStreamView(float viewportY) {
        if (streamView == null) {
            return viewportY;
        }
        float pivotY = streamView.getPivotY();
        float scaleY = Math.max(0.01f, streamView.getScaleY());
        return (viewportY - streamView.getTop() - streamView.getTranslationY() - pivotY) / scaleY + pivotY;
    }

    private void cancelActiveTouchesForPinch() {
        for (TouchContext aTouchContext : touchContextMap) {
            if (aTouchContext != null) {
                aTouchContext.cancelTouch();
                aTouchContext.setPointerCount(0);
            }
        }
        if (prefConfig.touchMode == PreferenceConfiguration.TouchMode.NATIVE_TOUCH) {
            cancelActiveNativeTouches(true);
        }
    }

    // Returns true if the event was consumed
    // NB: View is only present if called from a view callback
    private boolean handleMotionEvent(View view, MotionEvent event) {  //handleMotionEvent, mark mark
        if (spectatorMode) {
            return true;
        }
        // Pass through mouse/touch/joystick input if we're not grabbing

        if (!grabbedInput) {
            return false;
        }

        int eventSource = event.getSource();
        int deviceSources = event.getDevice() != null ? event.getDevice().getSources() : 0;
        if ((eventSource & InputDevice.SOURCE_CLASS_JOYSTICK) != 0) { //手柄所属条件
            if (controllerHandler.handleMotionEvent(event)) {
                return true;
            }
        }
        else if ((deviceSources & InputDevice.SOURCE_CLASS_JOYSTICK) != 0 && controllerHandler.tryHandleTouchpadEvent(event)) {
            return true;
        }
        else if ((eventSource & InputDevice.SOURCE_CLASS_POINTER) != 0 ||
                 (eventSource & InputDevice.SOURCE_CLASS_POSITION) != 0 ||
                 eventSource == InputDevice.SOURCE_MOUSE_RELATIVE)
        {
            // This case is for mice and non-finger touch devices, 非手指触控功能所属判断条件
            if (eventSource == InputDevice.SOURCE_MOUSE ||
                    (eventSource & InputDevice.SOURCE_CLASS_POSITION) != 0 || // SOURCE_TOUCHPAD虚拟手柄
                    eventSource == InputDevice.SOURCE_MOUSE_RELATIVE ||
                    (event.getPointerCount() >= 1 &&
                            (event.getToolType(0) == MotionEvent.TOOL_TYPE_MOUSE ||
                                    event.getToolType(0) == MotionEvent.TOOL_TYPE_STYLUS ||
                                    event.getToolType(0) == MotionEvent.TOOL_TYPE_ERASER)) ||
                    eventSource == 12290) // 12290 = Samsung DeX mode desktop mouse
            {
                int buttonState = event.getButtonState();
                int changedButtons = buttonState ^ lastButtonState;

                // The DeX touchpad on the Fold 4 sends proper right click events using BUTTON_SECONDARY,
                // but doesn't send BUTTON_PRIMARY for a regular click. Instead it sends ACTION_DOWN/UP,
                // so we need to fix that up to look like a sane input event to process it correctly.
                if (eventSource == 12290) {
                    if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                        buttonState |= MotionEvent.BUTTON_PRIMARY;
                    }
                    else if (event.getAction() == MotionEvent.ACTION_UP) {
                        buttonState &= ~MotionEvent.BUTTON_PRIMARY;
                    }
                    else {
                        // We may be faking the primary button down from a previous event,
                        // so be sure to add that bit back into the button state.
                        buttonState |= (lastButtonState & MotionEvent.BUTTON_PRIMARY);
                    }

                    changedButtons = buttonState ^ lastButtonState;
                }

                // Ignore mouse input if we're not capturing from our input source
                if (!inputCaptureProvider.isCapturingActive()) {
                    // We return true here because otherwise the events may end up causing
                    // Android to synthesize d-pad events.
                    return true;
                }

                // Always update the position before sending any button events. If we're
                // dealing with a stylus without hover support, our position might be
                // significantly different than before.
                if (inputCaptureProvider.eventHasRelativeMouseAxes(event)) {
                    // Send the deltas straight from the motion event
                    short deltaX = (short)inputCaptureProvider.getRelativeAxisX(event);
                    short deltaY = (short)inputCaptureProvider.getRelativeAxisY(event);

                    if (deltaX != 0 || deltaY != 0) {
                        if (prefConfig.absoluteMouseMode) {
                            // NB: view may be null, but we can unconditionally use streamView because we don't need to adjust
                            // relative axis deltas for the position of the streamView within the parent's coordinate system.
                            conn.sendMouseMoveAsMousePosition(deltaX, deltaY, (short)streamView.getWidth(), (short)streamView.getHeight());
                        }
                        else {
                            conn.sendMouseMove(deltaX, deltaY);
                        }
                    }
                }
                else if ((eventSource & InputDevice.SOURCE_CLASS_POSITION) != 0) {
                    // If this input device is not associated with the view itself (like a trackpad),
                    // we'll convert the device-specific coordinates to use to send the cursor position.
                    // This really isn't ideal but it's probably better than nothing.
                    //
                    // Trackpad on newer versions of Android (Oreo and later) should be caught by the
                    // relative axes case above. If we get here, we're on an older version that doesn't
                    // support pointer capture.
                    InputDevice device = event.getDevice();
                    if (device != null) {
                        InputDevice.MotionRange xRange = device.getMotionRange(MotionEvent.AXIS_X, eventSource);
                        InputDevice.MotionRange yRange = device.getMotionRange(MotionEvent.AXIS_Y, eventSource);

                        // All touchpads coordinate planes should start at (0, 0)
                        if (xRange != null && yRange != null && xRange.getMin() == 0 && yRange.getMin() == 0) {
                            int xMax = (int)xRange.getMax();
                            int yMax = (int)yRange.getMax();

                            // Touchpads must be smaller than (65535, 65535)
                            if (xMax <= Short.MAX_VALUE && yMax <= Short.MAX_VALUE) {
                                conn.sendMousePosition((short)event.getX(), (short)event.getY(),
                                                       (short)xMax, (short)yMax);
                            }
                        }
                    }
                }
                else if (view != null && trySendPenEvent(view, event)) {
                    // If our host supports pen events, send it directly
                    return true;
                }
                else if (view != null) {
                    // Otherwise send absolute position based on the view for SOURCE_CLASS_POINTER
                    updateMousePosition(view, event);
                }

                if (event.getActionMasked() == MotionEvent.ACTION_SCROLL) {
                    // Send the vertical scroll packet
                    conn.sendMouseHighResScroll((short)(event.getAxisValue(MotionEvent.AXIS_VSCROLL) * 120));
                    conn.sendMouseHighResHScroll((short)(event.getAxisValue(MotionEvent.AXIS_HSCROLL) * 120));
                }

                if ((changedButtons & MotionEvent.BUTTON_PRIMARY) != 0) {
                    if ((buttonState & MotionEvent.BUTTON_PRIMARY) != 0) {
                        conn.sendMouseButtonDown(MouseButtonPacket.BUTTON_LEFT);
                    }
                    else {
                        conn.sendMouseButtonUp(MouseButtonPacket.BUTTON_LEFT);
                    }
                }

                // Mouse secondary or stylus primary is right click (stylus down is left click)
                if ((changedButtons & (MotionEvent.BUTTON_SECONDARY | MotionEvent.BUTTON_STYLUS_PRIMARY)) != 0) {
                    if ((buttonState & (MotionEvent.BUTTON_SECONDARY | MotionEvent.BUTTON_STYLUS_PRIMARY)) != 0) {
                        conn.sendMouseButtonDown(MouseButtonPacket.BUTTON_RIGHT);
                    }
                    else {
                        conn.sendMouseButtonUp(MouseButtonPacket.BUTTON_RIGHT);
                    }
                }

                // Mouse tertiary or stylus secondary is middle click
                if ((changedButtons & (MotionEvent.BUTTON_TERTIARY | MotionEvent.BUTTON_STYLUS_SECONDARY)) != 0) {
                    if ((buttonState & (MotionEvent.BUTTON_TERTIARY | MotionEvent.BUTTON_STYLUS_SECONDARY)) != 0) {
                        conn.sendMouseButtonDown(MouseButtonPacket.BUTTON_MIDDLE);
                    }
                    else {
                        conn.sendMouseButtonUp(MouseButtonPacket.BUTTON_MIDDLE);
                    }
                }

                if (prefConfig.mouseNavButtons) {
                    if ((changedButtons & MotionEvent.BUTTON_BACK) != 0) {
                        if ((buttonState & MotionEvent.BUTTON_BACK) != 0) {
                            conn.sendMouseButtonDown(MouseButtonPacket.BUTTON_X1);
                        }
                        else {
                            conn.sendMouseButtonUp(MouseButtonPacket.BUTTON_X1);
                        }
                    }

                    if ((changedButtons & MotionEvent.BUTTON_FORWARD) != 0) {
                        if ((buttonState & MotionEvent.BUTTON_FORWARD) != 0) {
                            conn.sendMouseButtonDown(MouseButtonPacket.BUTTON_X2);
                        }
                        else {
                            conn.sendMouseButtonUp(MouseButtonPacket.BUTTON_X2);
                        }
                    }
                }

                // Handle stylus presses
                if (event.getPointerCount() == 1 && event.getActionIndex() == 0) {
                    if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                        if (event.getToolType(0) == MotionEvent.TOOL_TYPE_STYLUS) {
                            lastAbsTouchDownTime = event.getEventTime();
                            lastAbsTouchDownX = event.getX(0);
                            lastAbsTouchDownY = event.getY(0);

                            // Stylus is left click
                            conn.sendMouseButtonDown(MouseButtonPacket.BUTTON_LEFT);
                        } else if (event.getToolType(0) == MotionEvent.TOOL_TYPE_ERASER) {
                            lastAbsTouchDownTime = event.getEventTime();
                            lastAbsTouchDownX = event.getX(0);
                            lastAbsTouchDownY = event.getY(0);

                            // Eraser is right click
                            conn.sendMouseButtonDown(MouseButtonPacket.BUTTON_RIGHT);
                        }
                    }
                    else if (event.getActionMasked() == MotionEvent.ACTION_UP || event.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                        if (event.getToolType(0) == MotionEvent.TOOL_TYPE_STYLUS) {
                            lastAbsTouchUpTime = event.getEventTime();
                            lastAbsTouchUpX = event.getX(0);
                            lastAbsTouchUpY = event.getY(0);

                            // Stylus is left click
                            conn.sendMouseButtonUp(MouseButtonPacket.BUTTON_LEFT);
                        } else if (event.getToolType(0) == MotionEvent.TOOL_TYPE_ERASER) {
                            lastAbsTouchUpTime = event.getEventTime();
                            lastAbsTouchUpX = event.getX(0);
                            lastAbsTouchUpY = event.getY(0);

                            // Eraser is right click
                            conn.sendMouseButtonUp(MouseButtonPacket.BUTTON_RIGHT);
                        }
                    }
                }

                lastButtonState = buttonState;
            }
            // This case is for fingers
            else  //abs touch 和 屏幕虚拟手柄所属的判断条件
            {
                if (isTouchLockedForKeyboard()) {
                    if (!touchLockedTouchesCancelled) {
                        touchLockedTouchesCancelled = true;
                        for (TouchContext aTouchContext : touchContextMap) {
                            aTouchContext.cancelTouch();
                            aTouchContext.setPointerCount(0);
                        }
                        cancelActiveNativeTouches(true);
                        if (streamZoomController != null) {
                            streamZoomController.cancelFreePinch();
                        }
                    }
                    if (prefConfig.keyboardTriggerMode == PreferenceConfiguration.KeyboardTriggerMode.THREE_FINGERS) {
                        if (event.getActionMasked() == MotionEvent.ACTION_POINTER_DOWN &&
                                event.getPointerCount() == 3) {
                            multiFingerDownTime = event.getEventTime();
                            return true;
                        }
                        if ((event.getActionMasked() == MotionEvent.ACTION_UP ||
                                event.getActionMasked() == MotionEvent.ACTION_POINTER_UP) &&
                                event.getPointerCount() == 1 &&
                                (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                                        (event.getFlags() & MotionEvent.FLAG_CANCELED) == 0) &&
                                event.getEventTime() - multiFingerDownTime < MULTI_FINGER_TAP_THRESHOLD) {
                            toggleKeyboard();
                            return true;
                        }
                    }
                    if (streamZoomController != null) {
                        streamZoomController.onTouchEvent(event);
                    }
                    return true;
                }

                if (virtualController != null &&
                        (virtualController.getControllerMode() == VirtualController.ControllerMode.MoveButtons ||
                         virtualController.getControllerMode() == VirtualController.ControllerMode.ResizeButtons)) {
                    // Ignore presses when the virtual controller is being configured
                    return true;
                }

                // Special handling for 3 finger gesture in non-native touch modes
                if (prefConfig.touchMode != PreferenceConfiguration.TouchMode.NATIVE_TOUCH &&
                        prefConfig.keyboardTriggerMode == PreferenceConfiguration.KeyboardTriggerMode.THREE_FINGERS &&
                        event.getActionMasked() == MotionEvent.ACTION_POINTER_DOWN &&
                        event.getPointerCount() == 3) {
                    // Three fingers down
                    multiFingerDownTime = event.getEventTime();
                    if (streamZoomController != null) {
                        streamZoomController.cancelFreePinch();
                    }

                    // Cancel the first and second touches to avoid
                    // erroneous events
                    for (TouchContext aTouchContext : touchContextMap) {
                        aTouchContext.cancelTouch();
                    }

                    return true;
                }

                if (streamZoomController != null && prefConfig.allowScreenZoom) {
                    boolean isTrackpad = prefConfig.touchMode == PreferenceConfiguration.TouchMode.TRACKPAD;
                    boolean allowStartPinch = !isTrackpad || !isTrackpadScrollActive();
                    float cursorNormX = localCursorView != null ? (float) localCursorView.getNormalizedX() : 0.5f;
                    float cursorNormY = localCursorView != null ? (float) localCursorView.getNormalizedY() : 0.5f;
                    StreamZoomController.FreePinchResult pinchResult = streamZoomController.onFreePinchTouchEvent(
                            event, allowStartPinch, isTrackpad, cursorNormX, cursorNormY);
                    if (pinchResult == StreamZoomController.FreePinchResult.STARTED) {
                        cancelActiveTouchesForPinch();
                        return true;
                    } else if (pinchResult == StreamZoomController.FreePinchResult.CONSUMED) {
                        return true;
                    }
                }

                // TODO: Re-enable native touch when have a better solution for handling
                // cancelled touches from Android gestures and 3 finger taps to activate
                // the software keyboard.
                // 调整一下native touch passthrough的代码顺序
                if (prefConfig.touchMode == PreferenceConfiguration.TouchMode.NATIVE_TOUCH && trySendTouchEvent(view, event)) {
                    // If this host supports touch events and touchscreen mode is active,
                    // send it directly as a touch event.
                    return true;
                }

                // If this is the parent view, convert viewport coordinates into StreamView-local
                // coordinates for direct touch so taps align accurately even while zoomed.
                boolean isViewportDirectTouch = view != streamView &&
                        prefConfig.touchMode != PreferenceConfiguration.TouchMode.TRACKPAD;

                int actionIndex = event.getActionIndex();

                int eventX = (int)(isViewportDirectTouch ? mapViewportXToStreamView(event.getX(actionIndex)) : event.getX(actionIndex));
                int eventY = (int)(isViewportDirectTouch ? mapViewportYToStreamView(event.getY(actionIndex)) : event.getY(actionIndex));

                // TODO: Re-enable native touch when have a better solution for handling
                // cancelled touches from Android gestures and 3 finger taps to activate
                // the software keyboard.
                /*
                if (!prefConfig.touchscreenTrackpad && trySendTouchEvent(view, event)) {
                    // If this host supports touch events and absolute touch is enabled,
                    // send it directly as a touch event.
                    return true;
                }*/

                TouchContext context = getTouchContext(actionIndex);
                if (context == null) {
                    return false;
                }

                switch (event.getActionMasked())
                {
                case MotionEvent.ACTION_POINTER_DOWN:
                case MotionEvent.ACTION_DOWN:
                    for (TouchContext touchContext : touchContextMap) {
                        touchContext.setPointerCount(event.getPointerCount());
                    }
                    context.touchDownEvent(eventX, eventY, event.getEventTime(), true);
                    break;
                case MotionEvent.ACTION_POINTER_UP:
                case MotionEvent.ACTION_UP:
                    if (event.getPointerCount() == 1 &&
                            (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || (event.getFlags() & MotionEvent.FLAG_CANCELED) == 0)) {
                        // All fingers up
                        if (prefConfig.keyboardTriggerMode == PreferenceConfiguration.KeyboardTriggerMode.THREE_FINGERS &&
                                event.getEventTime() - multiFingerDownTime < MULTI_FINGER_TAP_THRESHOLD) {
                            // This is a 3 finger tap to bring up the keyboard
                            // multiFingerDownTime, previously threeFingerDowntime, is also used in native-touch for keyboard toggle.
                            toggleKeyboard();
                            return true;
                        }
                    }

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && (event.getFlags() & MotionEvent.FLAG_CANCELED) != 0) {
                        context.cancelTouch();
                    }
                    else {
                        context.touchUpEvent(eventX, eventY, event.getEventTime());
                    }

                    for (TouchContext touchContext : touchContextMap) {
                        touchContext.setPointerCount(event.getPointerCount() - 1);
                    }
                    if (actionIndex == 0 && event.getPointerCount() > 1 && !context.isCancelled()) {
                        // The original secondary touch now becomes primary
                        context.touchDownEvent(
                                (int)(isViewportDirectTouch ? mapViewportXToStreamView(event.getX(1)) : event.getX(1)),
                                (int)(isViewportDirectTouch ? mapViewportYToStreamView(event.getY(1)) : event.getY(1)),
                                event.getEventTime(), false);
                    }
                    break;
                case MotionEvent.ACTION_MOVE:
                    // ACTION_MOVE is special because it always has actionIndex == 0
                    // We'll call the move handlers for all indexes manually
                    double prevCursorNormX = localCursorView != null ? localCursorView.getNormalizedX() : 0.5;
                    double prevCursorNormY = localCursorView != null ? localCursorView.getNormalizedY() : 0.5;

                    // First process the historical events
                    for (int i = 0; i < event.getHistorySize(); i++) {
                        for (TouchContext aTouchContextMap : touchContextMap) {
                            if (aTouchContextMap.getActionIndex() < event.getPointerCount())
                            {
                                float histX = event.getHistoricalX(aTouchContextMap.getActionIndex(), i);
                                float histY = event.getHistoricalY(aTouchContextMap.getActionIndex(), i);
                                aTouchContextMap.touchMoveEvent(
                                        (int)(isViewportDirectTouch ? mapViewportXToStreamView(histX) : histX),
                                        (int)(isViewportDirectTouch ? mapViewportYToStreamView(histY) : histY),
                                        event.getHistoricalEventTime(i));
                            }
                        }
                    }

                    // Now process the current values
                    for (TouchContext aTouchContextMap : touchContextMap) {
                        if (aTouchContextMap.getActionIndex() < event.getPointerCount())
                        {
                            float currX = event.getX(aTouchContextMap.getActionIndex());
                            float currY = event.getY(aTouchContextMap.getActionIndex());
                            aTouchContextMap.touchMoveEvent(
                                    (int)(isViewportDirectTouch ? mapViewportXToStreamView(currX) : currX),
                                    (int)(isViewportDirectTouch ? mapViewportYToStreamView(currY) : currY),
                                    event.getEventTime());
                        }
                    }

                    if (prefConfig.touchMode == PreferenceConfiguration.TouchMode.TRACKPAD &&
                            streamZoomController != null &&
                            streamZoomController.isZoomed() &&
                            localCursorView != null &&
                            (localCursorView.getNormalizedX() != prevCursorNormX ||
                                    localCursorView.getNormalizedY() != prevCursorNormY)) {
                        streamZoomController.centerOnNormalizedPoint(
                                (float) localCursorView.getNormalizedX(),
                                (float) localCursorView.getNormalizedY());
                    }
                    break;
                case MotionEvent.ACTION_CANCEL:
                    for (TouchContext aTouchContext : touchContextMap) {
                        aTouchContext.cancelTouch();
                        aTouchContext.setPointerCount(0);
                    }
                    break;
                default:
                    return false;
                }
            }

            // Handled a known source
            return true;
        }

        // Unknown class
        return false;
    }

    @Override
    public boolean onGenericMotionEvent(MotionEvent event) {
        return handleMotionEvent(null, event) || super.onGenericMotionEvent(event);

    }

    private void updateMousePosition(View touchedView, MotionEvent event) {
        // X and Y are already relative to the provided view object
        float eventX, eventY;

        // For our StreamView itself, we can use the coordinates unmodified.
        if (touchedView == streamView) {
            eventX = event.getX(0);
            eventY = event.getY(0);
        }
        else {
            // For the containing background view, we must subtract the origin
            // of the StreamView to get video-relative coordinates.
            eventX = event.getX(0) - streamView.getX();
            eventY = event.getY(0) - streamView.getY();
        }

        if (event.getPointerCount() == 1 && event.getActionIndex() == 0 &&
                (event.getToolType(0) == MotionEvent.TOOL_TYPE_ERASER ||
                event.getToolType(0) == MotionEvent.TOOL_TYPE_STYLUS))
        {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                case MotionEvent.ACTION_HOVER_ENTER:
                case MotionEvent.ACTION_HOVER_EXIT:
                case MotionEvent.ACTION_HOVER_MOVE:
                    if (event.getEventTime() - lastAbsTouchUpTime <= STYLUS_UP_DEAD_ZONE_DELAY &&
                            Math.sqrt(Math.pow(eventX - lastAbsTouchUpX, 2) + Math.pow(eventY - lastAbsTouchUpY, 2)) <= STYLUS_UP_DEAD_ZONE_RADIUS) {
                        // Enforce a small deadzone between touch up and hover or touch down to allow more precise double-clicking
                        return;
                    }
                    break;

                case MotionEvent.ACTION_MOVE:
                case MotionEvent.ACTION_UP:
                    if (event.getEventTime() - lastAbsTouchDownTime <= STYLUS_DOWN_DEAD_ZONE_DELAY &&
                            Math.sqrt(Math.pow(eventX - lastAbsTouchDownX, 2) + Math.pow(eventY - lastAbsTouchDownY, 2)) <= STYLUS_DOWN_DEAD_ZONE_RADIUS) {
                        // Enforce a small deadzone between touch down and move or touch up to allow more precise double-clicking
                        return;
                    }
                    break;
            }
        }

        // We may get values slightly outside our view region on ACTION_HOVER_ENTER and ACTION_HOVER_EXIT.
        // Normalize these to the view size. We can't just drop them because we won't always get an event
        // right at the boundary of the view, so dropping them would result in our cursor never really
        // reaching the sides of the screen.
        eventX = Math.min(Math.max(eventX, 0), streamView.getWidth());
        eventY = Math.min(Math.max(eventY, 0), streamView.getHeight());

        conn.sendMousePosition((short)eventX, (short)eventY, (short)streamView.getWidth(), (short)streamView.getHeight());
    }

    @Override
    public boolean onGenericMotion(View view, MotionEvent event) {
        return handleMotionEvent(view, event);
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouch(View view, MotionEvent event) {
        if (event.getAction() == MotionEvent.ACTION_DOWN) {
            // Tell the OS not to buffer input events for us
            //
            // NB: This is still needed even when we call the newer requestUnbufferedDispatch()!
            // Add a configuration to allow view.requestUnbufferedDispatch to be disabled.
            if(!prefConfig.syncTouchEventWithDisplay) {
                view.requestUnbufferedDispatch(event);
            }
        }
        return handleMotionEvent(view, event); //Y700平板上, onTouch的调用频率为120Hz
    }

    @Override
    public void stageStarting(final String stage) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (spinner != null) {
                    spinner.setMessage(getResources().getString(R.string.conn_starting) + " " + stage);
                }
            }
        });
    }

    @Override
    public void stageComplete(String stage) {
    }

    private void stopConnection() {
        hostSupportsMicrophone = false;
        microphoneEnabled = false;
        microphoneMuted = false;
        requestingMicrophonePermission = false;
        microphoneError = 0;
        remoteMicrophone.bindConnection(null, null, false, 0);
        updateMicrophoneCapture();
        if (velvetBridgeClient != null) {
            velvetBridgeClient.disconnect();
        }
        if (velvetAppControllerOverlay != null) {
            velvetAppControllerOverlay.dismiss();
        }
        if (velvetYouTubePipOverlay != null) {
            velvetYouTubePipOverlay.dismiss();
        }
        youtubeOverlayOpen = false;
        hideStreamKeyboardMenu();
        disableLocalCursorMode();
        cancelActiveNativeTouches(false);
        hostSupportsLocalCursor = false;
        localCursorModeSyncedToHost = false;
        hostSupportsClipboardSync = false;
        if (localCursorView != null) {
            localCursorView.resetSessionState();
        }
        if (streamZoomController != null) {
            streamZoomController.reset();
        }
        if (connecting || connected) {
            connecting = connected = false;
            updatePipAutoEnter();

            controllerHandler.stop();

            // Update GameManager state to indicate we're no longer in game
            UiHelper.notifyStreamEnded(this);

            // Stop may take a few hundred ms to do some network I/O to tell
            // the server we're going away and clean up. Let it run in a separate
            // thread to keep things smooth for the UI. Inside moonlight-common,
            // we prevent another thread from starting a connection before and
            // during the process of stopping this one.
            new Thread() {
                public void run() {
                    conn.stop();
                }
            }.start();
        }
    }

    @Override
    public void stageFailed(final String stage, final int portFlags, final int errorCode) {
        // Perform a connection test if the failure could be due to a blocked port
        // This does network I/O, so don't do it on the main thread.
        final int portTestResult = MoonBridge.testClientConnectivity(ServerHelper.CONNECTION_TEST_SERVER, 443, portFlags);

        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (spinner != null) {
                    spinner.dismiss();
                    spinner = null;
                }

                if (!displayedFailureDialog) {
                    displayedFailureDialog = true;
                    LimeLog.severe(stage + " failed: " + errorCode);

                    // If video initialization failed and the surface is still valid, display extra information for the user
                    if (stage.contains("video") && streamView.getHolder().getSurface().isValid()) {
                        Toast.makeText(Game.this, getResources().getText(R.string.video_decoder_init_failed), Toast.LENGTH_LONG).show();
                    }

                    String dialogText = getResources().getString(R.string.conn_error_msg) + " " + stage +" (error "+errorCode+")";

                    if (portFlags != 0) {
                        dialogText += "\n\n" + getResources().getString(R.string.check_ports_msg) + "\n" +
                                MoonBridge.stringifyPortFlags(portFlags, "\n");
                    }

                    if (portTestResult != MoonBridge.ML_TEST_RESULT_INCONCLUSIVE && portTestResult != 0)  {
                        dialogText += "\n\n" + getResources().getString(R.string.nettest_text_blocked);
                    }

                    Dialog.displayDialog(Game.this, getResources().getString(R.string.conn_error_title), dialogText, true);
                }
            }
        });
    }

    @Override
    public void connectionTerminated(final int errorCode) {
        // Perform a connection test if the failure could be due to a blocked port
        // This does network I/O, so don't do it on the main thread.
        final int portFlags = MoonBridge.getPortFlagsFromTerminationErrorCode(errorCode);
        final int portTestResult = MoonBridge.testClientConnectivity(ServerHelper.CONNECTION_TEST_SERVER,443, portFlags);

        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                // Let the display go to sleep now
                getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

                // Stop processing controller input
                controllerHandler.stop();

                // Ungrab input
                setInputGrabState(false);
                cancelActiveNativeTouches(false);

                if (!displayedFailureDialog) {
                    displayedFailureDialog = true;
                    LimeLog.severe("Connection terminated: " + errorCode);
                    stopConnection();

                    // Display the error dialog if it was an unexpected termination.
                    // Otherwise, just finish the activity immediately.
                    if (errorCode != MoonBridge.ML_ERROR_GRACEFUL_TERMINATION) {
                        String message;

                        if (portTestResult != MoonBridge.ML_TEST_RESULT_INCONCLUSIVE && portTestResult != 0) {
                            // If we got a blocked result, that supersedes any other error message
                            message = getResources().getString(R.string.nettest_text_blocked);
                        }
                        else {
                            switch (errorCode) {
                                case MoonBridge.ML_ERROR_NO_VIDEO_TRAFFIC:
                                    message = getResources().getString(R.string.no_video_received_error);
                                    break;

                                case MoonBridge.ML_ERROR_NO_VIDEO_FRAME:
                                    message = getResources().getString(R.string.no_frame_received_error);
                                    break;

                                case MoonBridge.ML_ERROR_UNEXPECTED_EARLY_TERMINATION:
                                case MoonBridge.ML_ERROR_PROTECTED_CONTENT:
                                    message = getResources().getString(R.string.early_termination_error);
                                    break;

                                case MoonBridge.ML_ERROR_FRAME_CONVERSION:
                                    message = getResources().getString(R.string.frame_conversion_error);
                                    break;

                                default:
                                    String errorCodeString;
                                    // We'll assume large errors are hex values
                                    if (Math.abs(errorCode) > 1000) {
                                        errorCodeString = Integer.toHexString(errorCode);
                                    }
                                    else {
                                        errorCodeString = Integer.toString(errorCode);
                                    }
                                    message = getResources().getString(R.string.conn_terminated_msg) + "\n\n" +
                                            getResources().getString(R.string.error_code_prefix) + " " + errorCodeString;
                                    break;
                            }
                        }

                        if (portFlags != 0) {
                            message += "\n\n" + getResources().getString(R.string.check_ports_msg) + "\n" +
                                    MoonBridge.stringifyPortFlags(portFlags, "\n");
                        }

                        Dialog.displayDialog(Game.this, getResources().getString(R.string.conn_terminated_title),
                                message, true);
                    }
                    else {
                        finish();
                    }
                }
            }
        });
    }

    @Override
    public void connectionStatusUpdate(final int connectionStatus) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (prefConfig.disableWarnings) {
                    return;
                }

                if (connectionStatus == MoonBridge.CONN_STATUS_POOR) {
                    if (prefConfig.bitrate > 5000) {
                        notificationOverlayView.setText(getResources().getString(R.string.slow_connection_msg));
                    }
                    else {
                        notificationOverlayView.setText(getResources().getString(R.string.poor_connection_msg));
                    }

                    requestedNotificationOverlayVisibility = View.VISIBLE;
                }
                else if (connectionStatus == MoonBridge.CONN_STATUS_OKAY) {
                    requestedNotificationOverlayVisibility = View.GONE;
                }

                if (!isHidingOverlays) {
                    notificationOverlayView.setVisibility(requestedNotificationOverlayVisibility);
                }
            }
        });
    }

    @Override
    public void connectionStarted() {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (spinner != null) {
                    spinner.dismiss();
                    spinner = null;
                }

                connected = true;
                connecting = false;
                boolean webrtcMic = conn != null && conn.canUseWebRtcMicrophone();
                hostSupportsMicrophone = webrtcMic || MoonBridge.canSendMicrophone();
                remoteMicrophone.bindConnection(getApplicationContext(), conn, webrtcMic, MoonBridge.getHostFeatureFlags());
                remoteMicrophone.setGain(microphoneGain);
                updateMicrophoneCapture();
                hostSupportsLocalCursor = (MoonBridge.getHostFeatureFlags() & MoonBridge.LI_FF_VELVET_LOCAL_CURSOR) != 0;
                localCursorModeSyncedToHost = false;
                LimeLog.info("Velvet Local Cursor host support: " + hostSupportsLocalCursor);
                updateLocalCursorMode();
                hostSupportsClipboardSync = conn != null && conn.hostSupportsClipboardSync();
                LimeLog.info("Velvet Clipboard Sync host support: " + hostSupportsClipboardSync);
                syncHostClipboardMode();
                if (!isHidingOverlays) {
                    streamKeyboardMenu.setVisibility(View.VISIBLE);
                }
                if (velvetBridgeClient != null && bridgeHost != null) {
                    velvetBridgeClient.connect(bridgeHost, bridgePort, bridgeHttpsPort, bridgeHostUuid);
                }
                updatePipAutoEnter();

                // Hide the mouse cursor now after a short delay.
                // Doing it before dismissing the spinner seems to be undone
                // when the spinner gets displayed. On Android Q, even now
                // is too early to capture. We will delay a second to allow
                // the spinner to dismiss before capturing.
                Handler h = new Handler();
                h.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        setInputGrabState(true);
                    }
                }, 500);

                // Keep the display on
                getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

                // Update GameManager state to indicate we're in game
                UiHelper.notifyStreamConnected(Game.this);

                hideSystemUi(1000);
            }
        });

        // Report this shortcut being used (off the main thread to prevent ANRs)
        ComputerDetails computer = new ComputerDetails();
        computer.name = pcName;
        computer.uuid = Game.this.getIntent().getStringExtra(EXTRA_PC_UUID);
        ShortcutHelper shortcutHelper = new ShortcutHelper(this);
        shortcutHelper.reportComputerShortcutUsed(computer);
        if (appName != null) {
            // This may be null if launched from the "Resume Session" PC context menu item
            shortcutHelper.reportGameLaunched(computer, app);
        }
    }

    @Override
    public void displayMessage(final String message) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                Toast.makeText(Game.this, message, Toast.LENGTH_LONG).show();
            }
        });
    }

    @Override
    public void displayTransientMessage(final String message) {
        if (!prefConfig.disableWarnings) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    Toast.makeText(Game.this, message, Toast.LENGTH_LONG).show();
                }
            });
        }
    }

    @Override
    public void rumble(short controllerNumber, short lowFreqMotor, short highFreqMotor) {
        LimeLog.info(String.format((Locale)null, "Rumble on gamepad %d: %04x %04x", controllerNumber, lowFreqMotor, highFreqMotor));

        controllerHandler.handleRumble(controllerNumber, lowFreqMotor, highFreqMotor);
    }

    @Override
    public void rumbleTriggers(short controllerNumber, short leftTrigger, short rightTrigger) {
        LimeLog.info(String.format((Locale)null, "Rumble on gamepad triggers %d: %04x %04x", controllerNumber, leftTrigger, rightTrigger));

        controllerHandler.handleRumbleTriggers(controllerNumber, leftTrigger, rightTrigger);
    }

    @Override
    public void setHdrMode(boolean enabled, byte[] hdrMetadata) {
        LimeLog.info("Display HDR mode: " + (enabled ? "enabled" : "disabled"));
        decoderRenderer.setHdrMode(enabled, hdrMetadata);
    }

    @Override
    public void setMotionEventState(short controllerNumber, byte motionType, short reportRateHz) {
        controllerHandler.handleSetMotionEventState(controllerNumber, motionType, reportRateHz);
    }

    @Override
    public void setControllerLED(short controllerNumber, byte r, byte g, byte b) {
        controllerHandler.handleSetControllerLED(controllerNumber, r, g, b);
    }

    @Override
    public void setCursorShape(final boolean visible, final int width, final int height,
                               final int hotspotX, final int hotspotY, final int shapeHash,
                               final byte[] rgbaData) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (localCursorView != null) {
                    localCursorView.updateCursorShape(visible, width, height, hotspotX, hotspotY, shapeHash, rgbaData);
                }
            }
        });
    }

    @Override
    public void setClipboardText(final String text, final boolean truncated) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (prefConfig == null || !prefConfig.syncClipboard || text == null || text.isEmpty()) {
                    return;
                }
                try {
                    ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                    if (clipboard != null) {
                        clipboard.setPrimaryClip(ClipData.newPlainText("Moonlight Velvet", text));
                        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                            displayTransientMessage(getString(R.string.stream_extras_clipboard_copied_toast));
                        }
                    }
                } catch (RuntimeException e) {
                    LimeLog.warning("Failed to update Android clipboard: " + e.getMessage());
                }
            }
        });
    }

    @Override
    public void onWebRtcMicSignal(final String json) {
        remoteMicrophone.onSignalMessage(json);
    }

    @Override
    public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
        if (!surfaceCreated) {
            throw new IllegalStateException("Surface changed before creation!");
        }

        if (!attemptedConnection) {
            attemptedConnection = true;

            // Update GameManager state to indicate we're "loading" while connecting
            UiHelper.notifyStreamConnecting(Game.this);

            decoderRenderer.setRenderTarget(holder);
            conn.start(new AndroidAudioRenderer(Game.this, prefConfig.enableAudioFx),
                    decoderRenderer, Game.this);
        }
    }

    @Override
    public void surfaceCreated(SurfaceHolder holder) {
        float desiredFrameRate;

        surfaceCreated = true;

        // Android will pick the lowest matching refresh rate for a given frame rate value, so we want
        // to report the true FPS value if refresh rate reduction is enabled. We also report the true
        // FPS value if there's no suitable matching refresh rate. In that case, Android could try to
        // select a lower refresh rate that avoids uneven pull-down (ex: 30 Hz for a 60 FPS stream on
        // a display that maxes out at 50 Hz).
        if (mayReduceRefreshRate() || desiredRefreshRate < prefConfig.fps) {
            desiredFrameRate = prefConfig.fps;
        }
        else {
            // Otherwise, we will pretend that our frame rate matches the refresh rate we picked in
            // prepareDisplayForRendering(). This will usually be the highest refresh rate that our
            // frame rate evenly divides into, which ensures the lowest possible display latency.
            desiredFrameRate = desiredRefreshRate;
        }

        // Tell the OS about our frame rate to allow it to adapt the display refresh rate appropriately
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            // We want to change frame rate even if it's not seamless, since prepareDisplayForRendering()
            // will not set the display mode on S+ if it only differs by the refresh rate. It depends
            // on us to trigger the frame rate switch here.
            holder.getSurface().setFrameRate(desiredFrameRate,
                    Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE,
                    Surface.CHANGE_FRAME_RATE_ALWAYS);
        }
        else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            holder.getSurface().setFrameRate(desiredFrameRate,
                    Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE);
        }
    }

    @Override
    public void surfaceDestroyed(SurfaceHolder holder) {
        if (!surfaceCreated) {
            throw new IllegalStateException("Surface destroyed before creation!");
        }

        if (attemptedConnection) {
            // Let the decoder know immediately that the surface is gone
            decoderRenderer.prepareForStop();

            if (connected) {
                stopConnection();
            }
        }
    }

    @Override
    public void mouseMove(int deltaX, int deltaY) {
        conn.sendMouseMove((short) deltaX, (short) deltaY);
    }

    @Override
    public void mouseButtonEvent(int buttonId, boolean down) {
        byte buttonIndex;

        switch (buttonId)
        {
        case EvdevListener.BUTTON_LEFT:
            buttonIndex = MouseButtonPacket.BUTTON_LEFT;
            break;
        case EvdevListener.BUTTON_MIDDLE:
            buttonIndex = MouseButtonPacket.BUTTON_MIDDLE;
            break;
        case EvdevListener.BUTTON_RIGHT:
            buttonIndex = MouseButtonPacket.BUTTON_RIGHT;
            break;
        case EvdevListener.BUTTON_X1:
            buttonIndex = MouseButtonPacket.BUTTON_X1;
            break;
        case EvdevListener.BUTTON_X2:
            buttonIndex = MouseButtonPacket.BUTTON_X2;
            break;
        default:
            LimeLog.warning("Unhandled button: "+buttonId);
            return;
        }

        if (down) {
            conn.sendMouseButtonDown(buttonIndex);
        }
        else {
            conn.sendMouseButtonUp(buttonIndex);
        }
    }

    @Override
    public void mouseVScroll(byte amount) {
        conn.sendMouseScroll(amount);
    }

    @Override
    public void mouseHScroll(byte amount) {
        conn.sendMouseHScroll(amount);
    }

    @Override
    public void keyboardEvent(boolean buttonDown, short keyCode) {
        short keyMap = keyboardTranslator.translate(keyCode, -1);
        if (keyMap != 0) {
            // handleSpecialKeys() takes the Android keycode
            if (handleSpecialKeys(keyCode, buttonDown)) {
                return;
            }

            sendKeyboardEvent(keyCode, keyMap, buttonDown, getModifierState(), (byte) 0);
        }
    }

    @Override
    public void onSystemUiVisibilityChange(int visibility) {
        // Don't do anything if we're not connected
        if (!connected) {
            return;
        }

        // This flag is set for all devices
        if ((visibility & View.SYSTEM_UI_FLAG_FULLSCREEN) == 0) {
            hideSystemUi(2000);
        }
        else if ((visibility & View.SYSTEM_UI_FLAG_HIDE_NAVIGATION) == 0) {
            hideSystemUi(2000);
        }
    }

    @Override
    public void onPerfUpdate(final String text) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                performanceOverlayView.setText(text);
            }
        });
    }

    @Override
    public void onUsbPermissionPromptStarting() {
        // Disable PiP auto-enter while the USB permission prompt is on-screen. This prevents
        // us from entering PiP while the user is interacting with the OS permission dialog.
        suppressPipRefCount++;
        updatePipAutoEnter();
    }

    @Override
    public void onUsbPermissionPromptCompleted() {
        suppressPipRefCount--;
        updatePipAutoEnter();
    }

    @Override
    public boolean onKey(View view, int keyCode, KeyEvent keyEvent) {
        switch (keyEvent.getAction()) {
            case KeyEvent.ACTION_DOWN:
                return handleKeyDown(keyEvent);
            case KeyEvent.ACTION_UP:
                return handleKeyUp(keyEvent);
            case KeyEvent.ACTION_MULTIPLE:
                return handleKeyMultiple(keyEvent);
            default:
                return false;
        }
    }
}
