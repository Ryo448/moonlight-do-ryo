package com.limelight.binding.audio;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class WebRtcMicProtocolTest {
    @Test
    public void prefersOpusInBandFecWithoutDuplicateParameters() {
        String sdp = "v=0\r\n"
                + "m=audio 9 UDP/TLS/RTP/SAVPF 111\r\n"
                + "a=rtpmap:111 opus/48000/2\r\n"
                + "a=fmtp:111 minptime=20;useinbandfec=0;cbr=1\r\n";

        String munged = WebRtcMicProtocol.preferOpusFec(sdp);
        assertTrue(munged.contains("useinbandfec=1"));
        assertTrue(munged.contains("usedtx=0"));
        assertTrue(munged.contains("minptime=10"));
        assertTrue(munged.contains("maxaveragebitrate=64000"));
        assertTrue(munged.contains("cbr=1"));
        assertFalse(munged.contains("useinbandfec=0"));
    }

    @Test
    public void insertsOpusFmtpWhenMissing() {
        String sdp = "v=0\r\n"
                + "m=audio 9 UDP/TLS/RTP/SAVPF 111\r\n"
                + "a=rtpmap:111 opus/48000/2\r\n";

        String munged = WebRtcMicProtocol.preferOpusFec(sdp);
        assertTrue(munged.contains("a=fmtp:111 "));
        assertTrue(munged.contains("useinbandfec=1"));
    }

    @Test
    public void buildsAndParsesHostSignals() {
        String offer = WebRtcMicProtocol.buildOffer(4, "v=0\r\nm=audio 9", true, 500);
        assertNotNull(offer);
        assertTrue(offer.contains("\"sid\":4"));
        assertTrue(offer.contains("\"gain\":300"));
        assertTrue(offer.contains("\"muted\":true"));

        WebRtcMicProtocol.HostSignal ans = WebRtcMicProtocol.parseHostSignal(
                "{\"v\":1,\"sid\":4,\"type\":\"answer\",\"sdp\":\"v=0\\r\\nm=audio 5000\"}");
        assertNotNull(ans);
        assertEquals("answer", ans.type);
        assertEquals("v=0\r\nm=audio 5000", ans.sdp);

        WebRtcMicProtocol.HostSignal stats = WebRtcMicProtocol.parseHostSignal(
                "{\"v\":1,\"sid\":4,\"type\":\"stats\",\"stats\":{\"packetsLost\":2,\"sink\":\"wasapi\"}}");
        assertNotNull(stats);
        assertEquals("stats", stats.type);
        assertTrue(stats.statsJson.contains("\"packetsLost\":2"));

        assertNull(WebRtcMicProtocol.parseHostSignal("{\"v\":2,\"sid\":4,\"type\":\"state\",\"state\":\"ok\"}"));
        assertNull(WebRtcMicProtocol.parseHostSignal("{\"v\":1,\"sid\":0,\"type\":\"state\",\"state\":\"ok\"}"));
    }

    @Test
    public void recordsBoundedDiagnosticsReport() {
        WebRtcMicDiagnostics diag = new WebRtcMicDiagnostics();
        diag.resetSession(0x00100100);
        diag.setTransportState("webrtc", 3);
        diag.setIceState("CONNECTED");
        diag.setPeerState("CONNECTED");
        diag.setControls(false, 150);
        diag.setHostStatsJson("{\"packetsReceived\":100}");
        diag.setClientStatsSummary("outbound-rtp: packetsSent=100");
        String report = diag.buildReport("1.0-test");
        assertTrue(report.contains("transportMode=webrtc"));
        assertTrue(report.contains("packetsReceived"));
        assertTrue(report.contains("packetsSent=100"));
    }
}
