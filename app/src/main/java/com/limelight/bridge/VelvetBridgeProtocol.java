package com.limelight.bridge;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Explicit org.json protocol encoder/decoder (zero reflection, safe under R8 minification).
 */
public final class VelvetBridgeProtocol {
    public static final int DEFAULT_PORT = 47955;

    private VelvetBridgeProtocol() {
    }

    public static boolean isH264VideoPacket(int firstByte) {
        return (firstByte & 0x10) != 0;
    }

    public static VelvetAppId appIdFromVideoCode(int code) {
        int logical = code & 0x0F;
        if (logical == 1) return VelvetAppId.YOUTUBE;
        if (logical == 2) return VelvetAppId.YOUTUBE_MUSIC;
        return null;
    }

    public static String buildPairMessage(String pin, String deviceId, String deviceName) {
        try {
            JSONObject obj = new JSONObject();
            obj.put("type", "auth.pair");
            obj.put("pin", pin != null ? pin.trim() : "");
            obj.put("deviceId", deviceId != null ? deviceId : "");
            obj.put("deviceName", deviceName != null ? deviceName : "Moonlight");
            return obj.toString();
        } catch (JSONException e) {
            return "{}";
        }
    }

    public static String buildAppsListMessage() {
        return "{\"type\":\"apps.list\"}";
    }

    public static String buildAppInstallMessage(VelvetAppId appId) {
        return buildSimpleAppMessage("app.install", appId);
    }

    public static String buildAppLaunchMessage(VelvetAppId appId, boolean background) {
        try {
            JSONObject obj = new JSONObject();
            obj.put("type", "app.launch");
            obj.put("appId", appId.id);
            obj.put("background", background);
            return obj.toString();
        } catch (JSONException e) {
            return "{}";
        }
    }

    public static String buildAppWindowMessage(VelvetAppId appId, String action) {
        try {
            JSONObject obj = new JSONObject();
            obj.put("type", "app.window");
            obj.put("appId", appId.id);
            obj.put("action", action);
            return obj.toString();
        } catch (JSONException e) {
            return "{}";
        }
    }

    public static String buildMediaCommand(VelvetAppId appId, String command) {
        try {
            JSONObject obj = new JSONObject();
            obj.put("type", "media.command");
            obj.put("appId", appId.id);
            obj.put("command", command);
            return obj.toString();
        } catch (JSONException e) {
            return "{}";
        }
    }

    public static String buildMediaCommand(VelvetAppId appId, String command, long value) {
        try {
            JSONObject obj = new JSONObject();
            obj.put("type", "media.command");
            obj.put("appId", appId.id);
            obj.put("command", command);
            obj.put("value", value);
            return obj.toString();
        } catch (JSONException e) {
            return "{}";
        }
    }

    public static String buildMediaCommand(VelvetAppId appId, String command, boolean value) {
        try {
            JSONObject obj = new JSONObject();
            obj.put("type", "media.command");
            obj.put("appId", appId.id);
            obj.put("command", command);
            obj.put("value", value);
            return obj.toString();
        } catch (JSONException e) {
            return "{}";
        }
    }

    public static String buildMediaCommand(VelvetAppId appId, String command, String value) {
        try {
            JSONObject obj = new JSONObject();
            obj.put("type", "media.command");
            obj.put("appId", appId.id);
            obj.put("command", command);
            obj.put("value", value != null ? value : "");
            return obj.toString();
        } catch (JSONException e) {
            return "{}";
        }
    }

    public static String buildBrowseMessage(VelvetAppId appId, String section, String requestId) {
        try {
            JSONObject obj = new JSONObject();
            obj.put("type", "app.browse");
            obj.put("appId", appId.id);
            obj.put("section", section);
            obj.put("requestId", requestId);
            return obj.toString();
        } catch (JSONException e) {
            return "{}";
        }
    }

    public static String buildSearchMessage(VelvetAppId appId, String query, String requestId) {
        try {
            JSONObject obj = new JSONObject();
            obj.put("type", "app.search");
            obj.put("appId", appId.id);
            obj.put("query", query);
            obj.put("requestId", requestId);
            return obj.toString();
        } catch (JSONException e) {
            return "{}";
        }
    }

    public static String buildOpenContainerMessage(VelvetAppId appId, String uri, String browseId, String requestId) {
        try {
            JSONObject obj = new JSONObject();
            obj.put("type", "app.open_container");
            obj.put("appId", appId.id);
            obj.put("uri", uri != null ? uri : "");
            obj.put("browseId", browseId != null ? browseId : "");
            obj.put("requestId", requestId);
            return obj.toString();
        } catch (JSONException e) {
            return "{}";
        }
    }

    public static String buildPlayItemMessage(VelvetAppId appId, String itemId, String uri) {
        try {
            JSONObject obj = new JSONObject();
            obj.put("type", "app.play_item");
            obj.put("appId", appId.id);
            obj.put("itemId", itemId != null ? itemId : "");
            obj.put("uri", uri != null ? uri : "");
            return obj.toString();
        } catch (JSONException e) {
            return "{}";
        }
    }

    public static String buildVideoSubscribeMessage(VelvetAppId appId, int maxWidth, int fps) {
        try {
            JSONObject obj = new JSONObject();
            obj.put("type", "video.subscribe");
            obj.put("appId", appId.id);
            obj.put("maxWidth", maxWidth);
            obj.put("fps", fps);
            return obj.toString();
        } catch (JSONException e) {
            return "{}";
        }
    }

    public static String buildVideoUnsubscribeMessage() {
        return "{\"type\":\"video.unsubscribe\"}";
    }

    public static String buildVideoKeyframeMessage(VelvetAppId appId) {
        try {
            JSONObject obj = new JSONObject();
            obj.put("type", "video.keyframe");
            obj.put("appId", appId != null ? appId.id : "");
            return obj.toString();
        } catch (JSONException e) {
            return "{\"type\":\"video.keyframe\"}";
        }
    }

    private static String buildSimpleAppMessage(String type, VelvetAppId appId) {
        try {
            JSONObject obj = new JSONObject();
            obj.put("type", type);
            obj.put("appId", appId.id);
            return obj.toString();
        } catch (JSONException e) {
            return "{}";
        }
    }

    public static List<VelvetBridgeModels.RemoteAppInfo> parseAppsState(JSONObject root) {
        List<VelvetBridgeModels.RemoteAppInfo> list = new ArrayList<>();
        JSONArray arr = root.optJSONArray("apps");
        if (arr == null) {
            return list;
        }
        for (int i = 0; i < arr.length(); i++) {
            JSONObject el = arr.optJSONObject(i);
            if (el == null) {
                continue;
            }
            VelvetAppId appId = VelvetAppId.fromId(el.optString("id", ""));
            if (appId == null) {
                continue;
            }
            list.add(new VelvetBridgeModels.RemoteAppInfo(
                    appId,
                    el.optString("name", ""),
                    el.optBoolean("installed", false),
                    el.optString("installKind", "none"),
                    el.optBoolean("running", false),
                    el.optBoolean("playing", false),
                    el.optBoolean("deepControl", false),
                    el.optBoolean("windowVisible", false)
            ));
        }
        return list;
    }

    public static VelvetBridgeModels.MediaPlaybackState parseMediaState(JSONObject root) {
        VelvetAppId appId = VelvetAppId.fromId(root.optString("appId", ""));
        if (appId == null) {
            return null;
        }
        return new VelvetBridgeModels.MediaPlaybackState(
                appId,
                root.optString("playbackState", "stopped"),
                root.optString("title", ""),
                root.optString("artist", ""),
                root.optString("album", ""),
                root.optLong("positionMs", 0L),
                root.optLong("durationMs", 0L),
                root.optDouble("playbackRate", 1.0),
                root.optLong("updatedAtMs", System.currentTimeMillis()),
                root.optBoolean("shuffle", false),
                root.optString("repeat", "none"),
                root.optInt("volume", 100),
                root.optBoolean("muted", false),
                root.optBoolean("liked", false),
                root.optBoolean("adPlaying", false),
                root.optBoolean("canSkipAd", false),
                root.has("artworkHash") && !root.isNull("artworkHash") ? root.optString("artworkHash", null) : null,
                root.has("artworkBase64") && !root.isNull("artworkBase64") ? root.optString("artworkBase64", null) : null,
                root.has("artworkUrl") && !root.isNull("artworkUrl") ? root.optString("artworkUrl", null) : null,
                root.has("videoMode") && !root.isNull("videoMode") ? root.optString("videoMode", null) : null,
                root.optBoolean("canSwitchVideoMode", false),
                root.optBoolean("disliked", false),
                root.optBoolean("subscribed", false),
                root.has("channelAvatarUrl") && !root.isNull("channelAvatarUrl") ? root.optString("channelAvatarUrl", null) : null,
                root.has("accountAvatarUrl") && !root.isNull("accountAvatarUrl") ? root.optString("accountAvatarUrl", null) : null,
                root.has("videoQuality") && !root.isNull("videoQuality") ? root.optString("videoQuality", null) : null
        );
    }

    public static VelvetBridgeModels.AppItemsPayload parseAppItems(JSONObject root) {
        VelvetAppId appId = VelvetAppId.fromId(root.optString("appId", ""));
        if (appId == null) {
            return null;
        }
        List<VelvetBridgeModels.MediaItem> items = new ArrayList<>();
        JSONArray arr = root.optJSONArray("items");
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                JSONObject el = arr.optJSONObject(i);
                if (el == null) {
                    continue;
                }
                items.add(new VelvetBridgeModels.MediaItem(
                        el.optString("id", ""),
                        el.optString("title", ""),
                        el.optString("subtitle", ""),
                        el.optString("duration", ""),
                        el.isNull("thumbnailUrl") ? null : el.optString("thumbnailUrl", null),
                        el.isNull("uri") ? null : el.optString("uri", null),
                        el.optString("kind", "video"),
                        el.isNull("channelAvatarUrl") ? null : el.optString("channelAvatarUrl", null),
                        el.isNull("group") ? null : el.optString("group", null)
                ));
            }
        }
        VelvetBridgeModels.ContainerHeader container = null;
        JSONObject cObj = root.optJSONObject("container");
        if (cObj != null) {
            container = new VelvetBridgeModels.ContainerHeader(
                    cObj.optString("id", ""),
                    cObj.optString("title", ""),
                    cObj.optString("subtitle", ""),
                    cObj.isNull("thumbnailUrl") ? null : cObj.optString("thumbnailUrl", null),
                    cObj.isNull("playAllUri") ? null : cObj.optString("playAllUri", null),
                    cObj.optString("kind", "playlist"),
                    cObj.optBoolean("subscribed", false),
                    cObj.optBoolean("saved", false),
                    cObj.isNull("topSongsBrowseId") ? null : cObj.optString("topSongsBrowseId", null),
                    cObj.isNull("albumsBrowseId") ? null : cObj.optString("albumsBrowseId", null),
                    cObj.isNull("singlesBrowseId") ? null : cObj.optString("singlesBrowseId", null),
                    cObj.isNull("savePlaylistId") ? null : cObj.optString("savePlaylistId", null),
                    cObj.optBoolean("autoplayEnabled", true)
            );
        }
        return new VelvetBridgeModels.AppItemsPayload(
                appId,
                root.optString("requestId", ""),
                root.optString("section", "home"),
                root.optBoolean("deepControl", false),
                items,
                root.isNull("note") ? null : root.optString("note", null),
                container
        );
    }
}
