package com.limelight.binding.audio;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.widget.Toast;

import androidx.core.content.FileProvider;

import com.limelight.R;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Date;
import java.util.Deque;
import java.util.Locale;

/**
 * Thread-safe bounded ring buffer and report exporter for WebRTC/legacy microphone diagnostics.
 * Lets users share complete capture + NetEq/host pipeline diagnostics directly from the app without ADB/SDK.
 */
public final class WebRtcMicDiagnostics {
    private static final int MAX_EVENTS = 250;

    private final Object lock = new Object();
    private final Deque<String> events = new ArrayDeque<>(MAX_EVENTS);
    private String transportMode = "off";
    private int currentSid = 0;
    private int hostFeatureFlags = 0;
    private String iceState = "NEW";
    private String peerState = "NEW";
    private boolean muted = false;
    private int gainPercent = 100;
    private String audioDeviceSummary = "unknown";
    private String clientStatsSummary = "";
    private String hostStatsJson = "";
    private String lastError = "";

    public void resetSession(int hostFeatureFlags) {
        synchronized (lock) {
            this.hostFeatureFlags = hostFeatureFlags;
            this.transportMode = "off";
            this.currentSid = 0;
            this.iceState = "NEW";
            this.peerState = "NEW";
            this.clientStatsSummary = "";
            this.hostStatsJson = "";
            this.lastError = "";
            recordLocked("session_reset hostFlags=0x" + Integer.toHexString(hostFeatureFlags));
        }
    }

    public void setTransportState(String mode, int sid) {
        synchronized (lock) {
            this.transportMode = mode != null ? mode : "unknown";
            this.currentSid = sid;
            recordLocked("transport=" + this.transportMode + " sid=" + sid);
        }
    }

    public void setIceState(String state) {
        synchronized (lock) {
            this.iceState = state != null ? state : "unknown";
            recordLocked("ice=" + this.iceState);
        }
    }

    public void setPeerState(String state) {
        synchronized (lock) {
            this.peerState = state != null ? state : "unknown";
            recordLocked("peer=" + this.peerState);
        }
    }

    public void setControls(boolean muted, int gainPercent) {
        synchronized (lock) {
            this.muted = muted;
            this.gainPercent = gainPercent;
        }
    }

    public void setAudioDeviceSummary(String summary) {
        synchronized (lock) {
            if (summary != null && !summary.isEmpty()) {
                this.audioDeviceSummary = summary;
                recordLocked("audio=" + summary);
            }
        }
    }

    public void setClientStatsSummary(String summary) {
        synchronized (lock) {
            this.clientStatsSummary = summary != null ? summary : "";
        }
    }

    public void setHostStatsJson(String json) {
        synchronized (lock) {
            this.hostStatsJson = json != null ? json : "";
        }
    }

    public void setLastError(String error) {
        synchronized (lock) {
            this.lastError = error != null ? error : "";
            if (!this.lastError.isEmpty()) {
                recordLocked("error=" + this.lastError);
            }
        }
    }

    public void recordEvent(String event) {
        if (event == null || event.isEmpty()) {
            return;
        }
        synchronized (lock) {
            recordLocked(event);
        }
    }

    public String buildReport(String appVersionName) {
        synchronized (lock) {
            StringBuilder sb = new StringBuilder(2048);
            SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS Z", Locale.US);
            sb.append("=== Moonlight Microphone Diagnostics ===\n");
            sb.append("generatedAt=").append(fmt.format(new Date())).append('\n');
            sb.append("appVersion=").append(appVersionName != null ? appVersionName : "unknown").append('\n');
            sb.append("device=").append(Build.MANUFACTURER).append(' ').append(Build.MODEL)
                    .append(" (Android ").append(Build.VERSION.RELEASE)
                    .append(", SDK ").append(Build.VERSION.SDK_INT).append(")\n");
            sb.append("transportMode=").append(transportMode).append('\n');
            sb.append("sid=").append(currentSid).append('\n');
            sb.append("hostFeatureFlags=0x").append(Integer.toHexString(hostFeatureFlags)).append('\n');
            sb.append("iceState=").append(iceState).append('\n');
            sb.append("peerState=").append(peerState).append('\n');
            sb.append("muted=").append(muted).append(", gainPercent=").append(gainPercent).append('\n');
            sb.append("audioCapture=").append(audioDeviceSummary).append('\n');
            if (!lastError.isEmpty()) {
                sb.append("lastError=").append(lastError).append('\n');
            }
            if (!clientStatsSummary.isEmpty()) {
                sb.append("\n[Android WebRTC Outbound Stats]\n").append(clientStatsSummary).append('\n');
            }
            if (!hostStatsJson.isEmpty()) {
                sb.append("\n[Windows Host NetEq / Sink Stats]\n").append(hostStatsJson).append('\n');
            }
            sb.append("\n[Recent Events (").append(events.size()).append(")]\n");
            for (String e : events) {
                sb.append(e).append('\n');
            }
            return sb.toString();
        }
    }

    public boolean hasEvents() {
        synchronized (lock) {
            return !events.isEmpty();
        }
    }

    public static void exportAndShare(Activity activity, String appVersionName, WebRtcMicDiagnostics diagnostics) {
        if (activity == null || diagnostics == null) {
            return;
        }
        String report = diagnostics.buildReport(appVersionName);
        if (report.isEmpty()) {
            Toast.makeText(activity, R.string.stream_microphone_export_empty, Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            File dir = new File(activity.getCacheDir(), "diagnostics");
            if (!dir.exists() && !dir.mkdirs()) {
                Toast.makeText(activity, R.string.stream_microphone_export_failed, Toast.LENGTH_LONG).show();
                return;
            }
            File outFile = new File(dir, "moonlight-mic-diagnostics.txt");
            try (FileOutputStream fos = new FileOutputStream(outFile)) {
                fos.write(report.getBytes(StandardCharsets.UTF_8));
            }
            Uri uri = FileProvider.getUriForFile(activity, activity.getPackageName() + ".fileprovider", outFile);
            Intent sendIntent = new Intent(Intent.ACTION_SEND);
            sendIntent.setType("text/plain");
            sendIntent.putExtra(Intent.EXTRA_SUBJECT, "Moonlight Microphone Diagnostics");
            sendIntent.putExtra(Intent.EXTRA_TEXT, report);
            sendIntent.putExtra(Intent.EXTRA_STREAM, uri);
            sendIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            activity.startActivity(Intent.createChooser(sendIntent, activity.getString(R.string.stream_microphone_export_diagnostics)));
        } catch (IOException | RuntimeException e) {
            Toast.makeText(activity, R.string.stream_microphone_export_failed, Toast.LENGTH_LONG).show();
        }
    }

    private void recordLocked(String message) {
        if (events.size() >= MAX_EVENTS) {
            events.removeFirst();
        }
        SimpleDateFormat fmt = new SimpleDateFormat("HH:mm:ss.SSS", Locale.US);
        events.addLast(fmt.format(new Date()) + " | " + message);
    }
}
