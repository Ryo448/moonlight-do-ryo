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

import androidx.annotation.DrawableRes;
import androidx.annotation.StringRes;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;
import androidx.core.view.ViewCompat;
import androidx.core.widget.ImageViewCompat;

import com.google.android.material.card.MaterialCardView;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.limelight.R;
import com.limelight.preferences.PreferenceConfiguration.TouchMode;

/**
 * Velvet Material 3 dialog for switching between Trackpad, Direct Touch, and Touchscreen
 * modes directly from the in-stream menu without leaving the session.
 */
public final class TouchModeDialog {

    public interface Listener {
        void onTouchModeSelected(TouchMode mode);
        void onShowHostCursorChanged(boolean showHostCursor);
    }

    private TouchModeDialog() {
    }

    @DrawableRes
    public static int getIconRes(TouchMode mode) {
        if (mode == TouchMode.DIRECT_TOUCH) {
            return R.drawable.ic_velvet_touch_direct;
        }
        if (mode == TouchMode.NATIVE_TOUCH) {
            return R.drawable.ic_velvet_touch_screen;
        }
        return R.drawable.ic_velvet_touch_trackpad;
    }

    @StringRes
    public static int getShortLabelRes(TouchMode mode) {
        if (mode == TouchMode.DIRECT_TOUCH) {
            return R.string.stream_touch_mode_direct_short;
        }
        if (mode == TouchMode.NATIVE_TOUCH) {
            return R.string.stream_touch_mode_native_short;
        }
        return R.string.stream_touch_mode_trackpad_short;
    }

    public static AlertDialog show(
            final Activity activity,
            final TouchMode currentMode,
            final boolean showHostCursor,
            final Listener listener,
            final Runnable onDismiss) {
        if (activity == null || activity.isFinishing()) {
            return null;
        }

        final View root = LayoutInflater.from(activity).inflate(R.layout.dialog_touch_mode, null);

        final AlertDialog dialog = new MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.stream_touch_mode_title)
                .setView(root)
                .setPositiveButton(android.R.string.ok, null)
                .create();

        bindOptionCard(
                activity,
                root,
                R.id.touchModeCardTrackpad,
                R.id.touchModeIconBgTrackpad,
                R.id.touchModeIconTrackpad,
                R.id.touchModeTitleTrackpad,
                R.id.touchModeDescTrackpad,
                R.id.touchModeCheckTrackpad,
                TouchMode.TRACKPAD,
                currentMode == TouchMode.TRACKPAD,
                listener,
                dialog);

        bindOptionCard(
                activity,
                root,
                R.id.touchModeCardDirect,
                R.id.touchModeIconBgDirect,
                R.id.touchModeIconDirect,
                R.id.touchModeTitleDirect,
                R.id.touchModeDescDirect,
                R.id.touchModeCheckDirect,
                TouchMode.DIRECT_TOUCH,
                currentMode == TouchMode.DIRECT_TOUCH,
                listener,
                dialog);

        bindOptionCard(
                activity,
                root,
                R.id.touchModeCardNative,
                R.id.touchModeIconBgNative,
                R.id.touchModeIconNative,
                R.id.touchModeTitleNative,
                R.id.touchModeDescNative,
                R.id.touchModeCheckNative,
                TouchMode.NATIVE_TOUCH,
                currentMode == TouchMode.NATIVE_TOUCH,
                listener,
                dialog);

        final MaterialCardView hostCursorCard = root.findViewById(R.id.touchModeShowHostCursorCard);
        final MaterialSwitch hostCursorSwitch = root.findViewById(R.id.touchModeShowHostCursorSwitch);
        hostCursorSwitch.setChecked(showHostCursor);
        styleSwitchCard(activity, root, showHostCursor);
        hostCursorSwitch.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                styleSwitchCard(activity, root, isChecked);
                if (listener != null) {
                    listener.onShowHostCursorChanged(isChecked);
                }
            }
        });
        hostCursorCard.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hostCursorSwitch.toggle();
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

    private static void bindOptionCard(
            final Context context,
            View root,
            int cardId,
            int iconBgId,
            int iconId,
            int titleId,
            int descId,
            int checkId,
            final TouchMode mode,
            boolean selected,
            final Listener listener,
            final AlertDialog dialog) {
        MaterialCardView card = root.findViewById(cardId);
        View iconBg = root.findViewById(iconBgId);
        ImageView icon = root.findViewById(iconId);
        TextView title = root.findViewById(titleId);
        TextView desc = root.findViewById(descId);
        ImageView check = root.findViewById(checkId);

        int bgColor = ContextCompat.getColor(
                context,
                selected ? R.color.velvet_primary_container : R.color.velvet_surface_container);
        int strokeColor = ContextCompat.getColor(
                context,
                selected ? R.color.velvet_primary : R.color.velvet_outline_variant);
        int tileColor = ContextCompat.getColor(
                context,
                selected ? R.color.velvet_primary : R.color.velvet_surface_container_highest);
        int iconTint = ContextCompat.getColor(
                context,
                selected ? R.color.velvet_on_primary : R.color.velvet_on_surface);
        int titleColor = ContextCompat.getColor(
                context,
                selected ? R.color.velvet_on_primary_container : R.color.velvet_on_surface);
        int descColor = ContextCompat.getColor(
                context,
                selected ? R.color.velvet_on_primary_container : R.color.velvet_on_surface_variant);

        float density = context.getResources().getDisplayMetrics().density;
        card.setCardBackgroundColor(bgColor);
        card.setStrokeColor(strokeColor);
        card.setStrokeWidth(Math.max(1, Math.round((selected ? 1.5f : 1f) * density)));

        ViewCompat.setBackgroundTintList(iconBg, ColorStateList.valueOf(tileColor));
        ImageViewCompat.setImageTintList(icon, ColorStateList.valueOf(iconTint));
        title.setTextColor(titleColor);
        desc.setTextColor(descColor);
        check.setImageResource(selected
                ? R.drawable.ic_velvet_check_circle
                : R.drawable.bg_velvet_radio_unchecked);

        card.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (listener != null) {
                    listener.onTouchModeSelected(mode);
                }
                dialog.dismiss();
            }
        });
    }

    private static void styleSwitchCard(Context context, View root, boolean active) {
        MaterialCardView card = root.findViewById(R.id.touchModeShowHostCursorCard);
        View iconBg = root.findViewById(R.id.touchModeShowHostCursorIconBg);
        ImageView icon = root.findViewById(R.id.touchModeShowHostCursorIcon);
        TextView title = root.findViewById(R.id.touchModeShowHostCursorTitle);
        TextView desc = root.findViewById(R.id.touchModeShowHostCursorDesc);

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
