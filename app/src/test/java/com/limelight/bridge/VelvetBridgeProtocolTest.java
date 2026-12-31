package com.limelight.bridge;

import org.json.JSONObject;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class VelvetBridgeProtocolTest {
    @Test
    public void parsesAppsStateCorrectly() throws Exception {
        String json = "{\"type\":\"apps.state\",\"apps\":["
                + "{\"id\":\"youtube\",\"name\":\"YouTube\",\"installed\":true,\"installKind\":\"edge_pwa\",\"running\":true,\"playing\":false,\"deepControl\":true,\"windowVisible\":false},"
                + "{\"id\":\"spotify\",\"name\":\"Spotify\",\"installed\":false,\"installKind\":\"none\",\"running\":false,\"playing\":false,\"deepControl\":false,\"windowVisible\":false}"
                + "]}";
        List<VelvetBridgeModels.RemoteAppInfo> apps = VelvetBridgeProtocol.parseAppsState(new JSONObject(json));
        assertEquals(2, apps.size());
        assertEquals(VelvetAppId.YOUTUBE, apps.get(0).appId);
        assertTrue(apps.get(0).installed);
        assertTrue(apps.get(0).running);
        assertEquals(VelvetAppId.SPOTIFY, apps.get(1).appId);
        assertFalse(apps.get(1).installed);
    }

    @Test
    public void parsesAndEstimatesMediaPosition() throws Exception {
        long now = 1_700_000_000_000L;
        String json = "{\"type\":\"media.state\",\"appId\":\"youtube_music\",\"playbackState\":\"playing\","
                + "\"title\":\"Track\",\"artist\":\"Artist\",\"album\":\"Album\","
                + "\"positionMs\":10000,\"durationMs\":60000,\"playbackRate\":1.0,\"updatedAtMs\":" + now + ","
                + "\"shuffle\":true,\"repeat\":\"list\",\"volume\":72,\"muted\":false,\"liked\":true,"
                + "\"adPlaying\":false,\"canSkipAd\":false}";
        VelvetBridgeModels.MediaPlaybackState state = VelvetBridgeProtocol.parseMediaState(new JSONObject(json));
        assertNotNull(state);
        assertEquals(VelvetAppId.YOUTUBE_MUSIC, state.appId);
        assertTrue(state.isPlaying());
        assertEquals(72, state.volume);
        assertEquals(15000L, state.estimatePositionMs(now + 5000L));
        assertEquals(60000L, state.estimatePositionMs(now + 90000L));
    }

    @Test
    public void buildsPairAndCommandMessages() throws Exception {
        JSONObject pair = new JSONObject(VelvetBridgeProtocol.buildPairMessage("123456", "dev-1", "Phone"));
        assertEquals("auth.pair", pair.getString("type"));
        assertEquals("123456", pair.getString("pin"));

        JSONObject vol = new JSONObject(VelvetBridgeProtocol.buildMediaCommand(VelvetAppId.SPOTIFY, "set_volume", 55L));
        assertEquals("media.command", vol.getString("type"));
        assertEquals("spotify", vol.getString("appId"));
        assertEquals(55L, vol.getLong("value"));
    }
}
