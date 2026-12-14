package com.limelight.ui;

import android.app.Activity;
import android.content.Context;
import android.content.DialogInterface;
import android.content.res.ColorStateList;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.CompoundButton;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;
import androidx.core.view.ViewCompat;
import androidx.core.widget.ImageViewCompat;

import com.google.android.material.card.MaterialCardView;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.limelight.R;
import com.limelight.preferences.PreferenceConfiguration;

/**
 * Velvet Material 3 dialog for Extras streaming tools (including opt-in PC -> Android clipboard sync).
 */
public final class ExtrasSettingsDialog {

    public interface Listener {
        void onSyncClipboardChanged(boolean enabled);
    }

    private ExtrasSettingsDialog() {
    }

    public static AlertDialog show(
            final Activity activity,
            final PreferenceConfiguration config,
            final boolean hostSupportsClipboardSync,
            final Listener listener,
            final Runnable onDismiss) {
        if (activity == null || activity.isFinishing() || config == null) {
            return null;
        }

        final View root = LayoutInflater.from(activity).inflate(R.layout.dialog_extras_settings, null);
        final AlertDialog dialog = new MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.stream_extras_settings_title)
                .setView(root)
                .setPositiveButton(android.R.string.ok, null)
                .create();

        final MaterialCardView clipboardCard = root.findViewById(R.id.extrasClipboardCard);
        final MaterialSwitch clipboardSwitch = root.findViewById(R.id.extrasClipboardSwitch);
        final TextView unsupportedHint = root.findViewById(R.id.extrasClipboardUnsupportedHint);

        unsupportedHint.setVisibility(hostSupportsClipboardSync ? View.GONE : View.VISIBLE);
        clipboardSwitch.setChecked(config.syncClipboard);
        styleClipboardCard(activity, root, config.syncClipboard);

        clipboardSwitch.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                styleClipboardCard(activity, root, isChecked);
                if (listener != null) {
                    listener.onSyncClipboardChanged(isChecked);
                }
            }
        });

        clipboardCard.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                clipboardSwitch.toggle();
            }
        });

        dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(DialogInterface dialogInterface) {
                if (onDismiss != null) {
                    onDismiss.run();
                }
            }
        });

        dialog.show();
        return dialog;
    }

    private static void styleClipboardCard(Context context, View root, boolean active) {
        MaterialCardView card = root.findViewById(R.id.extrasClipboardCard);
        View iconBg = root.findViewById(R.id.extrasClipboardIconBg);
        ImageView icon = root.findViewById(R.id.extrasClipboardIcon);
        TextView title = root.findViewById(R.id.extrasClipboardTitle);
        TextView desc = root.findViewById(R.id.extrasClipboardDesc);

        int bgColor = ContextCompat.getColor(
                context,
                active ? R.color.velvet_primary_container : R.color.velvet_surface_container);
        int strokeColor = ContextCompat.getColor(
                context,
                active ? R.color.velvet_primary : R.color.velvet_outline_variant);
        int tileColor = ContextCompat.getColor(
                context,
                active ? R.color.velvet_primary : R.color.velvet_surface_container_highest);
        int iconTint = ContextCompat.getColor(
                context,
                active ? R.color.velvet_on_primary : R.color.velvet_on_surface);
        int titleColor = ContextCompat.getColor(
                context,
                active ? R.color.velvet_on_primary_container : R.color.velvet_on_surface);
        int descColor = ContextCompat.getColor(
                context,
                active ? R.color.velvet_on_primary_container : R.color.velvet_on_surface_variant);

        float density = context.getResources().getDisplayMetrics().density;
        card.setCardBackgroundColor(bgColor);
        card.setStrokeColor(strokeColor);
        card.setStrokeWidth(Math.max(1, Math.round((active ? 1.5f : 1f) * density)));

        ViewCompat.setBackgroundTintList(iconBg, ColorStateList.valueOf(tileColor));
        ImageViewCompat.setImageTintList(icon, ColorStateList.valueOf(iconTint));
        title.setTextColor(titleColor);
        desc.setTextColor(descColor);
    }
}
