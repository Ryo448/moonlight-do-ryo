package com.limelight.ui;

import android.app.Activity;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.slider.Slider;
import com.limelight.R;

/** Controls the microphone shared with the current streaming host. */
public final class MicrophoneSettingsDialog {
    public interface Listener {
        void onEnabledChanged(boolean enabled);
        void onMutedChanged(boolean muted);
        void onGainChanged(int gain);
        void onExportDiagnostics();
    }

    public interface DismissListener {
        void onDismiss(MicrophoneSettingsDialog dialog);
    }

    private final AlertDialog dialog;
    private final MaterialSwitch useMicrophone;
    private final MaterialSwitch mute;
    private final Slider gain;
    private final TextView volume;
    private final TextView status;
    private boolean updating;

    public MicrophoneSettingsDialog(Activity activity, int initialGain, Listener listener, DismissListener onDismiss) {
        View root = LayoutInflater.from(activity).inflate(R.layout.dialog_microphone_settings, null);
        useMicrophone = root.findViewById(R.id.streamMicrophoneUse);
        mute = root.findViewById(R.id.streamMicrophoneMute);
        gain = root.findViewById(R.id.streamMicrophoneGain);
        TextView volumeView = root.findViewById(R.id.streamMicrophoneGainValue);
        volume = volumeView;
        status = root.findViewById(R.id.streamMicrophoneStatus);
        MaterialButton exportButton = root.findViewById(R.id.streamMicrophoneExportDiagnostics);
        if (exportButton != null) {
            exportButton.setOnClickListener(v -> listener.onExportDiagnostics());
        }

        gain.setValue(initialGain);
        volume.setText(activity.getString(R.string.stream_microphone_volume_value, initialGain));
        gain.setLabelFormatter(value -> activity.getString(R.string.stream_microphone_volume_value, Math.round(value)));
        gain.addOnChangeListener((slider, value, fromUser) -> {
            int percent = Math.round(value);
            volume.setText(activity.getString(R.string.stream_microphone_volume_value, percent));
            if (fromUser) {
                listener.onGainChanged(percent);
            }
        });
        useMicrophone.setOnCheckedChangeListener((button, checked) -> {
            if (!updating) {
                listener.onEnabledChanged(checked);
            }
        });
        mute.setOnCheckedChangeListener((button, checked) -> {
            if (!updating) {
                listener.onMutedChanged(checked);
            }
        });
        dialog = new MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.stream_microphone_title)
                .setView(root)
                .setPositiveButton(android.R.string.ok, null)
                .create();
        dialog.setOnDismissListener(ignored -> onDismiss.onDismiss(this));
    }

    public void update(boolean supported, boolean enabled, boolean muted, boolean requesting, int statusText) {
        updating = true;
        useMicrophone.setEnabled(supported && !requesting);
        useMicrophone.setChecked(enabled);
        mute.setEnabled(enabled);
        mute.setChecked(muted);
        gain.setEnabled(supported);
        volume.setEnabled(supported);
        status.setText(statusText);
        updating = false;
    }

    public void show() {
        dialog.show();
    }

    public void dismiss() {
        dialog.dismiss();
    }
}
