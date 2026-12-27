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
import com.limelight.preferences.PreferenceConfiguration;
import com.limelight.preferences.PreferenceConfiguration.ScreenOrientation;

/**
 * Velvet Material 3 dialog for configuring in-stream screen pinch-to-zoom and persistent screen orientation.
 */
public final class ScreenSettingsDialog {

    public interface Listener {
        void onAllowScreenZoomChanged(boolean allowZoom);
        void onFit16by9Changed(boolean fit16by9);
        void onScreenOrientationChanged(ScreenOrientation orientation);
    }

    private ScreenSettingsDialog() {
    }

    @DrawableRes
    public static int getOrientationIconRes(ScreenOrientation orientation) {
        return orientation == ScreenOrientation.PORTRAIT
                ? R.drawable.ic_velvet_orient_portrait
                : R.drawable.ic_velvet_orient_landscape;
    }

    @StringRes
    public static int getOrientationShortLabelRes(ScreenOrientation orientation) {
        return orientation == ScreenOrientation.PORTRAIT
                ? R.string.stream_screen_orient_portrait
                : R.string.stream_screen_orient_landscape;
    }

    public static AlertDialog show(
            final Activity activity,
            final PreferenceConfiguration config,
            final Listener listener,
            final Runnable onDismiss) {
        return show(activity, config, false, listener, onDismiss);
    }

    public static AlertDialog show(
            final Activity activity,
            final PreferenceConfiguration config,
            final boolean orientationOnly,
            final Listener listener,
            final Runnable onDismiss) {
        if (activity == null || activity.isFinishing() || config == null) {
            return null;
        }

        final View root = LayoutInflater.from(activity).inflate(R.layout.dialog_screen_settings, null);
        final AlertDialog dialog = new MaterialAlertDialogBuilder(activity)
                .setTitle(orientationOnly
                        ? R.string.stream_screen_section_orientation
                        : R.string.stream_screen_settings_title)
                .setView(root)
                .setPositiveButton(android.R.string.ok, null)
                .create();

        final ScreenOrientation[] orientState = { config.screenOrientation };

        final MaterialSwitch zoomSwitch = root.findViewById(R.id.screenAllowZoomSwitch);
        final MaterialCardView zoomCard = root.findViewById(R.id.screenAllowZoomCard);
        final MaterialSwitch fitSwitch = root.findViewById(R.id.screenFit16by9Switch);
        final MaterialCardView fitCard = root.findViewById(R.id.screenFit16by9Card);
        if (orientationOnly) {
            zoomCard.setVisibility(View.GONE);
            fitCard.setVisibility(View.GONE);
            root.findViewById(R.id.screenOrientSectionTitle).setVisibility(View.GONE);
        }
        zoomSwitch.setChecked(config.allowScreenZoom);
        styleZoomCard(activity, root, config.allowScreenZoom);
        zoomSwitch.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                styleZoomCard(activity, root, isChecked);
                if (listener != null) {
                    listener.onAllowScreenZoomChanged(isChecked);
                }
            }
        });
        zoomCard.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                zoomSwitch.toggle();
            }
        });

        fitSwitch.setChecked(config.fit16by9);
        styleFitCard(activity, root, config.fit16by9);
        fitSwitch.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                styleFitCard(activity, root, isChecked);
                if (listener != null) {
                    listener.onFit16by9Changed(isChecked);
                }
            }
        });
        fitCard.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                fitSwitch.toggle();
            }
        });

        final Runnable refreshOrientCards = new Runnable() {
            @Override
            public void run() {
                styleCard(activity, root,
                        R.id.screenOrientCardLandscape, R.id.screenOrientIconBgLandscape, R.id.screenOrientIconLandscape,
                        R.id.screenOrientTitleLandscape, 0, R.id.screenOrientCheckLandscape,
                        orientState[0] == ScreenOrientation.LANDSCAPE);
                styleCard(activity, root,
                        R.id.screenOrientCardPortrait, R.id.screenOrientIconBgPortrait, R.id.screenOrientIconPortrait,
                        R.id.screenOrientTitlePortrait, 0, R.id.screenOrientCheckPortrait,
                        orientState[0] == ScreenOrientation.PORTRAIT);
            }
        };
        refreshOrientCards.run();

        root.findViewById(R.id.screenOrientCardLandscape).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                orientState[0] = ScreenOrientation.LANDSCAPE;
                refreshOrientCards.run();
                if (listener != null) {
                    listener.onScreenOrientationChanged(ScreenOrientation.LANDSCAPE);
                }
            }
        });
        root.findViewById(R.id.screenOrientCardPortrait).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                orientState[0] = ScreenOrientation.PORTRAIT;
                refreshOrientCards.run();
                if (listener != null) {
                    listener.onScreenOrientationChanged(ScreenOrientation.PORTRAIT);
                }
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

    private static void styleZoomCard(Context context, View root, boolean active) {
        styleCard(context, root,
                R.id.screenAllowZoomCard, R.id.screenAllowZoomIconBg, R.id.screenAllowZoomIcon,
                R.id.screenAllowZoomTitle, R.id.screenAllowZoomDesc, 0, active);
    }

    private static void styleFitCard(Context context, View root, boolean active) {
        styleCard(context, root,
                R.id.screenFit16by9Card, R.id.screenFit16by9IconBg, R.id.screenFit16by9Icon,
                R.id.screenFit16by9Title, R.id.screenFit16by9Desc, 0, active);
    }

    private static void styleCard(
            Context context,
            View root,
            int cardId,
            int iconBgId,
            int iconId,
            int titleId,
            int descId,
            int checkId,
            boolean selected) {
        MaterialCardView card = root.findViewById(cardId);
        View iconBg = root.findViewById(iconBgId);
        ImageView icon = root.findViewById(iconId);
        TextView title = root.findViewById(titleId);
        TextView desc = descId != 0 ? root.findViewById(descId) : null;
        ImageView check = checkId != 0 ? root.findViewById(checkId) : null;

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
        if (desc != null) {
            desc.setTextColor(descColor);
        }
        if (check != null) {
            check.setImageResource(selected
                    ? R.drawable.ic_velvet_check_circle
                    : R.drawable.bg_velvet_radio_unchecked);
        }
    }
}
