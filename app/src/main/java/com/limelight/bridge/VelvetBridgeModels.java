package com.limelight.bridge;

import java.util.Collections;
import java.util.List;

public final class VelvetBridgeModels {
    private VelvetBridgeModels() {
    }

    public static final class BridgeStatus {
        public final boolean connected;
        public final boolean agentOnline;
        public final boolean paired;
        public final int sessionId;
        public final String lastError;

        public BridgeStatus(boolean connected, boolean agentOnline, boolean paired, int sessionId, String lastError) {
            this.connected = connected;
            this.agentOnline = agentOnline;
            this.paired = paired;
            this.sessionId = sessionId;
            this.lastError = lastError;
        }
    }

    public static final class RemoteAppInfo {
        public final VelvetAppId appId;
        public final String name;
        public final boolean installed;
        public final String installKind;
        public final boolean running;
        public final boolean playing;
        public final boolean deepControl;
        public final boolean windowVisible;

        public RemoteAppInfo(VelvetAppId appId, String name, boolean installed, String installKind,
                             boolean running, boolean playing, boolean deepControl, boolean windowVisible) {
            this.appId = appId;
            this.name = name != null ? name : "";
            this.installed = installed;
            this.installKind = installKind != null ? installKind : "none";
            this.running = running;
            this.playing = playing;
            this.deepControl = deepControl;
            this.windowVisible = windowVisible;
        }
    }

    public static final class MediaPlaybackState {
        public final VelvetAppId appId;
        public final String playbackState;
        public final String title;
        public final String artist;
        public final String album;
        public final long positionMs;
        public final long durationMs;
        public final double playbackRate;
        public final long updatedAtMs;
        public final boolean shuffle;
        public final String repeat;
        public final int volume;
        public final boolean muted;
        public final boolean liked;
        public final boolean adPlaying;
        public final boolean canSkipAd;
        public final String artworkHash;
        public final String artworkBase64;
        public final String artworkUrl;
        public final String videoMode;
        public final boolean canSwitchVideoMode;
        public final boolean disliked;
        public final boolean subscribed;
        public final String channelAvatarUrl;
        public final String accountAvatarUrl;
        public final String videoQuality;

        public MediaPlaybackState(VelvetAppId appId, String playbackState, String title, String artist,
                                  String album, long positionMs, long durationMs, double playbackRate,
                                  long updatedAtMs, boolean shuffle, String repeat, int volume, boolean muted,
                                  boolean liked, boolean adPlaying, boolean canSkipAd,
                                  String artworkHash, String artworkBase64, String artworkUrl,
                                  String videoMode, boolean canSwitchVideoMode) {
            this(appId, playbackState, title, artist, album, positionMs, durationMs, playbackRate,
                    updatedAtMs, shuffle, repeat, volume, muted, liked, adPlaying, canSkipAd,
                    artworkHash, artworkBase64, artworkUrl, videoMode, canSwitchVideoMode,
                    false, false, null, null, null);
        }

        public MediaPlaybackState(VelvetAppId appId, String playbackState, String title, String artist,
                                  String album, long positionMs, long durationMs, double playbackRate,
                                  long updatedAtMs, boolean shuffle, String repeat, int volume, boolean muted,
                                  boolean liked, boolean adPlaying, boolean canSkipAd,
                                  String artworkHash, String artworkBase64, String artworkUrl,
                                  String videoMode, boolean canSwitchVideoMode,
                                  boolean disliked, boolean subscribed,
                                  String channelAvatarUrl, String accountAvatarUrl) {
            this(appId, playbackState, title, artist, album, positionMs, durationMs, playbackRate,
                    updatedAtMs, shuffle, repeat, volume, muted, liked, adPlaying, canSkipAd,
                    artworkHash, artworkBase64, artworkUrl, videoMode, canSwitchVideoMode,
                    disliked, subscribed, channelAvatarUrl, accountAvatarUrl, null);
        }

        public MediaPlaybackState(VelvetAppId appId, String playbackState, String title, String artist,
                                  String album, long positionMs, long durationMs, double playbackRate,
                                  long updatedAtMs, boolean shuffle, String repeat, int volume, boolean muted,
                                  boolean liked, boolean adPlaying, boolean canSkipAd,
                                  String artworkHash, String artworkBase64, String artworkUrl,
                                  String videoMode, boolean canSwitchVideoMode,
                                  boolean disliked, boolean subscribed,
                                  String channelAvatarUrl, String accountAvatarUrl,
                                  String videoQuality) {
            this.appId = appId;
            this.playbackState = playbackState != null ? playbackState : "stopped";
            this.title = title != null ? title : "";
            this.artist = artist != null ? artist : "";
            this.album = album != null ? album : "";
            this.positionMs = Math.max(0L, positionMs);
            this.durationMs = Math.max(0L, durationMs);
            this.playbackRate = playbackRate;
            this.updatedAtMs = updatedAtMs;
            this.shuffle = shuffle;
            this.repeat = repeat != null ? repeat : "none";
            this.volume = Math.max(0, Math.min(100, volume));
            this.muted = muted;
            this.liked = liked;
            this.adPlaying = adPlaying;
            this.canSkipAd = canSkipAd;
            this.artworkHash = artworkHash;
            this.artworkBase64 = artworkBase64;
            this.artworkUrl = artworkUrl;
            this.videoMode = videoMode;
            this.canSwitchVideoMode = canSwitchVideoMode;
            this.disliked = disliked;
            this.subscribed = subscribed;
            this.channelAvatarUrl = channelAvatarUrl;
            this.accountAvatarUrl = accountAvatarUrl;
            this.videoQuality = (videoQuality != null && !videoQuality.isEmpty()) ? videoQuality : "1080p";
        }

        public boolean isPlaying() {
            return "playing".equalsIgnoreCase(playbackState);
        }

        public boolean isVideoMode() {
            return "video".equalsIgnoreCase(videoMode);
        }

        public long estimatePositionMs(long nowEpochMs) {
            if (!isPlaying() || updatedAtMs <= 0L) {
                return durationMs > 0L ? Math.min(positionMs, durationMs) : positionMs;
            }
            double rate = playbackRate > 0.0 ? playbackRate : 1.0;
            long elapsed = Math.max(0L, nowEpochMs - updatedAtMs);
            long estimated = positionMs + Math.round(elapsed * rate);
            return durationMs > 0L ? Math.min(estimated, durationMs) : estimated;
        }
    }

    public static final class MediaItem {
        public final String id;
        public final String title;
        public final String subtitle;
        public final String duration;
        public final String thumbnailUrl;
        public final String uri;
        public final String kind;
        public final String channelAvatarUrl;
        public final String group;

        public MediaItem(String id, String title, String subtitle, String duration,
                         String thumbnailUrl, String uri, String kind) {
            this(id, title, subtitle, duration, thumbnailUrl, uri, kind, null, null);
        }

        public MediaItem(String id, String title, String subtitle, String duration,
                         String thumbnailUrl, String uri, String kind, String channelAvatarUrl) {
            this(id, title, subtitle, duration, thumbnailUrl, uri, kind, channelAvatarUrl, null);
        }

        public MediaItem(String id, String title, String subtitle, String duration,
                         String thumbnailUrl, String uri, String kind, String channelAvatarUrl, String group) {
            this.id = id != null ? id : "";
            this.title = title != null ? title : "";
            this.subtitle = subtitle != null ? subtitle : "";
            this.duration = duration != null ? duration : "";
            this.thumbnailUrl = thumbnailUrl;
            this.uri = uri;
            this.kind = kind != null ? kind : "video";
            this.channelAvatarUrl = channelAvatarUrl;
            this.group = group;
        }

        public boolean isContainer() {
            return "playlist".equalsIgnoreCase(kind)
                    || "album".equalsIgnoreCase(kind)
                    || "channel".equalsIgnoreCase(kind)
                    || "artist".equalsIgnoreCase(kind);
        }
    }

    public static final class ContainerHeader {
        public final String id;
        public final String title;
        public final String subtitle;
        public final String thumbnailUrl;
        public final String playAllUri;
        public final String kind;
        public final boolean subscribed;
        public final boolean saved;
        public final String topSongsBrowseId;
        public final String albumsBrowseId;
        public final String singlesBrowseId;
        public final String savePlaylistId;
        public final boolean autoplayEnabled;

        public ContainerHeader(String id, String title, String subtitle,
                               String thumbnailUrl, String playAllUri, String kind) {
            this(id, title, subtitle, thumbnailUrl, playAllUri, kind,
                    false, false, null, null, null, null, true);
        }

        public ContainerHeader(String id, String title, String subtitle,
                               String thumbnailUrl, String playAllUri, String kind,
                               boolean subscribed, boolean saved,
                               String topSongsBrowseId, String albumsBrowseId,
                               String singlesBrowseId, String savePlaylistId,
                               boolean autoplayEnabled) {
            this.id = id != null ? id : "";
            this.title = title != null ? title : "";
            this.subtitle = subtitle != null ? subtitle : "";
            this.thumbnailUrl = thumbnailUrl;
            this.playAllUri = playAllUri;
            this.kind = kind != null ? kind : "playlist";
            this.subscribed = subscribed;
            this.saved = saved;
            this.topSongsBrowseId = topSongsBrowseId;
            this.albumsBrowseId = albumsBrowseId;
            this.singlesBrowseId = singlesBrowseId;
            this.savePlaylistId = savePlaylistId;
            this.autoplayEnabled = autoplayEnabled;
        }
    }

    public static final class AppItemsPayload {
        public final VelvetAppId appId;
        public final String requestId;
        public final String section;
        public final boolean deepControl;
        public final List<MediaItem> items;
        public final String note;
        public final ContainerHeader container;

        public AppItemsPayload(VelvetAppId appId, String requestId, String section,
                               boolean deepControl, List<MediaItem> items, String note,
                               ContainerHeader container) {
            this.appId = appId;
            this.requestId = requestId != null ? requestId : "";
            this.section = section != null ? section : "home";
            this.deepControl = deepControl;
            this.items = items != null ? items : Collections.emptyList();
            this.note = note;
            this.container = container;
        }
    }
}
