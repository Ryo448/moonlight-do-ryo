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
import com.limelight.preferences.PreferenceConfiguration.KeyboardInputMode;
import com.limelight.preferences.PreferenceConfiguration.KeyboardOrientation;
import com.limelight.preferences.PreferenceConfiguration.KeyboardTriggerMode;

/**
 * Velvet Material 3 dialog for configuring the in-stream keyboard trigger,
 * preview/input mode, touch lock + zoom, and keyboard orientation.
 */
public final class KeyboardSettingsDialog {

    public interface Listener {
        void onTriggerModeChanged(KeyboardTriggerMode mode);
        void onInputModeChanged(KeyboardInputMode mode);
        void onLockTouchChanged(boolean locked);
        void onOrientationChanged(KeyboardOrientation orientation);
    }

    private KeyboardSettingsDialog() {
    }

    @StringRes
    public static int getInputModeShortLabelRes(KeyboardInputMode mode) {
        return mode == KeyboardInputMode.COMPOSE
                ? R.string.stream_kb_mode_compose_short
                : R.string.stream_kb_mode_instant_short;
    }

    public static AlertDialog show(
            final Activity activity,
            final PreferenceConfiguration config,
            final Listener listener,
            final Runnable onDismiss) {
        if (activity == null || activity.isFinishing() || config == null) {
            return null;
        }

        final View root = LayoutInflater.from(activity).inflate(R.layout.dialog_keyboard_settings, null);
        final AlertDialog dialog = new MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.stream_kb_settings_title)
                .setView(root)
                .setPositiveButton(android.R.string.ok, null)
                .create();

        final KeyboardTriggerMode[] triggerState = { config.keyboardTriggerMode };
        final KeyboardInputMode[] inputState = { config.keyboardInputMode };
        final KeyboardOrientation[] orientState = { config.keyboardOrientation };

        final Runnable refreshTriggerCards = new Runnable() {
            @Override
            public void run() {
                styleCard(activity, root,
                        R.id.kbTriggerCard3Fingers, R.id.kbTriggerIconBg3Fingers, R.id.kbTriggerIcon3Fingers,
                        R.id.kbTriggerTitle3Fingers, R.id.kbTriggerDesc3Fingers, R.id.kbTriggerCheck3Fingers,
                        triggerState[0] == KeyboardTriggerMode.THREE_FINGERS);
                styleCard(activity, root,
                        R.id.kbTriggerCardButton, R.id.kbTriggerIconBgButton, R.id.kbTriggerIconButton,
                        R.id.kbTriggerTitleButton, R.id.kbTriggerDescButton, R.id.kbTriggerCheckButton,
                        triggerState[0] == KeyboardTriggerMode.FLOATING_BUTTON);
            }
        };

        final Runnable refreshInputCards = new Runnable() {
            @Override
            public void run() {
                styleCard(activity, root,
                        R.id.kbModeCardInstant, R.id.kbModeIconBgInstant, R.id.kbModeIconInstant,
                        R.id.kbModeTitleInstant, R.id.kbModeDescInstant, R.id.kbModeCheckInstant,
                        inputState[0] == KeyboardInputMode.INSTANT);
                styleCard(activity, root,
                        R.id.kbModeCardCompose, R.id.kbModeIconBgCompose, R.id.kbModeIconCompose,
                        R.id.kbModeTitleCompose, R.id.kbModeDescCompose, R.id.kbModeCheckCompose,
                        inputState[0] == KeyboardInputMode.COMPOSE);
            }
        };

        final Runnable refreshOrientCards = new Runnable() {
            @Override
            public void run() {
                styleCard(activity, root,
                        R.id.kbOrientCardLandscape, R.id.kbOrientIconBgLandscape, R.id.kbOrientIconLandscape,
                        R.id.kbOrientTitleLandscape, 0, R.id.kbOrientCheckLandscape,
                        orientState[0] == KeyboardOrientation.LANDSCAPE);
                styleCard(activity, root,
                        R.id.kbOrientCardPortrait, R.id.kbOrientIconBgPortrait, R.id.kbOrientIconPortrait,
                        R.id.kbOrientTitlePortrait, 0, R.id.kbOrientCheckPortrait,
                        orientState[0] == KeyboardOrientation.PORTRAIT);
            }
        };

        refreshTriggerCards.run();
        refreshInputCards.run();
        refreshOrientCards.run();

        root.findViewById(R.id.kbTriggerCard3Fingers).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                triggerState[0] = KeyboardTriggerMode.THREE_FINGERS;
                refreshTriggerCards.run();
                if (listener != null) {
                    listener.onTriggerModeChanged(KeyboardTriggerMode.THREE_FINGERS);
                }
            }
        });
        root.findViewById(R.id.kbTriggerCardButton).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                triggerState[0] = KeyboardTriggerMode.FLOATING_BUTTON;
                refreshTriggerCards.run();
                if (listener != null) {
                    listener.onTriggerModeChanged(KeyboardTriggerMode.FLOATING_BUTTON);
                }
            }
        });

        root.findViewById(R.id.kbModeCardInstant).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                inputState[0] = KeyboardInputMode.INSTANT;
                refreshInputCards.run();
                if (listener != null) {
                    listener.onInputModeChanged(KeyboardInputMode.INSTANT);
                }
            }
        });
        root.findViewById(R.id.kbModeCardCompose).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                inputState[0] = KeyboardInputMode.COMPOSE;
                refreshInputCards.run();
                if (listener != null) {
                    listener.onInputModeChanged(KeyboardInputMode.COMPOSE);
                }
            }
        });

        final MaterialSwitch lockSwitch = root.findViewById(R.id.kbLockTouchSwitch);
        final MaterialCardView lockCard = root.findViewById(R.id.kbLockTouchCard);
        lockSwitch.setChecked(config.lockTouchWhileTyping);
        styleLockCard(activity, root, config.lockTouchWhileTyping);
        lockSwitch.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                styleLockCard(activity, root, isChecked);
                if (listener != null) {
                    listener.onLockTouchChanged(isChecked);
                }
            }
        });
        lockCard.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                lockSwitch.toggle();
            }
        });

        root.findViewById(R.id.kbOrientCardLandscape).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                orientState[0] = KeyboardOrientation.LANDSCAPE;
                refreshOrientCards.run();
                if (listener != null) {
                    listener.onOrientationChanged(KeyboardOrientation.LANDSCAPE);
                }
            }
        });
        root.findViewById(R.id.kbOrientCardPortrait).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                orientState[0] = KeyboardOrientation.PORTRAIT;
                refreshOrientCards.run();
                if (listener != null) {
                    listener.onOrientationChanged(KeyboardOrientation.PORTRAIT);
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

    private static void styleLockCard(Context context, View root, boolean active) {
        styleCard(context, root,
                R.id.kbLockTouchCard, R.id.kbLockTouchIconBg, R.id.kbLockTouchIcon,
                R.id.kbLockTouchTitle, R.id.kbLockTouchDesc, 0, active);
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
