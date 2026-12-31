package com.limelight.bridge;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Base64;
import android.util.LruCache;

import org.json.JSONException;
import org.json.JSONObject;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;
import okio.ByteString;

public final class VelvetBridgeClient {
    private static final String PREFS_NAME = "velvet_bridge_prefs";
    private static final String KEY_DEVICE_ID = "device_id";
    private static final long[] RECONNECT_DELAYS_MS = {2000L, 5000L, 10000L, 20000L, 30000L};

    public interface Listener {
        void onBridgeStatusChanged(VelvetBridgeModels.BridgeStatus status, boolean submittingPin);
        void onAppsUpdated(List<VelvetBridgeModels.RemoteAppInfo> apps);
        void onMediaStateUpdated(VelvetBridgeModels.MediaPlaybackState state, Bitmap artwork);
        void onAppItemsReceived(VelvetBridgeModels.AppItemsPayload payload);
        void onInstallPageOpened(VelvetAppId appId, boolean ok, String url);
        void onVideoFrameReceived(VelvetAppId appId, Bitmap frame);
        void onVideoH264Received(VelvetAppId appId, byte[] packet, int offset, int length, int width, int height, boolean keyFrame);
    }

    private final Context appContext;
    private final SharedPreferences prefs;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final OkHttpClient httpClient;
    private final LruCache<String, Bitmap> artworkCache = new LruCache<>(16);
    private final Map<VelvetAppId, VelvetBridgeModels.RemoteAppInfo> appsById = new HashMap<>();
    private final Map<VelvetAppId, VelvetBridgeModels.MediaPlaybackState> mediaByApp = new HashMap<>();
    private final String deviceId;
    private final Listener listener;
    private final ExecutorService videoDecodeExecutor = Executors.newSingleThreadExecutor();
    private final AtomicReference<byte[]> latestVideoFrame = new AtomicReference<>();
    private final AtomicBoolean videoDecodeScheduled = new AtomicBoolean(false);
    private VelvetAppId subscribedVideoApp;
    private int subscribedVideoMaxWidth = 640;
    private int subscribedVideoFps = 14;

    private String host;
    private int sunshinePort;
    private int httpsPort;
    private String hostUuid;
    private String tokenPrefKey;

    private WebSocket activeSocket;
    private boolean started;
    private boolean agentOnline;
    private boolean paired;
    private boolean submittingPin;
    private int sessionId = -1;
    private int reconnectAttempt;
    private String lastError;

    private final Runnable reconnectRunnable = new Runnable() {
        @Override
        public void run() {
            if (started) {
                openSocket();
            }
        }
    };

    public VelvetBridgeClient(Context context, Listener listener) {
        this.appContext = context.getApplicationContext();
        this.prefs = this.appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        this.listener = listener;
        this.httpClient = new OkHttpClient.Builder()
                .connectTimeout(3, TimeUnit.SECONDS)
                .readTimeout(0, TimeUnit.SECONDS)
                .pingInterval(20, TimeUnit.SECONDS)
                .build();

        String savedId = prefs.getString(KEY_DEVICE_ID, null);
        if (savedId == null || savedId.isEmpty()) {
            savedId = UUID.randomUUID().toString();
            prefs.edit().putString(KEY_DEVICE_ID, savedId).apply();
        }
        this.deviceId = savedId;
    }

    public void connect(String host, int sunshinePort, int httpsPort, String hostUuid) {
        if (host == null || host.trim().isEmpty()) {
            return;
        }
        this.host = host.trim();
        this.sunshinePort = sunshinePort;
        this.httpsPort = httpsPort;
        this.hostUuid = hostUuid != null ? hostUuid.trim() : "";
        this.tokenPrefKey = "token_" + (this.hostUuid.isEmpty() ? this.host : this.hostUuid);
        this.started = true;
        this.reconnectAttempt = 0;
        openSocket();
    }

    public void disconnect() {
        started = false;
        subscribedVideoApp = null;
        latestVideoFrame.set(null);
        mainHandler.removeCallbacks(reconnectRunnable);
        if (activeSocket != null) {
            try {
                activeSocket.close(1000, "disconnect");
            } catch (Exception ignored) {
            }
            activeSocket = null;
        }
        agentOnline = false;
        paired = false;
        submittingPin = false;
        lastError = null;
        notifyStatus();
    }

    public boolean isAgentOnline() {
        return agentOnline;
    }

    public boolean isPaired() {
        return paired;
    }

    public VelvetBridgeModels.RemoteAppInfo getAppInfo(VelvetAppId appId) {
        return appsById.get(appId);
    }

    public VelvetBridgeModels.MediaPlaybackState getMediaState(VelvetAppId appId) {
        return mediaByApp.get(appId);
    }

    public Bitmap getCachedArtwork(String hash) {
        if (hash == null || hash.isEmpty()) {
            return null;
        }
        return artworkCache.get(hash);
    }

    public void submitPin(String pin) {
        if (pin == null || pin.trim().length() != 6 || activeSocket == null) {
            return;
        }
        submittingPin = true;
        lastError = null;
        notifyStatus();
        String deviceName = Build.MANUFACTURER + " " + Build.MODEL;
        send(VelvetBridgeProtocol.buildPairMessage(pin.trim(), deviceId, deviceName));
    }

    public void refreshApps() {
        if (paired) {
            send(VelvetBridgeProtocol.buildAppsListMessage());
        }
    }

    public void openInstallPage(VelvetAppId appId) {
        if (paired && appId != null) {
            send(VelvetBridgeProtocol.buildAppInstallMessage(appId));
        }
    }

    public void launchApp(VelvetAppId appId, boolean background) {
        if (paired && appId != null) {
            send(VelvetBridgeProtocol.buildAppLaunchMessage(appId, background));
        }
    }

    public void controlAppWindow(VelvetAppId appId, String action) {
        if (paired && appId != null) {
            send(VelvetBridgeProtocol.buildAppWindowMessage(appId, action));
        }
    }

    public void sendMediaCommand(VelvetAppId appId, String command) {
        if (paired && appId != null) {
            send(VelvetBridgeProtocol.buildMediaCommand(appId, command));
        }
    }

    public void sendMediaCommand(VelvetAppId appId, String command, long value) {
        if (paired && appId != null) {
            send(VelvetBridgeProtocol.buildMediaCommand(appId, command, value));
        }
    }

    public void sendMediaCommand(VelvetAppId appId, String command, boolean value) {
        if (paired && appId != null) {
            send(VelvetBridgeProtocol.buildMediaCommand(appId, command, value));
        }
    }

    public void sendMediaCommand(VelvetAppId appId, String command, String value) {
        if (paired && appId != null) {
            send(VelvetBridgeProtocol.buildMediaCommand(appId, command, value));
        }
    }

    public void openContainer(VelvetAppId appId, String uri, String browseId) {
        if (paired && appId != null) {
            send(VelvetBridgeProtocol.buildOpenContainerMessage(appId, uri, browseId, UUID.randomUUID().toString()));
        }
    }

    public void subscribeVideo(VelvetAppId appId, int maxWidth, int fps) {
        if (appId == null) {
            return;
        }
        subscribedVideoApp = appId;
        subscribedVideoMaxWidth = maxWidth;
        subscribedVideoFps = fps;
        if (paired) {
            send(VelvetBridgeProtocol.buildVideoSubscribeMessage(appId, maxWidth, fps));
        }
    }

    public void unsubscribeVideo() {
        if (subscribedVideoApp != null) {
            subscribedVideoApp = null;
            latestVideoFrame.set(null);
            send(VelvetBridgeProtocol.buildVideoUnsubscribeMessage());
        }
    }

    public void requestVideoKeyframe(VelvetAppId appId) {
        if (paired && appId != null) {
            send(VelvetBridgeProtocol.buildVideoKeyframeMessage(appId));
        }
    }

    public void browse(VelvetAppId appId, String section) {
        if (paired && appId != null) {
            send(VelvetBridgeProtocol.buildBrowseMessage(appId, section, UUID.randomUUID().toString()));
        }
    }

    public void search(VelvetAppId appId, String query) {
        if (paired && appId != null) {
            send(VelvetBridgeProtocol.buildSearchMessage(appId, query, UUID.randomUUID().toString()));
        }
    }

    public void playItem(VelvetAppId appId, String itemId, String uri) {
        if (paired && appId != null) {
            send(VelvetBridgeProtocol.buildPlayItemMessage(appId, itemId, uri));
        }
    }

    private void send(String json) {
        WebSocket ws = activeSocket;
        if (ws != null) {
            ws.send(json);
        }
    }

    private void openSocket() {
        if (!started || host == null) {
            return;
        }
        if (activeSocket != null) {
            try {
                activeSocket.cancel();
            } catch (Exception ignored) {
            }
            activeSocket = null;
        }

        String formattedHost = host.contains(":") && !host.startsWith("[") ? "[" + host + "]" : host;
        String savedToken = prefs.getString(tokenPrefKey, "");
        String deviceName = Build.MANUFACTURER + " " + Build.MODEL;
        String url = "ws://" + formattedHost + ":" + VelvetBridgeProtocol.DEFAULT_PORT + "/ws"
                + "?sunshinePort=" + sunshinePort
                + "&httpsPort=" + httpsPort
                + "&hostUuid=" + encode(hostUuid)
                + "&deviceId=" + encode(deviceId)
                + "&deviceName=" + encode(deviceName)
                + "&token=" + encode(savedToken);

        Request request = new Request.Builder().url(url).build();
        activeSocket = httpClient.newWebSocket(request, new SocketHandler());
    }

    private void scheduleReconnect() {
        if (!started) {
            return;
        }
        mainHandler.removeCallbacks(reconnectRunnable);
        long delay = RECONNECT_DELAYS_MS[Math.min(reconnectAttempt, RECONNECT_DELAYS_MS.length - 1)];
        reconnectAttempt++;
        mainHandler.postDelayed(reconnectRunnable, delay);
    }

    private void handleMessage(String text) {
        try {
            JSONObject root = new JSONObject(text);
            String type = root.optString("type", "");
            switch (type) {
                case "hello":
                    sessionId = root.optInt("sessionId", -1);
                    agentOnline = root.optBoolean("agentOnline", false);
                    paired = root.optBoolean("paired", false);
                    submittingPin = false;
                    lastError = null;
                    if (!agentOnline) {
                        appsById.clear();
                    } else if (paired && subscribedVideoApp != null) {
                        send(VelvetBridgeProtocol.buildVideoSubscribeMessage(
                                subscribedVideoApp, subscribedVideoMaxWidth, subscribedVideoFps));
                    }
                    notifyStatus();
                    break;

                case "auth.result":
                    submittingPin = false;
                    boolean ok = root.optBoolean("ok", false);
                    if (ok) {
                        String token = root.optString("token", "");
                        if (!token.isEmpty()) {
                            prefs.edit().putString(tokenPrefKey, token).apply();
                        }
                        paired = true;
                        lastError = null;
                        if (subscribedVideoApp != null) {
                            send(VelvetBridgeProtocol.buildVideoSubscribeMessage(
                                    subscribedVideoApp, subscribedVideoMaxWidth, subscribedVideoFps));
                        }
                    } else {
                        paired = false;
                        lastError = root.optString("error", "invalid_pin");
                    }
                    notifyStatus();
                    break;

                case "apps.state":
                    List<VelvetBridgeModels.RemoteAppInfo> apps = VelvetBridgeProtocol.parseAppsState(root);
                    mainHandler.post(() -> {
                        appsById.clear();
                        for (VelvetBridgeModels.RemoteAppInfo app : apps) {
                            appsById.put(app.appId, app);
                        }
                        listener.onAppsUpdated(new ArrayList<>(apps));
                    });
                    break;

                case "media.state":
                    VelvetBridgeModels.MediaPlaybackState state = VelvetBridgeProtocol.parseMediaState(root);
                    if (state != null) {
                        Bitmap bitmap = resolveArtwork(state.artworkHash, state.artworkBase64);
                        mainHandler.post(() -> {
                            mediaByApp.put(state.appId, state);
                            listener.onMediaStateUpdated(state, bitmap);
                        });
                    }
                    break;

                case "app.items":
                    VelvetBridgeModels.AppItemsPayload items = VelvetBridgeProtocol.parseAppItems(root);
                    if (items != null) {
                        mainHandler.post(() -> listener.onAppItemsReceived(items));
                    }
                    break;

                case "app.install_opened":
                    VelvetAppId appId = VelvetAppId.fromId(root.optString("appId", ""));
                    boolean opened = root.optBoolean("ok", false);
                    String openedUrl = root.optString("url", "");
                    if (appId != null) {
                        mainHandler.post(() -> listener.onInstallPageOpened(appId, opened, openedUrl));
                    }
                    break;

                case "error":
                    if ("unauthorized".equals(root.optString("code", ""))) {
                        paired = false;
                        prefs.edit().remove(tokenPrefKey).apply();
                        notifyStatus();
                    }
                    break;
            }
        } catch (JSONException ignored) {
        }
    }

    private Bitmap resolveArtwork(String hash, String base64) {
        if (hash != null && !hash.isEmpty()) {
            Bitmap cached = artworkCache.get(hash);
            if (cached != null) {
                return cached;
            }
        }
        if (base64 == null || base64.isEmpty()) {
            return null;
        }
        try {
            byte[] bytes = Base64.decode(base64, Base64.DEFAULT);
            Bitmap bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
            if (bmp != null && hash != null && !hash.isEmpty()) {
                artworkCache.put(hash, bmp);
            }
            return bmp;
        } catch (Exception e) {
            return null;
        }
    }

    private void notifyStatus() {
        final VelvetBridgeModels.BridgeStatus status = new VelvetBridgeModels.BridgeStatus(
                activeSocket != null, agentOnline, paired, sessionId, lastError);
        final boolean isSubmitting = submittingPin;
        mainHandler.post(() -> listener.onBridgeStatusChanged(status, isSubmitting));
    }

    private static String encode(String value) {
        try {
            return URLEncoder.encode(value != null ? value : "", StandardCharsets.UTF_8.name());
        } catch (Exception e) {
            return "";
        }
    }

    private final class SocketHandler extends WebSocketListener {
        @Override
        public void onOpen(WebSocket webSocket, Response response) {
            reconnectAttempt = 0;
        }

        @Override
        public void onMessage(WebSocket webSocket, String text) {
            handleMessage(text);
        }

        @Override
        public void onMessage(WebSocket webSocket, ByteString bytes) {
            if (bytes == null || bytes.size() < 2) {
                return;
            }
            byte[] raw = bytes.toByteArray();
            int firstByte = raw[0] & 0xFF;
            if (VelvetBridgeProtocol.isH264VideoPacket(firstByte)) {
                if (raw.length <= 6) {
                    return;
                }
                VelvetAppId appId = VelvetBridgeProtocol.appIdFromVideoCode(firstByte);
                if (appId == null) {
                    return;
                }
                boolean keyFrame = (raw[1] & 1) != 0;
                int width = (raw[2] & 0xFF) | ((raw[3] & 0xFF) << 8);
                int height = (raw[4] & 0xFF) | ((raw[5] & 0xFF) << 8);
                listener.onVideoH264Received(appId, raw, 6, raw.length - 6, width, height, keyFrame);
                return;
            }

            latestVideoFrame.set(raw);
            if (videoDecodeScheduled.compareAndSet(false, true)) {
                videoDecodeExecutor.execute(() -> {
                    try {
                        byte[] packet = latestVideoFrame.getAndSet(null);
                        if (packet == null || packet.length < 2) {
                            return;
                        }
                        int appCode = packet[0] & 0xFF;
                        VelvetAppId appId = VelvetBridgeProtocol.appIdFromVideoCode(appCode);
                        if (appId == null) {
                            return;
                        }
                        Bitmap bmp = BitmapFactory.decodeByteArray(packet, 1, packet.length - 1);
                        if (bmp != null) {
                            mainHandler.post(() -> listener.onVideoFrameReceived(appId, bmp));
                        }
                    } finally {
                        videoDecodeScheduled.set(false);
                        if (latestVideoFrame.get() != null && videoDecodeScheduled.compareAndSet(false, true)) {
                            // Drain the newest frame if one arrived during decode.
                            videoDecodeExecutor.execute(() -> {
                                try {
                                    byte[] packet = latestVideoFrame.getAndSet(null);
                                    if (packet == null || packet.length < 2) return;
                                    VelvetAppId appId = VelvetBridgeProtocol.appIdFromVideoCode(packet[0] & 0xFF);
                                    if (appId == null) return;
                                    Bitmap bmp = BitmapFactory.decodeByteArray(packet, 1, packet.length - 1);
                                    if (bmp != null) {
                                        mainHandler.post(() -> listener.onVideoFrameReceived(appId, bmp));
                                    }
                                } finally {
                                    videoDecodeScheduled.set(false);
                                }
                            });
                        }
                    }
                });
            }
        }

        @Override
        public void onClosing(WebSocket webSocket, int code, String reason) {
            webSocket.close(1000, null);
        }

        @Override
        public void onClosed(WebSocket webSocket, int code, String reason) {
            if (activeSocket == webSocket) {
                activeSocket = null;
                agentOnline = false;
                paired = false;
                submittingPin = false;
                notifyStatus();
                mainHandler.post(() -> listener.onAppsUpdated(Collections.emptyList()));
                scheduleReconnect();
            }
        }

        @Override
        public void onFailure(WebSocket webSocket, Throwable t, Response response) {
            if (activeSocket == webSocket) {
                activeSocket = null;
                agentOnline = false;
                paired = false;
                submittingPin = false;
                notifyStatus();
                scheduleReconnect();
            }
        }
    }
}
