package com.limelight.bridge;

import com.limelight.R;

public enum VelvetAppId {
    YOUTUBE("youtube", R.string.bridge_app_youtube, R.drawable.ic_velvet_app_youtube,
            R.string.bridge_install_youtube_hint),
    SPOTIFY("spotify", R.string.bridge_app_spotify, R.drawable.ic_velvet_app_spotify,
            R.string.bridge_install_spotify_hint),
    YOUTUBE_MUSIC("youtube_music", R.string.bridge_app_youtube_music, R.drawable.ic_velvet_app_ytmusic,
            R.string.bridge_install_ytmusic_hint);

    public final String id;
    public final int nameRes;
    public final int iconRes;
    public final int installHintRes;

    VelvetAppId(String id, int nameRes, int iconRes, int installHintRes) {
        this.id = id;
        this.nameRes = nameRes;
        this.iconRes = iconRes;
        this.installHintRes = installHintRes;
    }

    public static VelvetAppId fromId(String id) {
        if (id == null) {
            return null;
        }
        for (VelvetAppId app : values()) {
            if (app.id.equalsIgnoreCase(id)) {
                return app;
            }
        }
        return null;
    }
}
