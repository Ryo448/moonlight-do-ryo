package com.limelight.preferences;

import android.app.Activity;
import android.content.Context;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.preference.PreferenceManager;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.DisplayMetrics;
import android.view.Display;
import android.view.DisplayCutout;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.WindowInsets;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;

import com.google.android.material.card.MaterialCardView;
import com.google.android.material.checkbox.MaterialCheckBox;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.slider.Slider;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.limelight.R;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Quick Velvet Material 3 dialog opened from the Live Signal Strip so users can
 * adjust preset or custom resolution, FPS, and bitrate without navigating to full settings.
 */
public final class QuickStreamProfileDialog {

    private static final int BITRATE_MIN_KBPS = 500;
    private static final int BITRATE_MAX_KBPS = 150000;
    private static final int BITRATE_STEP_KBPS = 500;

    private QuickStreamProfileDialog() {
    }

    private static final class OptionItem {
        final String label;
        final String value;

        OptionItem(String label, String value) {
            this.label = label;
            this.value = value;
        }
    }

    public static void show(final Activity activity, final Runnable onSaved) {
        if (activity == null || activity.isFinishing()) {
            return;
        }

        final SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(activity);
        final LayoutInflater inflater = LayoutInflater.from(activity);
        final View root = inflater.inflate(R.layout.dialog_quick_stream_profile, null);

        final ChipGroup resolutionChipGroup = root.findViewById(R.id.quickResolutionChipGroup);
        final MaterialCardView customCard = root.findViewById(R.id.quickCustomResCard);
        final MaterialCheckBox customCheck = root.findViewById(R.id.quickCustomResCheck);
        final TextInputLayout widthLayout = root.findViewById(R.id.quickCustomWidthLayout);
        final TextInputLayout heightLayout = root.findViewById(R.id.quickCustomHeightLayout);
        final TextInputEditText widthInput = root.findViewById(R.id.quickCustomWidth);
        final TextInputEditText heightInput = root.findViewById(R.id.quickCustomHeight);
        final ChipGroup fpsChipGroup = root.findViewById(R.id.quickFpsChipGroup);
        final TextView bitrateValueView = root.findViewById(R.id.quickBitrateValue);
        final Slider bitrateSlider = root.findViewById(R.id.quickBitrateSlider);

        final List<OptionItem> resolutionOptions = buildResolutionOptions(activity, prefs);
        final List<OptionItem> fpsOptions = buildFpsOptions(activity, prefs);

        for (OptionItem option : resolutionOptions) {
            Chip chip = (Chip) inflater.inflate(R.layout.item_velvet_choice_chip, resolutionChipGroup, false);
            chip.setId(View.generateViewId());
            chip.setText(option.label);
            chip.setTag(option.value);
            resolutionChipGroup.addView(chip);
        }

        for (OptionItem option : fpsOptions) {
            Chip chip = (Chip) inflater.inflate(R.layout.item_velvet_choice_chip, fpsChipGroup, false);
            chip.setId(View.generateViewId());
            chip.setText(option.label);
            chip.setTag(option.value);
            fpsChipGroup.addView(chip);
        }

        final boolean[] suppressListeners = { true };
        final String savedResPref = prefs.getString(
                PreferenceConfiguration.RESOLUTION_PREF_STRING,
                PreferenceConfiguration.DEFAULT_RESOLUTION);
        final boolean initialCustom = PreferenceConfiguration.RES_CUSTOM.equals(savedResPref);
        final String resolvedCurrentRes = PreferenceConfiguration.resolveResolutionString(prefs);

        // Pre-fill always-visible custom fields with saved custom resolution or current resolved resolution
        String initialCustomRes = prefs.getString(PreferenceConfiguration.CUSTOM_RESOLUTION_PREF_STRING, null);
        if (!PreferenceConfiguration.isValidResolutionString(initialCustomRes)) {
            initialCustomRes = resolvedCurrentRes;
        }
        String[] resParts = initialCustomRes.split("x");
        if (resParts.length == 2) {
            widthInput.setText(resParts[0]);
            widthInput.setSelection(resParts[0].length());
            heightInput.setText(resParts[1]);
            heightInput.setSelection(resParts[1].length());
        }

        final String[] lastPresetValue = {
                findChipIdByValue(resolutionChipGroup, resolvedCurrentRes) != View.NO_ID
                        ? resolvedCurrentRes
                        : PreferenceConfiguration.DEFAULT_RESOLUTION
        };

        if (initialCustom) {
            customCheck.setChecked(true);
            resolutionChipGroup.clearCheck();
            updateCustomCardHighlight(activity, customCard, true);
        } else {
            customCheck.setChecked(false);
            int targetId = findChipIdByValue(resolutionChipGroup, resolvedCurrentRes);
            if (targetId == View.NO_ID) {
                targetId = findChipIdByValue(resolutionChipGroup, PreferenceConfiguration.DEFAULT_RESOLUTION);
            }
            if (targetId != View.NO_ID) {
                resolutionChipGroup.check(targetId);
                Chip checkedChip = resolutionChipGroup.findViewById(targetId);
                if (checkedChip != null && checkedChip.getTag() instanceof String) {
                    lastPresetValue[0] = (String) checkedChip.getTag();
                }
            }
            updateCustomCardHighlight(activity, customCard, false);
        }

        // Initial FPS selection
        String savedFps = prefs.getString(
                PreferenceConfiguration.FPS_PREF_STRING,
                PreferenceConfiguration.DEFAULT_FPS);
        int fpsChipId = findChipIdByValue(fpsChipGroup, savedFps);
        if (fpsChipId == View.NO_ID) {
            fpsChipId = findChipIdByValue(fpsChipGroup, PreferenceConfiguration.DEFAULT_FPS);
        }
        if (fpsChipId != View.NO_ID) {
            fpsChipGroup.check(fpsChipId);
        }

        // Initial Bitrate slider
        int savedBitrate = prefs.getInt(
                PreferenceConfiguration.BITRATE_PREF_STRING,
                PreferenceConfiguration.getDefaultBitrate(resolvedCurrentRes, savedFps));
        int snappedBitrate = Math.max(
                BITRATE_MIN_KBPS,
                Math.min(BITRATE_MAX_KBPS, Math.round(savedBitrate / (float) BITRATE_STEP_KBPS) * BITRATE_STEP_KBPS));
        bitrateSlider.setValue(snappedBitrate);
        bitrateValueView.setText(formatBitrateMbps(snappedBitrate));
        bitrateSlider.addOnChangeListener(new Slider.OnChangeListener() {
            @Override
            public void onValueChange(@NonNull Slider slider, float value, boolean fromUser) {
                bitrateValueView.setText(formatBitrateMbps(Math.round(value)));
            }
        });

        suppressListeners[0] = false;

        resolutionChipGroup.setOnCheckedStateChangeListener(new ChipGroup.OnCheckedStateChangeListener() {
            @Override
            public void onCheckedChanged(@NonNull ChipGroup group, @NonNull List<Integer> checkedIds) {
                if (suppressListeners[0]) {
                    return;
                }
                if (checkedIds.isEmpty()) {
                    // Keep active preset selected unless user switched to custom mode
                    if (!customCheck.isChecked()) {
                        suppressListeners[0] = true;
                        int fallbackId = findChipIdByValue(group, lastPresetValue[0]);
                        if (fallbackId != View.NO_ID) {
                            group.check(fallbackId);
                        }
                        suppressListeners[0] = false;
                    }
                    return;
                }

                int checkedId = checkedIds.get(0);
                Chip selectedChip = group.findViewById(checkedId);
                if (selectedChip != null && selectedChip.getTag() instanceof String) {
                    lastPresetValue[0] = (String) selectedChip.getTag();
                }

                // Switching to a preset unchecks custom resolution WITHOUT clearing custom fields
                suppressListeners[0] = true;
                customCheck.setChecked(false);
                widthLayout.setError(null);
                heightLayout.setError(null);
                updateCustomCardHighlight(activity, customCard, false);
                suppressListeners[0] = false;
            }
        });

        TextWatcher customFieldWatcher = new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                if (suppressListeners[0]) {
                    return;
                }
                widthLayout.setError(null);
                heightLayout.setError(null);
                if (!customCheck.isChecked()) {
                    suppressListeners[0] = true;
                    customCheck.setChecked(true);
                    resolutionChipGroup.clearCheck();
                    updateCustomCardHighlight(activity, customCard, true);
                    suppressListeners[0] = false;
                }
            }
        };
        widthInput.addTextChangedListener(customFieldWatcher);
        heightInput.addTextChangedListener(customFieldWatcher);

        customCheck.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                if (suppressListeners[0]) {
                    return;
                }
                suppressListeners[0] = true;
                if (isChecked) {
                    resolutionChipGroup.clearCheck();
                    updateCustomCardHighlight(activity, customCard, true);
                } else {
                    widthLayout.setError(null);
                    heightLayout.setError(null);
                    updateCustomCardHighlight(activity, customCard, false);
                    int restoreId = findChipIdByValue(resolutionChipGroup, lastPresetValue[0]);
                    if (restoreId == View.NO_ID) {
                        restoreId = findChipIdByValue(resolutionChipGroup, PreferenceConfiguration.DEFAULT_RESOLUTION);
                    }
                    if (restoreId != View.NO_ID) {
                        resolutionChipGroup.check(restoreId);
                    }
                }
                suppressListeners[0] = false;
            }
        });

        heightInput.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView v, int actionId, KeyEvent event) {
                if (actionId == EditorInfo.IME_ACTION_DONE) {
                    InputMethodManager imm = (InputMethodManager) activity.getSystemService(Context.INPUT_METHOD_SERVICE);
                    if (imm != null) {
                        imm.hideSoftInputFromWindow(v.getWindowToken(), 0);
                    }
                    v.clearFocus();
                    return true;
                }
                return false;
            }
        });

        final AlertDialog dialog = new MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.velvet_quick_profile_title)
                .setView(root)
                .setPositiveButton(R.string.velvet_quick_save, null)
                .setNegativeButton(android.R.string.cancel, null)
                .create();

        dialog.setOnShowListener(new DialogInterface.OnShowListener() {
            @Override
            public void onShow(DialogInterface d) {
                Button applyButton = dialog.getButton(DialogInterface.BUTTON_POSITIVE);
                applyButton.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        Integer customW = tryParseDimension(widthInput);
                        Integer customH = tryParseDimension(heightInput);
                        boolean useCustom = customCheck.isChecked();

                        if (useCustom) {
                            String rangeError = activity.getString(
                                    R.string.custom_resolution_invalid_range,
                                    PreferenceConfiguration.MIN_CUSTOM_RESOLUTION,
                                    PreferenceConfiguration.MAX_CUSTOM_RESOLUTION);
                            if (customW == null) {
                                widthLayout.setError(rangeError);
                                widthInput.requestFocus();
                                return;
                            }
                            if (customH == null) {
                                heightLayout.setError(rangeError);
                                heightInput.requestFocus();
                                return;
                            }
                        }

                        SharedPreferences.Editor editor = prefs.edit();
                        if (customW != null && customH != null) {
                            // Always preserve valid custom dimensions even when a preset is selected
                            editor.putString(PreferenceConfiguration.CUSTOM_RESOLUTION_PREF_STRING, customW + "x" + customH);
                        }

                        if (useCustom) {
                            editor.putString(PreferenceConfiguration.RESOLUTION_PREF_STRING, PreferenceConfiguration.RES_CUSTOM);
                        } else {
                            String selectedPreset = lastPresetValue[0];
                            int checkedResId = resolutionChipGroup.getCheckedChipId();
                            Chip checkedResChip = checkedResId != View.NO_ID
                                    ? resolutionChipGroup.findViewById(checkedResId)
                                    : null;
                            if (checkedResChip != null && checkedResChip.getTag() instanceof String) {
                                selectedPreset = (String) checkedResChip.getTag();
                            }
                            editor.putString(PreferenceConfiguration.RESOLUTION_PREF_STRING, selectedPreset);
                        }

                        int checkedFpsId = fpsChipGroup.getCheckedChipId();
                        Chip checkedFpsChip = checkedFpsId != View.NO_ID
                                ? fpsChipGroup.findViewById(checkedFpsId)
                                : null;
                        String selectedFps = checkedFpsChip != null && checkedFpsChip.getTag() instanceof String
                                ? (String) checkedFpsChip.getTag()
                                : PreferenceConfiguration.DEFAULT_FPS;
                        editor.putString(PreferenceConfiguration.FPS_PREF_STRING, selectedFps);

                        int selectedBitrate = Math.round(bitrateSlider.getValue());
                        editor.putInt(PreferenceConfiguration.BITRATE_PREF_STRING, selectedBitrate);
                        editor.apply();

                        dialog.dismiss();
                        if (onSaved != null) {
                            onSaved.run();
                        }
                    }
                });
            }
        });

        dialog.show();
    }

    private static void updateCustomCardHighlight(Context context, MaterialCardView card, boolean active) {
        int strokeColor = ContextCompat.getColor(
                context,
                active ? R.color.velvet_primary : R.color.velvet_outline_variant);
        float density = context.getResources().getDisplayMetrics().density;
        int strokePx = Math.max(1, Math.round((active ? 1.5f : 1f) * density));
        card.setStrokeColor(strokeColor);
        card.setStrokeWidth(strokePx);
    }

    private static int findChipIdByValue(ChipGroup group, String targetValue) {
        if (targetValue == null) {
            return View.NO_ID;
        }
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            Object tag = child.getTag();
            if (tag instanceof String && targetValue.equalsIgnoreCase((String) tag)) {
                return child.getId();
            }
        }
        return View.NO_ID;
    }

    private static Integer tryParseDimension(TextInputEditText input) {
        Editable editable = input.getText();
        String text = editable != null ? editable.toString().trim() : "";
        try {
            int val = Integer.parseInt(text);
            if (val >= PreferenceConfiguration.MIN_CUSTOM_RESOLUTION &&
                    val <= PreferenceConfiguration.MAX_CUSTOM_RESOLUTION) {
                return val;
            }
        } catch (NumberFormatException ignored) {
        }
        return null;
    }

    private static String formatBitrateMbps(int bitrateKbps) {
        if (bitrateKbps % 1000 == 0) {
            return (bitrateKbps / 1000) + " Mbps";
        }
        return String.format(Locale.US, "%.1f Mbps", bitrateKbps / 1000.0f);
    }

    private static List<OptionItem> buildResolutionOptions(Activity activity, SharedPreferences prefs) {
        List<OptionItem> options = new ArrayList<>();
        String[] names = activity.getResources().getStringArray(R.array.resolution_names);
        String[] values = activity.getResources().getStringArray(R.array.resolution_values);
        for (int i = 0; i < Math.min(names.length, values.length); i++) {
            options.add(new OptionItem(names[i], values[i]));
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Display display = activity.getWindowManager().getDefaultDisplay();
            boolean isTv = activity.getPackageManager().hasSystemFeature(PackageManager.FEATURE_TELEVISION);
            boolean hasInsets = false;

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                DisplayCutout cutout = null;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cutout = display.getCutout();
                } else {
                    WindowInsets rootInsets = activity.getWindow().getDecorView().getRootWindowInsets();
                    if (rootInsets != null) {
                        cutout = rootInsets.getDisplayCutout();
                    }
                }
                if (cutout != null) {
                    int widthInsets = cutout.getSafeInsetLeft() + cutout.getSafeInsetRight();
                    int heightInsets = cutout.getSafeInsetBottom() + cutout.getSafeInsetTop();
                    if (widthInsets != 0 || heightInsets != 0) {
                        DisplayMetrics metrics = new DisplayMetrics();
                        display.getRealMetrics(metrics);
                        int w = Math.max(metrics.widthPixels - widthInsets, metrics.heightPixels - heightInsets);
                        int h = Math.min(metrics.widthPixels - widthInsets, metrics.heightPixels - heightInsets);
                        addNativeResolutionOptions(activity, options, w, h, false);
                        hasInsets = true;
                    }
                }
            }

            for (Display.Mode mode : display.getSupportedModes()) {
                int w = Math.max(mode.getPhysicalWidth(), mode.getPhysicalHeight());
                int h = Math.min(mode.getPhysicalWidth(), mode.getPhysicalHeight());
                if (!isTv || w > 3840 || h > 2160) {
                    addNativeResolutionOptions(activity, options, w, h, hasInsets);
                }
            }
        }

        // Ensure current non-custom saved resolution is always present
        String savedRes = prefs.getString(
                PreferenceConfiguration.RESOLUTION_PREF_STRING,
                PreferenceConfiguration.DEFAULT_RESOLUTION);
        if (!PreferenceConfiguration.RES_CUSTOM.equals(savedRes) &&
                PreferenceConfiguration.isValidResolutionString(savedRes) &&
                !containsValue(options, savedRes)) {
            options.add(new OptionItem(savedRes.replace("x", "×"), savedRes));
        }

        return options;
    }

    private static void addNativeResolutionOptions(
            Activity activity,
            List<OptionItem> options,
            int nativeWidth,
            int nativeHeight,
            boolean insetsRemoved) {
        if (PreferenceConfiguration.isSquarishScreen(nativeWidth, nativeHeight)) {
            addNativeResolutionOption(activity, options, nativeHeight, nativeWidth, insetsRemoved, true);
        }
        addNativeResolutionOption(activity, options, nativeWidth, nativeHeight, insetsRemoved, false);
    }

    private static void addNativeResolutionOption(
            Activity activity,
            List<OptionItem> options,
            int nativeWidth,
            int nativeHeight,
            boolean insetsRemoved,
            boolean portrait) {
        if (!PreferenceConfiguration.isValidCustomResolution(nativeWidth, nativeHeight)) {
            return;
        }
        String value = nativeWidth + "x" + nativeHeight;
        if (containsValue(options, value)) {
            return;
        }
        String prefix = activity.getString(
                insetsRemoved
                        ? R.string.resolution_prefix_native_fullscreen
                        : R.string.resolution_prefix_native);
        if (PreferenceConfiguration.isSquarishScreen(nativeWidth, nativeHeight)) {
            prefix += " " + activity.getString(
                    portrait
                            ? R.string.resolution_prefix_native_portrait
                            : R.string.resolution_prefix_native_landscape);
        }
        options.add(new OptionItem(prefix + " (" + nativeWidth + "×" + nativeHeight + ")", value));
    }

    private static List<OptionItem> buildFpsOptions(Activity activity, SharedPreferences prefs) {
        List<OptionItem> options = new ArrayList<>();
        String[] names = activity.getResources().getStringArray(R.array.fps_names);
        String[] values = activity.getResources().getStringArray(R.array.fps_values);
        for (int i = 0; i < Math.min(names.length, values.length); i++) {
            options.add(new OptionItem(names[i], values[i]));
        }

        Display display = activity.getWindowManager().getDefaultDisplay();
        float maxRefresh = display.getRefreshRate();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            for (Display.Mode candidate : display.getSupportedModes()) {
                if (candidate.getRefreshRate() > maxRefresh) {
                    maxRefresh = candidate.getRefreshRate();
                }
            }
        }
        int roundedMax = Math.round(maxRefresh);
        if (roundedMax > 0) {
            String nativeFps = Integer.toString(roundedMax);
            if (!containsValue(options, nativeFps)) {
                options.add(new OptionItem(
                        nativeFps + " " + activity.getString(R.string.fps_suffix_fps),
                        nativeFps));
            }
        }

        String savedFps = prefs.getString(
                PreferenceConfiguration.FPS_PREF_STRING,
                PreferenceConfiguration.DEFAULT_FPS);
        if (savedFps != null && !savedFps.isEmpty() && !containsValue(options, savedFps)) {
            options.add(new OptionItem(
                    savedFps + " " + activity.getString(R.string.fps_suffix_fps),
                    savedFps));
        }

        return options;
    }

    private static boolean containsValue(List<OptionItem> options, String value) {
        for (OptionItem item : options) {
            if (item.value.equalsIgnoreCase(value)) {
                return true;
            }
        }
        return false;
    }
}
