package com.limelight.binding.audio;

import android.annotation.SuppressLint;
import android.content.Context;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Process;

import com.limelight.LimeLog;
import com.limelight.nvstream.NvConnection;
import com.limelight.nvstream.jni.MoonBridge;

import org.webrtc.AudioSource;
import org.webrtc.AudioTrack;
import org.webrtc.DataChannel;
import org.webrtc.IceCandidate;
import org.webrtc.MediaConstraints;
import org.webrtc.MediaStream;
import org.webrtc.MediaStreamTrack;
import org.webrtc.PeerConnection;
import org.webrtc.PeerConnectionFactory;
import org.webrtc.RTCStats;
import org.webrtc.RTCStatsCollectorCallback;
import org.webrtc.RTCStatsReport;
import org.webrtc.RtpReceiver;
import org.webrtc.RtpTransceiver;
import org.webrtc.SdpObserver;
import org.webrtc.SessionDescription;
import org.webrtc.audio.JavaAudioDeviceModule;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Owns client microphone capture and transport:
 * - Preferred path (`LI_FF_WEBRTC_MIC_V1`): WebRTC `SEND_ONLY` audio track with RFC 7587 Opus in-band FEC over DTLS-SRTP.
 * - Fallback path (unpatched hosts with `0x100`): legacy `0x5510` Opus frames over ENet control channel.
 */
public final class RemoteMicrophone {
    private static final int SAMPLE_RATE = 48000;
    private static final int FRAME_SAMPLES = 960;
    private static final int CHANNEL = AudioFormat.CHANNEL_IN_MONO;
    private static final int PCM_FORMAT = AudioFormat.ENCODING_PCM_16BIT;
    private static final long STATS_POLL_INTERVAL_MS = 2000L;

    private static final AtomicInteger NEXT_SID = new AtomicInteger(1);
    private static volatile boolean webrtcFactoryInitialized = false;

    private volatile Context appContext;
    private final Runnable onError;
    private final Runnable onStateChanged;
    private final WebRtcMicDiagnostics diagnostics = new WebRtcMicDiagnostics();

    private NvConnection connection;
    private boolean useWebRtc;
    private boolean requested;
    private boolean muted;
    private volatile int gain = WebRtcMicProtocol.DEFAULT_GAIN_PERCENT;

    private WebRtcSession webrtcSession;
    private volatile boolean webrtcConnected;
    private LegacyCapture legacyCapture;
    private int sequence;
    private int timestamp;

    public RemoteMicrophone(Runnable onError, Runnable onStateChanged) {
        this.onError = onError;
        this.onStateChanged = onStateChanged;
    }

    public WebRtcMicDiagnostics getDiagnostics() {
        return diagnostics;
    }

    public synchronized void bindConnection(Context context, NvConnection conn, boolean supportsWebRtc, int hostFeatureFlags) {
        if (context != null) {
            this.appContext = context.getApplicationContext();
        }
        this.connection = conn;
        this.useWebRtc = conn != null && supportsWebRtc;
        this.webrtcConnected = false;
        if (conn == null) {
            setCapturing(false);
        } else {
            diagnostics.resetSession(hostFeatureFlags);
            diagnostics.recordEvent("bound_host supportsWebRtc=" + this.useWebRtc);
        }
    }

    public synchronized boolean isUsingWebRtc() {
        return useWebRtc;
    }

    public boolean isWebRtcConnected() {
        return webrtcConnected;
    }

    public synchronized void setGain(int gain) {
        this.gain = WebRtcMicProtocol.clampGainPercent(gain);
        diagnostics.setControls(this.muted, this.gain);
        if (webrtcSession != null) {
            webrtcSession.sendGain(this.gain);
        }
    }

    public synchronized void setMuted(boolean muted) {
        this.muted = muted;
        diagnostics.setControls(muted, this.gain);
        if (webrtcSession != null) {
            webrtcSession.setMuted(muted);
        }
        // In legacy mode, mute stops AudioRecord immediately via setCapturing; re-evaluate here if needed.
        if (!useWebRtc) {
            startOrStopLegacy();
        }
    }

    public synchronized void setCapturing(boolean enabled) {
        requested = enabled;
        if (!enabled) {
            webrtcConnected = false;
            stopWebRtcSession();
            stopLegacyCapture();
            diagnostics.setTransportState("off", 0);
            return;
        }
        if (useWebRtc && appContext != null) {
            stopLegacyCapture();
            if (webrtcSession == null) {
                startWebRtcSession();
            }
        } else {
            stopWebRtcSession();
            startOrStopLegacy();
        }
    }

    public synchronized boolean isRequested() {
        return requested;
    }

    public void onSignalMessage(String json) {
        WebRtcMicProtocol.HostSignal sig = WebRtcMicProtocol.parseHostSignal(json);
        if (sig == null) {
            diagnostics.recordEvent("ignored_invalid_host_signal");
            return;
        }
        if ("stats".equals(sig.type)) {
            diagnostics.setHostStatsJson(sig.statsJson);
            return;
        }
        WebRtcSession session;
        synchronized (this) {
            session = webrtcSession;
        }
        if (session != null) {
            session.handleHostSignal(sig);
        }
    }

    private void startWebRtcSession() {
        int sid = NEXT_SID.getAndIncrement();
        if (sid <= 0) {
            NEXT_SID.set(2);
            sid = 1;
        }
        try {
            diagnostics.setTransportState("webrtc", sid);
            diagnostics.setControls(muted, gain);
            WebRtcSession session = new WebRtcSession(sid, connection, muted, gain);
            webrtcSession = session;
            session.start();
        } catch (Throwable t) {
            LimeLog.warning("WebRTC microphone start failed (falling back safely, stream unaffected): " + t.getMessage());
            diagnostics.setLastError("startWebRtcSession: " + t.getClass().getSimpleName() + ": " + t.getMessage());
            webrtcSession = null;
            webrtcConnected = false;
            requested = false;
            if (onError != null) {
                onError.run();
            }
        }
    }

    private void stopWebRtcSession() {
        WebRtcSession existing = webrtcSession;
        webrtcSession = null;
        webrtcConnected = false;
        if (existing != null) {
            existing.stop();
        }
    }

    private void startOrStopLegacy() {
        boolean shouldRunLegacy = requested && !muted;
        if (!shouldRunLegacy && legacyCapture != null && !legacyCapture.cancelled) {
            legacyCapture.cancelled = true;
            if (legacyCapture.recorder != null) {
                stopRecorder(legacyCapture.recorder);
            }
        }
        if (shouldRunLegacy && legacyCapture == null && connection != null) {
            diagnostics.setTransportState("legacy_0x5510", 0);
            legacyCapture = new LegacyCapture();
            legacyCapture.start();
        }
    }

    private void stopLegacyCapture() {
        if (legacyCapture != null && !legacyCapture.cancelled) {
            legacyCapture.cancelled = true;
            if (legacyCapture.recorder != null) {
                stopRecorder(legacyCapture.recorder);
            }
        }
    }

    private static synchronized boolean ensureWebRtcInitialized(Context appContext) {
        if (webrtcFactoryInitialized) {
            return true;
        }
        PeerConnectionFactory.initialize(
                PeerConnectionFactory.InitializationOptions.builder(appContext)
                        .setEnableInternalTracer(false)
                        .createInitializationOptions()
        );
        webrtcFactoryInitialized = true;
        return true;
    }

    private static void stopRecorder(AudioRecord recorder) {
        if (recorder.getRecordingState() == AudioRecord.RECORDSTATE_RECORDING) {
            try {
                recorder.stop();
            } catch (IllegalStateException e) {
                LimeLog.warning("Android microphone stopped unexpectedly");
            }
        }
    }

    private final class WebRtcSession {
        private final int sid;
        private final NvConnection conn;
        private final HandlerThread thread;
        private final Handler handler;

        private PeerConnectionFactory factory;
        private JavaAudioDeviceModule audioDeviceModule;
        private AudioSource audioSource;
        private AudioTrack audioTrack;
        private PeerConnection peerConnection;
        private boolean closed;
        private volatile boolean stopRequested;
        private boolean currentMuted;
        private int currentGain;
        private boolean localOfferSent;
        private boolean remoteDescriptionApplied;
        private final List<IceCandidate> pendingLocalCandidates = new ArrayList<>();
        private final List<IceCandidate> pendingRemoteCandidates = new ArrayList<>();

        WebRtcSession(int sid, NvConnection conn, boolean muted, int gain) {
            this.sid = sid;
            this.conn = conn;
            this.currentMuted = muted;
            this.currentGain = gain;
            this.thread = new HandlerThread("WebRtcMic-" + sid, Process.THREAD_PRIORITY_AUDIO);
            this.thread.start();
            this.handler = new Handler(thread.getLooper());
        }

        void start() {
            handler.post(this::initOnWorker);
        }

        void setMuted(boolean muted) {
            handler.post(() -> {
                if (closed || stopRequested || currentMuted == muted) {
                    return;
                }
                currentMuted = muted;
                if (audioTrack != null) {
                    audioTrack.setEnabled(!muted);
                }
                if (localOfferSent) {
                    sendSignal(WebRtcMicProtocol.buildMute(sid, muted));
                }
                diagnostics.recordEvent("mute=" + muted);
            });
        }

        void sendGain(int gainPercent) {
            handler.post(() -> {
                if (closed || stopRequested || currentGain == gainPercent) {
                    return;
                }
                currentGain = gainPercent;
                if (localOfferSent) {
                    sendSignal(WebRtcMicProtocol.buildGain(sid, gainPercent));
                }
                diagnostics.recordEvent("gain=" + gainPercent);
            });
        }

        void handleHostSignal(WebRtcMicProtocol.HostSignal sig) {
            if (sig.sid != sid) {
                return;
            }
            handler.post(() -> handleSignalOnWorker(sig));
        }

        void stop() {
            stopSignaling();
            handler.post(this::teardownOnWorker);
        }

        private synchronized boolean sendSignal(String json) {
            return !stopRequested && transmitSignal(json);
        }

        private synchronized void stopSignaling() {
            if (!stopRequested) {
                stopRequested = true;
                // Order this stop before any offer from the next microphone session.
                transmitSignal(WebRtcMicProtocol.buildStop(sid));
            }
        }

        private boolean transmitSignal(String json) {
            if (conn != null && json != null) {
                int rc = conn.sendWebRtcMicSignal(json);
                if (rc != 0) {
                    diagnostics.recordEvent("send_signal_err=" + rc);
                }
                return rc == 0;
            }
            return false;
        }

        private void initOnWorker() {
            if (closed || stopRequested || conn == null) {
                return;
            }
            try {
                ensureWebRtcInitialized(appContext);

                AudioManager am = (AudioManager) appContext.getSystemService(Context.AUDIO_SERVICE);
                String sampleRateProp = am != null ? am.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE) : "unknown";
                diagnostics.setAudioDeviceSummary("VOICE_COMMUNICATION req=48000Hz mono hwOutRate=" + sampleRateProp);

                audioDeviceModule = JavaAudioDeviceModule.builder(appContext)
                        .setAudioSource(MediaRecorder.AudioSource.VOICE_COMMUNICATION)
                        .setAudioFormat(PCM_FORMAT)
                        .setSampleRate(SAMPLE_RATE)
                        .setUseStereoInput(false)
                        .setUseHardwareAcousticEchoCanceler(true)
                        .setUseHardwareNoiseSuppressor(true)
                        .setAudioRecordErrorCallback(new JavaAudioDeviceModule.AudioRecordErrorCallback() {
                            @Override
                            public void onWebRtcAudioRecordInitError(String errorMessage) {
                                handler.post(() -> failOnWorker("adm_init_error: " + errorMessage));
                            }

                            @Override
                            public void onWebRtcAudioRecordStartError(
                                    JavaAudioDeviceModule.AudioRecordStartErrorCode errorCode, String errorMessage) {
                                handler.post(() -> failOnWorker("adm_start_error " + errorCode + ": " + errorMessage));
                            }

                            @Override
                            public void onWebRtcAudioRecordError(String errorMessage) {
                                handler.post(() -> failOnWorker("adm_record_error: " + errorMessage));
                            }
                        })
                        .createAudioDeviceModule();

                factory = PeerConnectionFactory.builder()
                        .setAudioDeviceModule(audioDeviceModule)
                        .createPeerConnectionFactory();

                MediaConstraints audioConstraints = new MediaConstraints();
                audioConstraints.mandatory.add(new MediaConstraints.KeyValuePair("googEchoCancellation", "true"));
                audioConstraints.mandatory.add(new MediaConstraints.KeyValuePair("googNoiseSuppression", "true"));
                audioConstraints.mandatory.add(new MediaConstraints.KeyValuePair("googHighpassFilter", "true"));
                audioConstraints.mandatory.add(new MediaConstraints.KeyValuePair("googAutoGainControl", "false"));

                audioSource = factory.createAudioSource(audioConstraints);
                audioTrack = factory.createAudioTrack("moonlight-mic-" + sid, audioSource);
                audioTrack.setEnabled(!currentMuted);

                PeerConnection.RTCConfiguration rtcConfig = new PeerConnection.RTCConfiguration(Collections.emptyList());
                rtcConfig.sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN;
                rtcConfig.iceTransportsType = PeerConnection.IceTransportsType.ALL;
                rtcConfig.continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_ONCE;

                peerConnection = factory.createPeerConnection(rtcConfig, new PeerConnection.Observer() {
                    @Override
                    public void onSignalingChange(PeerConnection.SignalingState newState) {
                    }

                    @Override
                    public void onIceConnectionChange(PeerConnection.IceConnectionState newState) {
                        // Disposing a PeerConnection from a WebRTC callback can deadlock native teardown.
                        handler.post(() -> onIceStateOnWorker(newState));
                    }

                    @Override
                    public void onConnectionChange(PeerConnection.PeerConnectionState newState) {
                        diagnostics.setPeerState(newState.name());
                    }

                    @Override
                    public void onIceConnectionReceivingChange(boolean receiving) {
                    }

                    @Override
                    public void onIceGatheringChange(PeerConnection.IceGatheringState newState) {
                        diagnostics.recordEvent("ice_gathering=" + newState.name());
                    }

                    @Override
                    public void onIceCandidate(IceCandidate candidate) {
                        if (candidate != null) {
                            handler.post(() -> onLocalCandidateOnWorker(candidate));
                        }
                    }

                    @Override
                    public void onIceCandidatesRemoved(IceCandidate[] candidates) {
                    }

                    @Override
                    public void onAddStream(MediaStream stream) {
                    }

                    @Override
                    public void onRemoveStream(MediaStream stream) {
                    }

                    @Override
                    public void onDataChannel(DataChannel dataChannel) {
                    }

                    @Override
                    public void onRenegotiationNeeded() {
                    }

                    @Override
                    public void onAddTrack(RtpReceiver receiver, MediaStream[] mediaStreams) {
                    }

                    @Override
                    public void onTrack(RtpTransceiver transceiver) {
                    }
                });

                if (peerConnection == null) {
                    failOnWorker("createPeerConnection returned null");
                    return;
                }

                peerConnection.addTransceiver(
                        audioTrack,
                        new RtpTransceiver.RtpTransceiverInit(RtpTransceiver.RtpTransceiverDirection.SEND_ONLY)
                );

                MediaConstraints offerConstraints = new MediaConstraints();
                peerConnection.createOffer(new SimpleSdpObserver() {
                    @Override
                    public void onCreateSuccess(SessionDescription sdp) {
                        handler.post(() -> onOfferCreatedOnWorker(sdp));
                    }

                    @Override
                    public void onCreateFailure(String error) {
                        handler.post(() -> failOnWorker("createOffer: " + error));
                    }
                }, offerConstraints);

                handler.postDelayed(statsPollTask, STATS_POLL_INTERVAL_MS);
            } catch (Throwable t) {
                failOnWorker("init exception: " + t.getClass().getSimpleName() + ": " + t.getMessage());
            }
        }

        private void onOfferCreatedOnWorker(SessionDescription rawOffer) {
            if (closed || stopRequested || peerConnection == null || rawOffer == null) {
                return;
            }
            String mungedSdp = WebRtcMicProtocol.preferOpusFec(rawOffer.description);
            SessionDescription offer = new SessionDescription(rawOffer.type, mungedSdp);
            peerConnection.setLocalDescription(new SimpleSdpObserver() {
                @Override
                public void onSetSuccess() {
                    handler.post(() -> sendOfferOnWorker(offer));
                }

                @Override
                public void onSetFailure(String error) {
                    handler.post(() -> failOnWorker("setLocalDescription: " + error));
                }
            }, offer);
        }

        private void sendOfferOnWorker(SessionDescription offer) {
            if (closed || stopRequested) {
                return;
            }
            if (!sendSignal(WebRtcMicProtocol.buildOffer(sid, offer.description, currentMuted, currentGain))) {
                failOnWorker("offer_send_failed");
                return;
            }
            localOfferSent = true;
            diagnostics.recordEvent("offer_sent_fec=1");
            for (IceCandidate candidate : pendingLocalCandidates) {
                sendLocalCandidate(candidate);
            }
            pendingLocalCandidates.clear();
        }

        private void onLocalCandidateOnWorker(IceCandidate candidate) {
            if (closed || stopRequested) {
                return;
            }
            if (localOfferSent) {
                sendLocalCandidate(candidate);
            } else {
                pendingLocalCandidates.add(candidate);
            }
        }

        private void sendLocalCandidate(IceCandidate candidate) {
            sendSignal(WebRtcMicProtocol.buildCandidate(
                    sid, candidate.sdpMid, candidate.sdpMLineIndex, candidate.sdp));
        }

        private void onIceStateOnWorker(PeerConnection.IceConnectionState state) {
            if (closed || stopRequested) {
                return;
            }
            diagnostics.setIceState(state.name());
            if (state == PeerConnection.IceConnectionState.FAILED) {
                failOnWorker("ice_failed");
                return;
            }
            synchronized (RemoteMicrophone.this) {
                if (webrtcSession != this) {
                    return;
                }
                webrtcConnected = state == PeerConnection.IceConnectionState.CONNECTED
                        || state == PeerConnection.IceConnectionState.COMPLETED;
            }
            if (onStateChanged != null) {
                onStateChanged.run();
            }
        }

        private void handleSignalOnWorker(WebRtcMicProtocol.HostSignal sig) {
            if (closed || stopRequested || peerConnection == null) {
                return;
            }
            if ("answer".equals(sig.type)) {
                SessionDescription answer = new SessionDescription(SessionDescription.Type.ANSWER, sig.sdp);
                peerConnection.setRemoteDescription(new SimpleSdpObserver() {
                    @Override
                    public void onSetSuccess() {
                        handler.post(() -> {
                            if (closed || stopRequested || peerConnection == null) {
                                return;
                            }
                            remoteDescriptionApplied = true;
                            for (IceCandidate queued : pendingRemoteCandidates) {
                                peerConnection.addIceCandidate(queued);
                            }
                            pendingRemoteCandidates.clear();
                            diagnostics.recordEvent("remote_answer_applied");
                        });
                    }

                    @Override
                    public void onSetFailure(String error) {
                        handler.post(() -> failOnWorker("setRemoteDescription: " + error));
                    }
                }, answer);
            } else if ("candidate".equals(sig.type)) {
                IceCandidate candidate = new IceCandidate(sig.mid, sig.mline, sig.candidate);
                if (!remoteDescriptionApplied) {
                    pendingRemoteCandidates.add(candidate);
                } else {
                    peerConnection.addIceCandidate(candidate);
                }
            } else if ("state".equals(sig.type)) {
                diagnostics.recordEvent("host_state=" + sig.state + (sig.reason.isEmpty() ? "" : " (" + sig.reason + ")"));
                if ("failed".equals(sig.state)) {
                    failOnWorker("host_failed: " + sig.reason);
                }
            }
        }

        private final Runnable statsPollTask = new Runnable() {
            @Override
            public void run() {
                if (closed || stopRequested || peerConnection == null) {
                    return;
                }
                if (remoteDescriptionApplied) {
                    peerConnection.getStats(new RTCStatsCollectorCallback() {
                        @Override
                        public void onStatsDelivered(RTCStatsReport report) {
                            summarizeStatsReport(report);
                        }
                    });
                    sendSignal(WebRtcMicProtocol.buildStatsRequest(sid));
                }
                handler.postDelayed(this, STATS_POLL_INTERVAL_MS);
            }
        };

        private void summarizeStatsReport(RTCStatsReport report) {
            if (report == null) {
                return;
            }
            StringBuilder sb = new StringBuilder();
            for (RTCStats stat : report.getStatsMap().values()) {
                String type = stat.getType();
                if ("outbound-rtp".equals(type) || "media-source".equals(type) || "candidate-pair".equals(type)) {
                    Map<String, Object> m = stat.getMembers();
                    if ("candidate-pair".equals(type) && !"succeeded".equals(String.valueOf(m.get("state")))) {
                        continue;
                    }
                    sb.append(String.format(Locale.US, "%s: %s\n", type, m.toString()));
                }
            }
            if (sb.length() > 0) {
                diagnostics.setClientStatsSummary(sb.toString().trim());
            }
        }

        private void failOnWorker(String reason) {
            if (closed || stopRequested) {
                return;
            }
            LimeLog.warning("WebRTC mic error (" + sid + "): " + reason);
            diagnostics.setLastError(reason);
            stopSignaling();
            boolean wasCurrent;
            synchronized (RemoteMicrophone.this) {
                wasCurrent = webrtcSession == this;
                if (wasCurrent) {
                    webrtcSession = null;
                    webrtcConnected = false;
                    requested = false;
                }
            }
            teardownOnWorker();
            if (wasCurrent && onError != null) {
                onError.run();
            }
        }

        private void teardownOnWorker() {
            if (closed) {
                return;
            }
            closed = true;
            handler.removeCallbacksAndMessages(null);
            try {
                if (peerConnection != null) {
                    peerConnection.close();
                    peerConnection.dispose();
                    peerConnection = null;
                }
            } catch (Throwable ignored) {
            }
            try {
                if (audioTrack != null) {
                    audioTrack.dispose();
                    audioTrack = null;
                }
            } catch (Throwable ignored) {
            }
            try {
                if (audioSource != null) {
                    audioSource.dispose();
                    audioSource = null;
                }
            } catch (Throwable ignored) {
            }
            try {
                if (audioDeviceModule != null) {
                    audioDeviceModule.release();
                    audioDeviceModule = null;
                }
            } catch (Throwable ignored) {
            }
            try {
                if (factory != null) {
                    factory.dispose();
                    factory = null;
                }
            } catch (Throwable ignored) {
            }
            thread.quitSafely();
        }
    }

    private abstract static class SimpleSdpObserver implements SdpObserver {
        @Override
        public void onCreateSuccess(SessionDescription sdp) {
        }

        @Override
        public void onSetSuccess() {
        }

        @Override
        public void onCreateFailure(String error) {
        }

        @Override
        public void onSetFailure(String error) {
        }
    }

    private final class LegacyCapture extends Thread {
        private AudioRecord recorder;
        private volatile boolean cancelled;

        LegacyCapture() {
            super("Remote microphone (legacy)");
        }

        @Override
        public void run() {
            long encoder = 0;
            boolean failed = false;
            try {
                Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO);
                encoder = MoonBridge.createMicrophoneEncoder();
                failed = encoder == 0 || !record(encoder);
            } catch (IllegalStateException | IllegalArgumentException | SecurityException e) {
                LimeLog.warning("Remote microphone capture failed: " + e.getClass().getSimpleName());
                failed = true;
            } finally {
                MoonBridge.destroyMicrophoneEncoder(encoder);
                synchronized (RemoteMicrophone.this) {
                    if (recorder != null) {
                        stopRecorder(recorder);
                        recorder.release();
                    }
                    legacyCapture = null;
                    if (failed && !cancelled) {
                        requested = false;
                        if (onError != null) {
                            onError.run();
                        }
                    }
                    if (!useWebRtc) {
                        startOrStopLegacy();
                    }
                }
            }
        }

        @SuppressLint("MissingPermission")
        private boolean record(long encoder) {
            synchronized (RemoteMicrophone.this) {
                if (cancelled) {
                    return true;
                }
                int minBytes = AudioRecord.getMinBufferSize(SAMPLE_RATE, CHANNEL, PCM_FORMAT);
                if (minBytes <= 0) {
                    return false;
                }
                recorder = new AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                        SAMPLE_RATE, CHANNEL, PCM_FORMAT, Math.max(minBytes, FRAME_SAMPLES * 4));
                if (recorder.getState() != AudioRecord.STATE_INITIALIZED) {
                    return false;
                }
                recorder.startRecording();
                if (recorder.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) {
                    return false;
                }
            }

            short[] samples = new short[FRAME_SAMPLES];
            int offset = 0;
            while (!cancelled) {
                int read = recorder.read(samples, offset, FRAME_SAMPLES - offset);
                if (read <= 0) {
                    return cancelled;
                }
                offset += read;
                if (offset == FRAME_SAMPLES) {
                    synchronized (RemoteMicrophone.this) {
                        if (!cancelled) {
                            MoonBridge.sendMicrophoneFrame(encoder, samples, gain, sequence++, timestamp);
                            timestamp += FRAME_SAMPLES;
                        }
                    }
                    offset = 0;
                }
            }
            return true;
        }
    }
}
