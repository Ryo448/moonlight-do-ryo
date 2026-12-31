package com.limelight.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Build;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import com.limelight.R;
import com.limelight.bridge.VelvetAppId;
import com.limelight.bridge.VelvetBridgeModels;
import com.limelight.nvstream.input.KeyboardPacket;
import com.limelight.preferences.PreferenceConfiguration.KeyboardInputMode;
import com.limelight.preferences.PreferenceConfiguration.ScreenOrientation;
import com.limelight.preferences.PreferenceConfiguration.TouchMode;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class StreamKeyboardMenu extends ViewGroup {
    private static final int HANDLE_ALPHA_IDLE = 0xB8;
    private static final int HANDLE_ALPHA_ACTIVE = 0xEE;
    private static final int CHIP_TEXT_COLOR = 0xFFFFE8EC;
    private static final int[] FUNCTION_KEY_CODES = {
            KeyEvent.KEYCODE_F1, KeyEvent.KEYCODE_F2, KeyEvent.KEYCODE_F3,
            KeyEvent.KEYCODE_F4, KeyEvent.KEYCODE_F5, KeyEvent.KEYCODE_F6,
            KeyEvent.KEYCODE_F7, KeyEvent.KEYCODE_F8, KeyEvent.KEYCODE_F9,
            KeyEvent.KEYCODE_F10, KeyEvent.KEYCODE_F11, KeyEvent.KEYCODE_F12
    };

    public enum Modifier {
        WIN("Win", KeyEvent.KEYCODE_META_LEFT, KeyboardPacket.MODIFIER_META),
        SHIFT("Shift", KeyEvent.KEYCODE_SHIFT_LEFT, KeyboardPacket.MODIFIER_SHIFT),
        CTRL("Ctrl", KeyEvent.KEYCODE_CTRL_LEFT, KeyboardPacket.MODIFIER_CTRL),
        ALT("Alt", KeyEvent.KEYCODE_ALT_LEFT, KeyboardPacket.MODIFIER_ALT);

        public final String label;
        public final int keyCode;
        public final int mask;
        private static final Modifier[] ALL = values();

        Modifier(String label, int keyCode, int mask) {
            this.label = label;
            this.keyCode = keyCode;
            this.mask = mask;
        }

        public static int maskForKey(int keyCode) {
            for (Modifier modifier : ALL) {
                if (modifier.keyCode == keyCode) {
                    return modifier.mask;
                }
            }
            return 0;
        }
    }

    public interface Listener {
        void onShortcut(int keyCode);
        void onEscape();
        void onTab();
        void onDelete();
        void onPrintScreen();
        void onFunctionKey(int keyCode);
        void onModifier(Modifier modifier);
        void onTouchModeSettings();
        void onKeyboardSettings();
        void onScreenSettings();
        void onMicrophoneSettings();
        void onExtrasSettings();
        void onToggleKeyboard();
        void onUnlockControls();
        void onSpectatorPictureInPicture();
        void onSubmitBridgePin(String pin);
        void onRefreshBridgeApps();
        void onRemoteAppSelected(VelvetAppId appId);
    }

    private final int surfaceColor;
    private final int controlColor;
    private final int selectedColor;
    private final int outlineColor;
    private final int selectedOutlineColor;
    private final int tileColor;
    private final int tileOutlineColor;
    private final int keycapBgColor;
    private final int iconBgColor;
    private final int dividerColor;
    private final int textColor;
    private final int secondaryTextColor;
    private final int activeDotColor;
    private final int rippleColor;

    private final Typeface mediumTypeface = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    private final Typeface monoBoldTypeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD);

    private final int targetSize = dp(48);
    private final int gap = dp(8);
    private final int touchSlop;
    private final Rect insets = new Rect();
    private final Rect safe = new Rect();
    private final Rect handlePosition = new Rect();
    private final Rect keyboardHandlePosition = new Rect();
    private final Rect clusterBounds = new Rect();
    private final Rect chipPosition = new Rect();
    private final Rect popupPosition = new Rect();
    private final Modifier[] modifiers = Modifier.values();
    private final View[] modifierTiles = new View[modifiers.length];
    private final View[] modifierIndicators = new View[modifiers.length];
    private final TextView[] modifierChips = new TextView[modifiers.length];
    private final ImageButton handle;
    private final ImageButton keyboardHandle;
    private final ImageView specialChevron;
    private final TextView specialActiveBadge;
    private final ImageView settingsChevron;
    private final ImageView appsChevron;
    private final ImageView spectatorAppsChevron;
    private final LinearLayout chips;
    private final StreamSettingsScrollView popup;
    private final LinearLayout panels;
    private final LinearLayout shortcuts;
    private final LinearLayout spectatorPanel;
    private final LinearLayout specialDisclosure;
    private final LinearLayout appsDisclosure;
    private final LinearLayout spectatorAppsDisclosure;
    private final LinearLayout appsPanel;
    private final LinearLayout appsBack;
    private final LinearLayout appsPairingContent;
    private final LinearLayout appsListContent;
    private final TextView[] pinBoxes = new TextView[6];
    private final TextView pinStatusText;
    private final TextView[] appSubtitles = new TextView[3];
    private final View[] appPlayingDots = new View[3];
    private final StringBuilder pinBuffer = new StringBuilder(6);
    private boolean bridgeAgentOnline;
    private boolean bridgePaired;
    private boolean bridgeSubmittingPin;
    private String bridgeErrorCode;
    private final Listener menuListener;
    private final LinearLayout specialKeys;
    private final LinearLayout specialKeysContent;
    private final LinearLayout functionKeysContent;
    private final LinearLayout settingsDisclosure;
    private final LinearLayout settingsPanel;
    private final LinearLayout settingsBack;
    private final ImageView touchModeIcon;
    private final TextView touchModeLabel;
    private final TextView keyboardModeLabel;
    private final ImageView screenSettingsIcon;
    private final TextView screenSettingsLabel;
    private final ImageView spectatorOrientationIcon;
    private final TextView spectatorOrientationLabel;
    private final TextView extrasLabel;
    private final TextView microphoneLabel;
    private LinearLayout activeSubPanel;
    private int extraBottomInset;
    private boolean showFloatingKeyboardButton;
    private boolean spectatorMode;
    private int anchorX = Integer.MIN_VALUE;
    private int anchorY = Integer.MIN_VALUE;
    private int activeCount;
    private int dragOriginX;
    private int dragOriginY;
    private float downX;
    private float downY;
    private boolean dragging;
    private boolean dismissingTouch;

    public StreamKeyboardMenu(Context context, Listener listener) {
        super(context);
        this.menuListener = listener;
        touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        surfaceColor = ContextCompat.getColor(context, R.color.velvet_keyboard_surface);
        controlColor = ContextCompat.getColor(context, R.color.velvet_keyboard_control);
        selectedColor = ContextCompat.getColor(context, R.color.velvet_keyboard_selected);
        outlineColor = ContextCompat.getColor(context, R.color.velvet_keyboard_outline);
        selectedOutlineColor = ContextCompat.getColor(context, R.color.velvet_keyboard_selected_outline);
        tileColor = ContextCompat.getColor(context, R.color.velvet_keyboard_tile);
        tileOutlineColor = ContextCompat.getColor(context, R.color.velvet_keyboard_tile_outline);
        keycapBgColor = ContextCompat.getColor(context, R.color.velvet_keyboard_keycap_bg);
        iconBgColor = ContextCompat.getColor(context, R.color.velvet_keyboard_icon_bg);
        dividerColor = ContextCompat.getColor(context, R.color.velvet_keyboard_divider);
        textColor = ContextCompat.getColor(context, R.color.velvet_keyboard_text);
        secondaryTextColor = ContextCompat.getColor(context, R.color.velvet_keyboard_text_secondary);
        activeDotColor = ContextCompat.getColor(context, R.color.velvet_keyboard_active_dot);
        rippleColor = ContextCompat.getColor(context, R.color.velvet_keyboard_ripple);

        popup = new StreamSettingsScrollView(context);
        popup.setClipToPadding(false);
        popup.setClipChildren(false);
        popup.setOverScrollMode(OVER_SCROLL_IF_CONTENT_SCROLLS);
        popup.setScrollbarFadingEnabled(false);
        popup.setScrollBarStyle(SCROLLBARS_INSIDE_OVERLAY);
        popup.setFocusable(false);
        popup.setVisibility(GONE);
        addView(popup);

        panels = new LinearLayout(context);
        panels.setClipChildren(false);
        panels.setClipToPadding(false);
        panels.setGravity(Gravity.TOP | Gravity.START);
        popup.addView(panels, new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        // Main panel: 2x2 shortcut grid + disclosure rows
        shortcuts = addPanel();
        LinearLayout shortcutRow1 = createGridRow();
        shortcutRow1.addView(createShortcutTile(R.string.stream_keyboard_select_all, "Ctrl+A",
                R.drawable.ic_velvet_select_all, KeyEvent.KEYCODE_A, listener), gridItemParams(true));
        shortcutRow1.addView(createShortcutTile(R.string.stream_keyboard_copy, "Ctrl+C",
                R.drawable.ic_velvet_copy, KeyEvent.KEYCODE_C, listener), gridItemParams(false));
        shortcuts.addView(shortcutRow1);

        LinearLayout shortcutRow2 = createGridRow();
        LinearLayout.LayoutParams row2Params = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        row2Params.topMargin = dp(6);
        shortcutRow2.addView(createShortcutTile(R.string.stream_keyboard_paste, "Ctrl+V",
                R.drawable.ic_velvet_paste, KeyEvent.KEYCODE_V, listener), gridItemParams(true));
        shortcutRow2.addView(createShortcutTile(R.string.stream_keyboard_cut, "Ctrl+X",
                R.drawable.ic_velvet_cut, KeyEvent.KEYCODE_X, listener), gridItemParams(false));
        shortcuts.addView(shortcutRow2, row2Params);

        addDivider(shortcuts);

        specialActiveBadge = createActiveBadge();
        specialChevron = createChevron();
        specialDisclosure = addDisclosureRow(
                shortcuts,
                context.getString(R.string.stream_keyboard_special),
                R.drawable.ic_velvet_special_keys,
                specialActiveBadge,
                specialChevron);
        LinearLayout.LayoutParams specialParams = (LinearLayout.LayoutParams) specialDisclosure.getLayoutParams();
        specialParams.bottomMargin = dp(4);

        appsChevron = createChevron();
        appsDisclosure = addDisclosureRow(
                shortcuts,
                context.getString(R.string.bridge_menu_apps),
                R.drawable.ic_velvet_apps,
                null,
                appsChevron);
        LinearLayout.LayoutParams appsDisclosureParams = (LinearLayout.LayoutParams) appsDisclosure.getLayoutParams();
        appsDisclosureParams.bottomMargin = dp(4);
        appsDisclosure.setVisibility(GONE);

        settingsChevron = createChevron();
        settingsDisclosure = addDisclosureRow(
                shortcuts,
                context.getString(R.string.stream_menu_settings),
                R.drawable.ic_velvet_settings,
                null,
                settingsChevron);

        // Sub-panel: Special Keys (2x2 actions + Fn + divider + 2x2 modifiers) & Function Keys (F1-F12)
        specialKeys = addPanel();
        specialKeys.setVisibility(GONE);
        specialDisclosure.setOnClickListener(view ->
                setActiveSubPanel(activeSubPanel == specialKeys ? null : specialKeys));

        specialKeysContent = new LinearLayout(context);
        specialKeysContent.setOrientation(LinearLayout.VERTICAL);
        specialKeys.addView(specialKeysContent, new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        LinearLayout actionRow1 = createGridRow();
        actionRow1.addView(createActionKeyTile(0, "Esc", true, 0, view -> {
            listener.onEscape();
            closeMenus();
        }), gridItemParams(true));
        actionRow1.addView(createActionKeyTile(R.drawable.ic_velvet_tab_key,
                context.getString(R.string.stream_keyboard_tab), true, R.string.stream_keyboard_tab, view -> {
            listener.onTab();
            closeMenus();
        }), gridItemParams(false));
        specialKeysContent.addView(actionRow1);

        LinearLayout actionRow2 = createGridRow();
        LinearLayout.LayoutParams actionRow2Params = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        actionRow2Params.topMargin = dp(6);
        actionRow2.addView(createActionKeyTile(0, context.getString(R.string.stream_keyboard_delete),
                false, R.string.stream_keyboard_delete, view -> {
            listener.onDelete();
            closeMenus();
        }), gridItemParams(true));
        actionRow2.addView(createActionKeyTile(R.drawable.ic_velvet_screenshot,
                context.getString(R.string.stream_keyboard_print_short), false,
                R.string.stream_keyboard_print_screen, view -> {
            listener.onPrintScreen();
            closeMenus();
        }), gridItemParams(false));
        specialKeysContent.addView(actionRow2, actionRow2Params);

        LinearLayout.LayoutParams fnTileParams = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        fnTileParams.topMargin = dp(6);
        specialKeysContent.addView(createFnDisclosureTile(context), fnTileParams);

        addDivider(specialKeysContent);

        chips = new LinearLayout(context);
        chips.setOrientation(LinearLayout.HORIZONTAL);
        chips.setClipChildren(false);
        chips.setClipToPadding(false);
        chips.setVisibility(GONE);
        addView(chips);

        LinearLayout modRow1 = createGridRow();
        LinearLayout modRow2 = createGridRow();
        LinearLayout.LayoutParams modRow2Params = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        modRow2Params.topMargin = dp(6);

        for (int i = 0; i < modifiers.length; i++) {
            Modifier modifier = modifiers[i];
            LinearLayout tile = createModifierTile(i, modifier, listener);
            LinearLayout targetRow = i < 2 ? modRow1 : modRow2;
            targetRow.addView(tile, gridItemParams(i % 2 == 0));

            TextView chip = label(12, CHIP_TEXT_COLOR);
            chip.setTypeface(Typeface.DEFAULT_BOLD);
            chip.setText(modifier.label);
            chip.setGravity(Gravity.CENTER);
            chip.setBackground(buttonBackground(selectedColor, selectedOutlineColor, 12, 6));
            chip.setContentDescription(context.getString(R.string.stream_keyboard_release_key, modifier.label));
            chip.setOnClickListener(view -> listener.onModifier(modifier));
            chip.setFocusable(false);
            chip.setVisibility(GONE);
            chips.addView(chip, new LinearLayout.LayoutParams(targetSize, targetSize));
            modifierChips[i] = chip;
        }
        specialKeysContent.addView(modRow1);
        specialKeysContent.addView(modRow2, modRow2Params);

        functionKeysContent = new LinearLayout(context);
        functionKeysContent.setOrientation(LinearLayout.VERTICAL);
        functionKeysContent.setVisibility(GONE);
        specialKeys.addView(functionKeysContent, new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        LinearLayout fnBackRow = new LinearLayout(context);
        fnBackRow.setGravity(Gravity.CENTER_VERTICAL);
        fnBackRow.setMinimumHeight(targetSize);
        fnBackRow.setFocusable(false);
        fnBackRow.setPadding(dp(8), dp(6), dp(10), dp(6));
        fnBackRow.setBackground(selectableRowBackground(12));
        fnBackRow.setContentDescription(context.getString(R.string.stream_keyboard_fn_back));
        ImageView fnBackChevron = createChevron();
        fnBackChevron.setRotation(180);
        LinearLayout.LayoutParams fnBackChevronParams = new LinearLayout.LayoutParams(dp(16), dp(16));
        fnBackChevronParams.setMarginEnd(dp(8));
        fnBackRow.addView(fnBackChevron, fnBackChevronParams);
        TextView fnBackTitle = label(13.5f, textColor);
        fnBackTitle.setTypeface(mediumTypeface);
        fnBackTitle.setText(R.string.stream_keyboard_fn);
        fnBackRow.addView(fnBackTitle, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        TextView fnBackRange = label(10.5f, secondaryTextColor);
        fnBackRange.setTypeface(monoBoldTypeface);
        fnBackRange.setText(R.string.stream_keyboard_fn_range);
        fnBackRange.setPadding(dp(6), dp(2), dp(6), dp(2));
        fnBackRange.setBackground(shape(keycapBgColor, tileOutlineColor, 6));
        fnBackRange.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        fnBackRow.addView(fnBackRange);
        fnBackRow.setOnClickListener(view -> setFunctionKeysVisible(false));
        functionKeysContent.addView(fnBackRow, new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        for (int row = 0; row < 4; row++) {
            LinearLayout fnRow = createGridRow();
            for (int col = 0; col < 3; col++) {
                int index = row * 3 + col;
                final int keyCode = FUNCTION_KEY_CODES[index];
                String keyLabel = "F" + (index + 1);
                fnRow.addView(createActionKeyTile(0, keyLabel, true, 0, view -> {
                    listener.onFunctionKey(keyCode);
                    closeMenus();
                }), gridItemParams(col < 2));
            }
            LinearLayout.LayoutParams fnRowParams = new LinearLayout.LayoutParams(
                    LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
            fnRowParams.topMargin = dp(6);
            functionKeysContent.addView(fnRow, fnRowParams);
        }

        // Sub-panel: Settings
        settingsPanel = addPanel();
        settingsPanel.setVisibility(GONE);
        ImageView backChevron = createChevron();
        backChevron.setRotation(180);
        settingsBack = addDisclosureRow(settingsPanel, context.getString(R.string.stream_menu_settings),
                R.drawable.ic_velvet_settings, null, backChevron);
        settingsBack.setContentDescription(context.getString(R.string.stream_menu_back_to_shortcuts));
        settingsBack.setOnClickListener(view -> setActiveSubPanel(null));
        settingsBack.setVisibility(GONE);
        settingsDisclosure.setOnClickListener(view ->
                setActiveSubPanel(activeSubPanel == settingsPanel ? null : settingsPanel));

        SettingsRowHolder touchRow = addSettingsRow(
                R.string.stream_menu_touch_mode,
                R.drawable.ic_velvet_touch_trackpad,
                true,
                view -> {
                    closeMenus();
                    listener.onTouchModeSettings();
                });
        touchModeIcon = touchRow.icon;
        touchModeLabel = touchRow.subtitle;

        SettingsRowHolder microphoneRow = addSettingsRow(
                R.string.stream_microphone_title,
                R.drawable.ic_velvet_microphone,
                true,
                view -> {
                    closeMenus();
                    listener.onMicrophoneSettings();
                });
        microphoneLabel = microphoneRow.subtitle;
        setMicrophoneSummary(R.string.stream_microphone_off);

        SettingsRowHolder keyboardRow = addSettingsRow(
                R.string.stream_menu_keyboard,
                R.drawable.ic_stream_keyboard,
                true,
                view -> {
                    closeMenus();
                    listener.onKeyboardSettings();
                });
        keyboardModeLabel = keyboardRow.subtitle;

        SettingsRowHolder screenRow = addSettingsRow(
                R.string.stream_menu_screen,
                R.drawable.ic_velvet_orient_landscape,
                true,
                view -> {
                    closeMenus();
                    listener.onScreenSettings();
                });
        screenSettingsIcon = screenRow.icon;
        screenSettingsLabel = screenRow.subtitle;

        SettingsRowHolder extrasRow = addSettingsRow(
                R.string.stream_menu_extras,
                R.drawable.ic_velvet_extras,
                false,
                view -> {
                    closeMenus();
                    listener.onExtrasSettings();
                });
        extrasLabel = extrasRow.subtitle;

        spectatorPanel = addPanel();
        spectatorPanel.setVisibility(GONE);
        LinearLayout spectatorUnlockRow = addDisclosureRow(
                spectatorPanel, context.getString(R.string.stream_spectator_unlock),
                R.drawable.ic_stream_keyboard, null, null);
        ((LinearLayout.LayoutParams) spectatorUnlockRow.getLayoutParams()).bottomMargin = dp(4);
        spectatorUnlockRow.setOnClickListener(view -> {
            closeMenus();
            listener.onUnlockControls();
        });
        SettingsRowHolder spectatorOrientRow = addSettingsRow(
                spectatorPanel,
                R.string.stream_screen_section_orientation,
                R.drawable.ic_velvet_orient_landscape,
                true,
                view -> {
                    closeMenus();
                    listener.onScreenSettings();
                });
        spectatorOrientationIcon = spectatorOrientRow.icon;
        spectatorOrientationLabel = spectatorOrientRow.subtitle;
        addDisclosureRow(spectatorPanel, context.getString(R.string.stream_spectator_pip),
                R.drawable.ic_velvet_pip, null, null).setOnClickListener(view -> {
            closeMenus();
            listener.onSpectatorPictureInPicture();
        });

        spectatorAppsChevron = createChevron();
        spectatorAppsDisclosure = addDisclosureRow(
                spectatorPanel,
                context.getString(R.string.bridge_menu_apps),
                R.drawable.ic_velvet_apps,
                null,
                spectatorAppsChevron);
        ((LinearLayout.LayoutParams) spectatorAppsDisclosure.getLayoutParams()).topMargin = dp(4);
        spectatorAppsDisclosure.setVisibility(GONE);

        // Sub-panel: Apps (inline 6-digit PIN pairing OR YouTube / Spotify / YT Music list)
        appsPanel = addPanel();
        appsPanel.setVisibility(GONE);
        ImageView appsBackChevron = createChevron();
        appsBackChevron.setRotation(180);
        appsBack = addDisclosureRow(appsPanel, context.getString(R.string.bridge_menu_apps),
                R.drawable.ic_velvet_apps, null, appsBackChevron);
        appsBack.setContentDescription(context.getString(R.string.bridge_back_to_menu));
        appsBack.setOnClickListener(view -> setActiveSubPanel(null));
        appsBack.setVisibility(GONE);

        appsDisclosure.setOnClickListener(view -> toggleAppsSubPanel());
        spectatorAppsDisclosure.setOnClickListener(view -> toggleAppsSubPanel());

        // Pairing view inside the floating menu
        appsPairingContent = new LinearLayout(context);
        appsPairingContent.setOrientation(LinearLayout.VERTICAL);
        appsPairingContent.setPadding(dp(4), dp(4), dp(4), dp(4));

        TextView pairTitle = label(13.5f, textColor);
        pairTitle.setTypeface(mediumTypeface);
        pairTitle.setText(R.string.bridge_pair_title);
        pairTitle.setGravity(Gravity.CENTER);
        appsPairingContent.addView(pairTitle);

        TextView pairSub = label(11f, secondaryTextColor);
        pairSub.setText(R.string.bridge_pair_subtitle);
        pairSub.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams pairSubParams = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        pairSubParams.topMargin = dp(2);
        appsPairingContent.addView(pairSub, pairSubParams);

        LinearLayout pinRow = new LinearLayout(context);
        pinRow.setOrientation(LinearLayout.HORIZONTAL);
        pinRow.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams pinRowParams = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        pinRowParams.topMargin = dp(8);
        for (int i = 0; i < 6; i++) {
            TextView box = label(15f, textColor);
            box.setTypeface(monoBoldTypeface);
            box.setGravity(Gravity.CENTER);
            box.setText("_");
            box.setBackground(shape(keycapBgColor, tileOutlineColor, 8));
            LinearLayout.LayoutParams boxParams = new LinearLayout.LayoutParams(0, dp(34), 1f);
            if (i < 5) {
                boxParams.setMarginEnd(dp(4));
            }
            pinBoxes[i] = box;
            pinRow.addView(box, boxParams);
        }
        appsPairingContent.addView(pinRow, pinRowParams);

        pinStatusText = label(11f, activeDotColor);
        pinStatusText.setGravity(Gravity.CENTER);
        pinStatusText.setVisibility(GONE);
        LinearLayout.LayoutParams statusParams = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        statusParams.topMargin = dp(4);
        appsPairingContent.addView(pinStatusText, statusParams);

        // Compact 3x4 keypad inside the floating window
        String[][] padRows = {
                {"1", "2", "3"},
                {"4", "5", "6"},
                {"7", "8", "9"},
                {"⌫", "0", "✓"}
        };
        for (String[] rowKeys : padRows) {
            LinearLayout keypadRow = createGridRow();
            LinearLayout.LayoutParams kpRowParams = new LinearLayout.LayoutParams(
                    LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
            kpRowParams.topMargin = dp(5);
            for (int c = 0; c < 3; c++) {
                final String key = rowKeys[c];
                TextView keyBtn = label(14f, "✓".equals(key) ? CHIP_TEXT_COLOR : textColor);
                keyBtn.setTypeface(monoBoldTypeface);
                keyBtn.setGravity(Gravity.CENTER);
                keyBtn.setMinimumHeight(dp(40));
                keyBtn.setText(key);
                keyBtn.setFocusable(false);
                if ("⌫".equals(key)) {
                    keyBtn.setContentDescription(context.getString(R.string.bridge_pair_backspace));
                } else if ("✓".equals(key)) {
                    keyBtn.setContentDescription(context.getString(R.string.bridge_pair_confirm));
                }
                int bg = "✓".equals(key) ? selectedColor : tileColor;
                int stroke = "✓".equals(key) ? selectedOutlineColor : tileOutlineColor;
                keyBtn.setBackground(tileBackground(bg, stroke, 10));
                keyBtn.setOnClickListener(view -> handlePinKey(key));
                LinearLayout.LayoutParams kpParams = new LinearLayout.LayoutParams(0, dp(40), 1f);
                if (c < 2) {
                    kpParams.setMarginEnd(dp(5));
                }
                keypadRow.addView(keyBtn, kpParams);
            }
            appsPairingContent.addView(keypadRow, kpRowParams);
        }
        appsPanel.addView(appsPairingContent, new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        // Apps list view inside the floating menu
        appsListContent = new LinearLayout(context);
        appsListContent.setOrientation(LinearLayout.VERTICAL);
        VelvetAppId[] appIds = VelvetAppId.values();
        for (int i = 0; i < appIds.length; i++) {
            final VelvetAppId appId = appIds[i];
            LinearLayout row = new LinearLayout(context);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(targetSize);
            row.setFocusable(false);
            row.setPadding(dp(8), dp(6), dp(10), dp(6));
            row.setBackground(selectableRowBackground(12));

            FrameLayout badge = new FrameLayout(context);
            badge.setBackground(shape(iconBgColor, Color.TRANSPARENT, 10));
            ImageView icon = new ImageView(context);
            icon.setImageResource(appId.iconRes);
            badge.addView(icon, new FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER));
            row.addView(badge, new LinearLayout.LayoutParams(dp(34), dp(34)));

            LinearLayout textCol = new LinearLayout(context);
            textCol.setOrientation(LinearLayout.VERTICAL);
            TextView title = label(13.5f, textColor);
            title.setTypeface(mediumTypeface);
            title.setText(appId.nameRes);
            TextView sub = label(11f, secondaryTextColor);
            sub.setMaxLines(1);
            sub.setEllipsize(TextUtils.TruncateAt.END);
            sub.setText(R.string.bridge_app_status_installed);
            textCol.addView(title);
            textCol.addView(sub);
            LinearLayout.LayoutParams textParams = new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
            textParams.setMarginStart(dp(10));
            row.addView(textCol, textParams);

            View playingDot = new View(context);
            playingDot.setBackground(shape(activeDotColor, Color.TRANSPARENT, 4));
            playingDot.setVisibility(GONE);
            LinearLayout.LayoutParams dotParams = new LinearLayout.LayoutParams(dp(7), dp(7));
            dotParams.setMarginEnd(dp(6));
            row.addView(playingDot, dotParams);

            ImageView chevron = createChevron();
            chevron.setAlpha(0.55f);
            row.addView(chevron, new LinearLayout.LayoutParams(dp(14), dp(14)));

            row.setOnClickListener(view -> {
                closeMenus();
                listener.onRemoteAppSelected(appId);
            });

            LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
                    LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
            if (i < appIds.length - 1) {
                rowParams.bottomMargin = dp(4);
            }
            appsListContent.addView(row, rowParams);
            appSubtitles[i] = sub;
            appPlayingDots[i] = playingDot;
        }
        appsListContent.setVisibility(GONE);
        appsPanel.addView(appsListContent, new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        setTouchMode(TouchMode.TRACKPAD);
        setKeyboardInputMode(KeyboardInputMode.INSTANT);
        setScreenSettings(ScreenOrientation.LANDSCAPE, false);
        setExtrasSummary(false);

        handle = new ImageButton(context);
        handle.setFocusable(false);
        handle.setContentDescription(context.getString(R.string.stream_keyboard_shortcuts));
        handle.setImageResource(R.mipmap.ic_launcher);
        handle.setScaleType(ImageView.ScaleType.FIT_CENTER);
        handle.setPadding(dp(13), dp(13), dp(13), dp(13));
        handle.setImageAlpha(HANDLE_ALPHA_IDLE);
        handle.setBackground(buttonBackground(controlColor, outlineColor, 12, 7));
        handle.setOnClickListener(view -> {
            if (!closeMenus()) {
                openPopup();
            }
        });
        handle.setOnTouchListener(this::dragHandle);
        addView(handle);

        keyboardHandle = new ImageButton(context);
        keyboardHandle.setFocusable(false);
        keyboardHandle.setContentDescription(context.getString(R.string.stream_kb_cd_toggle_button));
        keyboardHandle.setImageResource(R.drawable.ic_stream_keyboard);
        keyboardHandle.setScaleType(ImageView.ScaleType.FIT_CENTER);
        keyboardHandle.setPadding(dp(14), dp(14), dp(14), dp(14));
        keyboardHandle.setImageAlpha(HANDLE_ALPHA_IDLE);
        keyboardHandle.setBackground(buttonBackground(controlColor, outlineColor, 12, 7));
        keyboardHandle.setVisibility(GONE);
        keyboardHandle.setOnClickListener(view -> {
            closeMenus();
            listener.onToggleKeyboard();
        });
        keyboardHandle.setOnTouchListener(this::dragHandle);
        addView(keyboardHandle);
    }

    private void openPopup() {
        popup.animate().cancel();
        popup.scrollTo(0, 0);
        popup.setVisibility(VISIBLE);
        handle.setSelected(true);
        handle.setImageAlpha(HANDLE_ALPHA_ACTIVE);
        showChipsIfClosed();
        if (ValueAnimator.areAnimatorsEnabled()) {
            popup.setAlpha(0f);
            popup.setScaleX(0.96f);
            popup.setScaleY(0.96f);
            popup.animate()
                    .alpha(1f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(140)
                    .setInterpolator(new DecelerateInterpolator())
                    .start();
        } else {
            popup.setAlpha(1f);
            popup.setScaleX(1f);
            popup.setScaleY(1f);
        }
    }

    public void setMicrophoneSummary(int label) {
        microphoneLabel.setText(label);
    }

    public void setTouchMode(TouchMode mode) {
        setTouchMode(mode, false);
    }

    public void setTouchMode(TouchMode mode, boolean showHostCursor) {
        touchModeIcon.setImageResource(TouchModeDialog.getIconRes(mode));
        String modeLabel = getContext().getString(TouchModeDialog.getShortLabelRes(mode));
        if (showHostCursor) {
            touchModeLabel.setText(getContext().getString(
                    R.string.stream_touch_mode_summary_with_host_cursor, modeLabel));
        } else {
            touchModeLabel.setText(modeLabel);
        }
    }

    public void setKeyboardInputMode(KeyboardInputMode mode) {
        keyboardModeLabel.setText(KeyboardSettingsDialog.getInputModeShortLabelRes(mode));
    }

    public void setScreenSettings(ScreenOrientation orientation, boolean allowZoom) {
        int orientIconRes = ScreenSettingsDialog.getOrientationIconRes(orientation);
        String orientLabel = getContext().getString(ScreenSettingsDialog.getOrientationShortLabelRes(orientation));
        screenSettingsIcon.setImageResource(orientIconRes);
        if (allowZoom) {
            screenSettingsLabel.setText(getContext().getString(R.string.stream_screen_summary_with_zoom, orientLabel));
        } else {
            screenSettingsLabel.setText(orientLabel);
        }
        spectatorOrientationIcon.setImageResource(orientIconRes);
        spectatorOrientationLabel.setText(orientLabel);
    }

    public void setExtrasSummary(boolean syncClipboard) {
        extrasLabel.setText(syncClipboard
                ? R.string.stream_extras_summary_on
                : R.string.stream_extras_summary_off);
    }

    public void setBridgeState(boolean agentOnline, boolean paired, String errorCode, boolean submittingPin) {
        boolean becameOnline = !this.bridgeAgentOnline && agentOnline;
        boolean becamePaired = !this.bridgePaired && paired;
        this.bridgeAgentOnline = agentOnline;
        this.bridgePaired = paired;
        this.bridgeErrorCode = errorCode;
        this.bridgeSubmittingPin = submittingPin;

        int visibility = agentOnline ? VISIBLE : GONE;
        appsDisclosure.setVisibility(visibility);
        spectatorAppsDisclosure.setVisibility(visibility);

        if (!agentOnline && activeSubPanel == appsPanel) {
            setActiveSubPanel(null);
        }

        if (becamePaired || (becameOnline && paired)) {
            pinBuffer.setLength(0);
        }
        if (errorCode != null && !errorCode.isEmpty()) {
            pinBuffer.setLength(0);
        }
        updateAppsSubPanelContent();
        requestLayout();
    }

    public void setBridgeApps(List<VelvetBridgeModels.RemoteAppInfo> apps) {
        Map<VelvetAppId, VelvetBridgeModels.RemoteAppInfo> map = new HashMap<>();
        if (apps != null) {
            for (VelvetBridgeModels.RemoteAppInfo info : apps) {
                if (info != null && info.appId != null) {
                    map.put(info.appId, info);
                }
            }
        }
        VelvetAppId[] all = VelvetAppId.values();
        for (int i = 0; i < all.length; i++) {
            VelvetBridgeModels.RemoteAppInfo info = map.get(all[i]);
            if (info == null) {
                appSubtitles[i].setText(R.string.bridge_app_status_installed);
                appPlayingDots[i].setVisibility(GONE);
            } else if (!info.installed) {
                appSubtitles[i].setText(R.string.bridge_app_status_not_installed);
                appPlayingDots[i].setVisibility(GONE);
            } else if (info.playing) {
                appSubtitles[i].setText(R.string.bridge_app_status_playing);
                appPlayingDots[i].setVisibility(VISIBLE);
            } else if (info.running) {
                appSubtitles[i].setText(R.string.bridge_app_status_running);
                appPlayingDots[i].setVisibility(GONE);
            } else {
                appSubtitles[i].setText(R.string.bridge_app_status_installed);
                appPlayingDots[i].setVisibility(GONE);
            }
        }
    }

    private void toggleAppsSubPanel() {
        if (!bridgeAgentOnline) {
            return;
        }
        if (activeSubPanel == appsPanel) {
            setActiveSubPanel(null);
        } else {
            updateAppsSubPanelContent();
            setActiveSubPanel(appsPanel);
            if (bridgePaired) {
                menuListener.onRefreshBridgeApps();
            }
        }
    }

    private void updateAppsSubPanelContent() {
        appsPairingContent.setVisibility(bridgePaired ? GONE : VISIBLE);
        appsListContent.setVisibility(bridgePaired ? VISIBLE : GONE);
        for (int i = 0; i < 6; i++) {
            if (i < pinBuffer.length()) {
                pinBoxes[i].setText(String.valueOf(pinBuffer.charAt(i)));
            } else {
                pinBoxes[i].setText("_");
            }
        }
        if (bridgeSubmittingPin) {
            pinStatusText.setText(R.string.bridge_pair_submitting);
            pinStatusText.setTextColor(secondaryTextColor);
            pinStatusText.setVisibility(VISIBLE);
        } else if ("too_many_attempts".equals(bridgeErrorCode)) {
            pinStatusText.setText(R.string.bridge_pair_locked);
            pinStatusText.setTextColor(activeDotColor);
            pinStatusText.setVisibility(VISIBLE);
        } else if (bridgeErrorCode != null && !bridgeErrorCode.isEmpty()) {
            pinStatusText.setText(R.string.bridge_pair_invalid);
            pinStatusText.setTextColor(activeDotColor);
            pinStatusText.setVisibility(VISIBLE);
        } else {
            pinStatusText.setVisibility(GONE);
        }
    }

    private void handlePinKey(String key) {
        if (bridgeSubmittingPin) {
            return;
        }
        bridgeErrorCode = null;
        if ("⌫".equals(key)) {
            if (pinBuffer.length() > 0) {
                pinBuffer.deleteCharAt(pinBuffer.length() - 1);
            }
            updateAppsSubPanelContent();
            return;
        }
        if ("✓".equals(key)) {
            if (pinBuffer.length() == 6) {
                bridgeSubmittingPin = true;
                updateAppsSubPanelContent();
                menuListener.onSubmitBridgePin(pinBuffer.toString());
            }
            return;
        }
        if (pinBuffer.length() < 6) {
            pinBuffer.append(key);
            updateAppsSubPanelContent();
            if (pinBuffer.length() == 6) {
                bridgeSubmittingPin = true;
                updateAppsSubPanelContent();
                menuListener.onSubmitBridgePin(pinBuffer.toString());
            }
        }
    }

    public void setShowFloatingKeyboardButton(boolean show) {
        this.showFloatingKeyboardButton = show;
        keyboardHandle.setVisibility(show && !spectatorMode ? VISIBLE : GONE);
        requestLayout();
    }

    public void setSpectatorMode(boolean spectatorMode) {
        closeMenus();
        this.spectatorMode = spectatorMode;
        spectatorPanel.setVisibility(spectatorMode ? VISIBLE : GONE);
        setShowFloatingKeyboardButton(showFloatingKeyboardButton);
    }

    public void setExtraBottomInset(int px) {
        int clamped = Math.max(0, px);
        if (this.extraBottomInset != clamped) {
            this.extraBottomInset = clamped;
            requestLayout();
        }
    }

    public void setHeldModifiers(int flags) {
        activeCount = 0;
        for (int i = 0; i < modifiers.length; i++) {
            boolean active = (flags & modifiers[i].mask) != 0;
            modifierTiles[i].setSelected(active);
            modifierIndicators[i].setVisibility(active ? VISIBLE : INVISIBLE);
            modifierChips[i].setVisibility(active ? VISIBLE : GONE);
            if (active) {
                activeCount++;
            }
        }
        if (activeCount > 0) {
            specialActiveBadge.setText(String.valueOf(activeCount));
            specialActiveBadge.setVisibility(VISIBLE);
        } else {
            specialActiveBadge.setVisibility(GONE);
        }
        showChipsIfClosed();
    }

    public boolean closeMenus() {
        if (popup.getVisibility() != VISIBLE) {
            return false;
        }
        popup.animate().cancel();
        popup.setAlpha(1f);
        popup.setScaleX(1f);
        popup.setScaleY(1f);
        setActiveSubPanel(null);
        popup.setVisibility(GONE);
        handle.setSelected(false);
        handle.setImageAlpha(HANDLE_ALPHA_IDLE);
        showChipsIfClosed();
        return true;
    }

    private void showChipsIfClosed() {
        chips.setVisibility(activeCount > 0 && popup.getVisibility() != VISIBLE ? VISIBLE : GONE);
        requestLayout();
    }

    @Override
    public WindowInsets onApplyWindowInsets(WindowInsets windowInsets) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Insets edges = windowInsets.getInsets(WindowInsets.Type.systemBars() |
                    WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
            insets.set(edges.left, edges.top, edges.right, edges.bottom);
        }
        else {
            insets.set(windowInsets.getSystemWindowInsetLeft(), windowInsets.getSystemWindowInsetTop(),
                    windowInsets.getSystemWindowInsetRight(), windowInsets.getSystemWindowInsetBottom());
        }
        requestLayout();
        return windowInsets;
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec);
        int height = MeasureSpec.getSize(heightSpec);
        setMeasuredDimension(width, height);
        int left = insets.left + gap;
        int top = insets.top + gap;
        int bottomEdge = Math.max(top, height - Math.max(insets.bottom, extraBottomInset) - gap);
        safe.set(left, top, Math.max(left, width - insets.right - gap), bottomEdge);

        int x = anchorX == Integer.MIN_VALUE ? safe.right - targetSize : clamp(anchorX, safe.left, safe.right - targetSize);
        int y = anchorY == Integer.MIN_VALUE ? safe.bottom - targetSize : clamp(anchorY, safe.top, safe.bottom - targetSize);
        handlePosition.set(x, y, x + targetSize, y + targetSize);
        measureExactly(handle, targetSize, targetSize);

        clusterBounds.set(handlePosition);
        if (showFloatingKeyboardButton && keyboardHandle.getVisibility() == VISIBLE) {
            int kx;
            if (handlePosition.left - targetSize >= safe.left) {
                kx = handlePosition.left - targetSize;
            } else {
                kx = Math.min(safe.right - targetSize, handlePosition.right);
            }
            keyboardHandlePosition.set(kx, y, kx + targetSize, y + targetSize);
            measureExactly(keyboardHandle, targetSize, targetSize);
            clusterBounds.union(keyboardHandlePosition);
        } else {
            keyboardHandlePosition.setEmpty();
        }

        if (chips.getVisibility() == VISIBLE) {
            measureChips();
        }
        if (popup.getVisibility() == VISIBLE) {
            measurePopup();
        }
    }

    private void measureChips() {
        int width = Math.min(activeCount * targetSize, safe.width());
        int leftSpace = clusterBounds.left - safe.left;
        int rightSpace = safe.right - clusterBounds.right;
        int x = clusterBounds.right;
        int y = clusterBounds.top;
        if (rightSpace < width) {
            if (leftSpace >= width) {
                x = clusterBounds.left - width;
            }
            else {
                // A centered handle may have less room on either side than the whole row needs.
                x = clamp(clusterBounds.centerX() - width / 2, safe.left, safe.right - width);
                y = clusterBounds.bottom + targetSize <= safe.bottom ?
                        clusterBounds.bottom : Math.max(safe.top, clusterBounds.top - targetSize);
            }
        }
        chipPosition.set(x, y, x + width, y + targetSize);
        measureExactly(chips, width, targetSize);
    }

    private void measurePopup() {
        int mainWidth = Math.min(dp(260), safe.width());
        int subWidth = Math.min(dp(224), safe.width());
        boolean hasSub = activeSubPanel != null;
        boolean sideBySide = hasSub && mainWidth + subWidth + gap <= safe.width();
        boolean settingsOnly = activeSubPanel == settingsPanel && !sideBySide;
        boolean appsOnly = activeSubPanel == appsPanel && !sideBySide;
        shortcuts.setVisibility(settingsOnly || appsOnly || spectatorMode ? GONE : VISIBLE);
        spectatorPanel.setVisibility(spectatorMode && !appsOnly ? VISIBLE : GONE);
        settingsBack.setVisibility(settingsOnly ? VISIBLE : GONE);
        appsBack.setVisibility(appsOnly ? VISIBLE : GONE);
        boolean alignRight = handlePosition.centerX() > safe.centerX();
        panels.setOrientation(sideBySide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        panels.setLayoutDirection(alignRight && sideBySide ? LAYOUT_DIRECTION_RTL : LAYOUT_DIRECTION_LTR);
        shortcuts.getLayoutParams().width = mainWidth;
        spectatorPanel.getLayoutParams().width = mainWidth;
        if (hasSub) {
            LinearLayout.LayoutParams subParams = (LinearLayout.LayoutParams) activeSubPanel.getLayoutParams();
            subParams.width = sideBySide ? subWidth : mainWidth;
            subParams.leftMargin = sideBySide && !alignRight ? gap : 0;
            subParams.rightMargin = sideBySide && alignRight ? gap : 0;
            subParams.topMargin = sideBySide || settingsOnly || appsOnly ? 0 : gap;
        }
        specialChevron.setRotation(activeSubPanel == specialKeys ? (sideBySide && alignRight ? 180 : !sideBySide ? 90 : 0) : 0);
        settingsChevron.setRotation(activeSubPanel == settingsPanel ? (sideBySide && alignRight ? 180 : !sideBySide ? 90 : 0) : 0);
        float appsRot = activeSubPanel == appsPanel ? (sideBySide && alignRight ? 180 : !sideBySide ? 90 : 0) : 0;
        appsChevron.setRotation(appsRot);
        spectatorAppsChevron.setRotation(appsRot);

        int width = sideBySide ? mainWidth + subWidth + gap : mainWidth;
        popup.measure(exact(width), MeasureSpec.makeMeasureSpec(safe.height(), MeasureSpec.AT_MOST));
        int below = Math.max(0, safe.bottom - handlePosition.bottom - gap);
        int above = Math.max(0, handlePosition.top - gap - safe.top);
        boolean openBelow = popup.getMeasuredHeight() <= below || below >= above;
        int room = openBelow ? below : above;
        int height = Math.min(popup.getMeasuredHeight(), room);
        int x = clamp(alignRight ? handlePosition.right - width : handlePosition.left,
                safe.left, safe.right - width);
        int y = openBelow ? handlePosition.bottom + gap : handlePosition.top - gap - height;
        popupPosition.set(x, y, x + width, y + height);
        measureExactly(popup, width, height);
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        layoutAt(keyboardHandle, keyboardHandlePosition);
        layoutAt(handle, handlePosition);
        layoutAt(chips, chipPosition);
        layoutAt(popup, popupPosition);
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent event) {
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
            dismissingTouch = false;
            int x = (int) event.getX();
            int y = (int) event.getY();
            if (!popupPosition.contains(x, y) && !handlePosition.contains(x, y)
                    && !keyboardHandlePosition.contains(x, y) && closeMenus()) {
                dismissingTouch = true;
            }
        }
        return dismissingTouch;
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        return dismissingTouch || super.onTouchEvent(event);
    }

    private boolean dragHandle(View view, MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = event.getRawX();
                downY = event.getRawY();
                dragOriginX = handlePosition.left;
                dragOriginY = handlePosition.top;
                dragging = false;
                view.setPressed(true);
                return true;
            case MotionEvent.ACTION_MOVE:
                float dx = event.getRawX() - downX;
                float dy = event.getRawY() - downY;
                if (!dragging && Math.hypot(dx, dy) > touchSlop) {
                    dragging = true;
                    view.setPressed(false);
                    closeMenus();
                }
                if (dragging) {
                    anchorX = clamp(dragOriginX + Math.round(dx), safe.left, safe.right - targetSize);
                    anchorY = clamp(dragOriginY + Math.round(dy), safe.top, safe.bottom - targetSize);
                    requestLayout();
                }
                return true;
            case MotionEvent.ACTION_UP:
                view.setPressed(false);
                if (!dragging) {
                    view.performClick();
                }
                return true;
            case MotionEvent.ACTION_CANCEL:
                view.setPressed(false);
                return true;
            default:
                return true;
        }
    }

    private LinearLayout createGridRow() {
        LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        return row;
    }

    private LinearLayout.LayoutParams gridItemParams(boolean isStart) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        if (isStart) {
            params.setMarginEnd(dp(6));
        }
        return params;
    }

    private LinearLayout createShortcutTile(int labelRes, String keys, int iconRes, int keyCode, Listener listener) {
        Context context = getContext();
        LinearLayout tile = new LinearLayout(context);
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setMinimumHeight(dp(56));
        tile.setFocusable(false);
        tile.setPadding(dp(10), dp(8), dp(10), dp(8));
        tile.setBackground(tileBackground(tileColor, tileOutlineColor, 12));

        LinearLayout topRow = new LinearLayout(context);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);

        ImageView icon = new ImageView(context);
        icon.setImageResource(iconRes);
        icon.setColorFilter(textColor);
        topRow.addView(icon, new LinearLayout.LayoutParams(dp(16), dp(16)));

        View spacer = new View(context);
        topRow.addView(spacer, new LinearLayout.LayoutParams(0, 0, 1f));

        TextView keycap = new TextView(context);
        keycap.setTextSize(10.5f);
        keycap.setTypeface(monoBoldTypeface);
        keycap.setTextColor(secondaryTextColor);
        keycap.setText(keys);
        keycap.setPadding(dp(6), dp(2), dp(6), dp(2));
        keycap.setBackground(shape(keycapBgColor, tileOutlineColor, 6));
        keycap.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        topRow.addView(keycap);

        tile.addView(topRow, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        TextView title = label(12.5f, textColor);
        title.setTypeface(mediumTypeface);
        title.setText(labelRes);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        titleParams.topMargin = dp(6);
        tile.addView(title, titleParams);

        tile.setOnClickListener(view -> {
            listener.onShortcut(keyCode);
            closeMenus();
        });
        return tile;
    }

    private LinearLayout createActionKeyTile(int iconRes, String text, boolean monospace, int cdRes,
                                             View.OnClickListener onClick) {
        Context context = getContext();
        LinearLayout tile = new LinearLayout(context);
        tile.setOrientation(LinearLayout.HORIZONTAL);
        tile.setGravity(Gravity.CENTER);
        tile.setMinimumHeight(dp(48));
        tile.setFocusable(false);
        tile.setPadding(dp(8), dp(6), dp(8), dp(6));
        tile.setBackground(tileBackground(tileColor, tileOutlineColor, 12));
        if (cdRes != 0) {
            tile.setContentDescription(context.getString(cdRes));
        }

        if (iconRes != 0) {
            ImageView icon = new ImageView(context);
            icon.setImageResource(iconRes);
            icon.setColorFilter(textColor);
            LinearLayout.LayoutParams iconParams = new LinearLayout.LayoutParams(dp(15), dp(15));
            iconParams.setMarginEnd(dp(5));
            tile.addView(icon, iconParams);
        }

        TextView title = label(13f, textColor);
        title.setTypeface(monospace ? monoBoldTypeface : mediumTypeface);
        title.setText(text);
        title.setMaxLines(1);
        title.setEllipsize(TextUtils.TruncateAt.END);
        tile.addView(title);

        tile.setOnClickListener(onClick);
        return tile;
    }

    private LinearLayout createFnDisclosureTile(Context context) {
        LinearLayout tile = new LinearLayout(context);
        tile.setOrientation(LinearLayout.HORIZONTAL);
        tile.setGravity(Gravity.CENTER_VERTICAL);
        tile.setMinimumHeight(dp(48));
        tile.setFocusable(false);
        tile.setPadding(dp(12), dp(6), dp(10), dp(6));
        tile.setBackground(tileBackground(tileColor, tileOutlineColor, 12));
        tile.setContentDescription(context.getString(R.string.stream_keyboard_fn_cd));

        TextView title = label(13f, textColor);
        title.setTypeface(monoBoldTypeface);
        title.setText(R.string.stream_keyboard_fn);
        tile.addView(title, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));

        TextView rangeBadge = label(10.5f, secondaryTextColor);
        rangeBadge.setTypeface(monoBoldTypeface);
        rangeBadge.setText(R.string.stream_keyboard_fn_range);
        rangeBadge.setPadding(dp(6), dp(2), dp(6), dp(2));
        rangeBadge.setBackground(shape(keycapBgColor, tileOutlineColor, 6));
        rangeBadge.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams badgeParams = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        badgeParams.setMarginEnd(dp(6));
        tile.addView(rangeBadge, badgeParams);

        tile.addView(createChevron(), new LinearLayout.LayoutParams(dp(16), dp(16)));
        tile.setOnClickListener(view -> setFunctionKeysVisible(true));
        return tile;
    }

    private LinearLayout createModifierTile(int index, Modifier modifier, Listener listener) {
        Context context = getContext();
        LinearLayout tile = new LinearLayout(context);
        tile.setOrientation(LinearLayout.HORIZONTAL);
        tile.setGravity(Gravity.CENTER_VERTICAL);
        tile.setMinimumHeight(dp(48));
        tile.setFocusable(false);
        tile.setPadding(dp(12), dp(6), dp(12), dp(6));
        tile.setBackground(tileBackground(tileColor, tileOutlineColor, 12));
        tile.setOnClickListener(view -> listener.onModifier(modifier));

        TextView title = label(13f, textColor);
        title.setTypeface(mediumTypeface);
        title.setText(modifier.label);
        tile.addView(title, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));

        View indicator = new View(context);
        indicator.setBackground(shape(activeDotColor, Color.TRANSPARENT, 4));
        indicator.setVisibility(INVISIBLE);
        tile.addView(indicator, new LinearLayout.LayoutParams(dp(7), dp(7)));

        modifierTiles[index] = tile;
        modifierIndicators[index] = indicator;
        return tile;
    }

    private LinearLayout addDisclosureRow(LinearLayout panel, String text, int iconRes,
                                          TextView badge, ImageView chevron) {
        Context context = getContext();
        LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(targetSize);
        row.setFocusable(false);
        row.setPadding(dp(8), dp(6), dp(10), dp(6));
        row.setBackground(selectableRowBackground(12));

        row.addView(createIconBadge(iconRes, 30, 9, 17));

        TextView title = label(13.5f, textColor);
        title.setTypeface(mediumTypeface);
        title.setText(text);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        titleParams.setMarginStart(dp(10));
        row.addView(title, titleParams);

        if (badge != null) {
            LinearLayout.LayoutParams badgeParams = new LinearLayout.LayoutParams(
                    LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
            badgeParams.setMarginEnd(dp(6));
            row.addView(badge, badgeParams);
        }

        if (chevron != null) {
            row.addView(chevron, new LinearLayout.LayoutParams(dp(16), dp(16)));
        }
        panel.addView(row, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        return row;
    }

    private FrameLayout createIconBadge(int iconRes, int boxDp, int radiusDp, int iconDp) {
        Context context = getContext();
        FrameLayout box = new FrameLayout(context);
        box.setBackground(shape(iconBgColor, Color.TRANSPARENT, radiusDp));
        ImageView icon = new ImageView(context);
        icon.setImageResource(iconRes);
        icon.setColorFilter(textColor);
        FrameLayout.LayoutParams iconParams = new FrameLayout.LayoutParams(
                dp(iconDp), dp(iconDp), Gravity.CENTER);
        box.addView(icon, iconParams);
        box.setLayoutParams(new LinearLayout.LayoutParams(dp(boxDp), dp(boxDp)));
        return box;
    }

    private TextView createActiveBadge() {
        TextView badge = label(11f, CHIP_TEXT_COLOR);
        badge.setTypeface(Typeface.DEFAULT_BOLD);
        badge.setGravity(Gravity.CENTER);
        badge.setPadding(dp(6), dp(2), dp(6), dp(2));
        badge.setBackground(shape(selectedColor, selectedOutlineColor, 8));
        badge.setVisibility(GONE);
        return badge;
    }

    private ImageView createChevron() {
        ImageView chevron = new ImageView(getContext());
        chevron.setImageResource(R.drawable.ic_stream_menu_chevron);
        return chevron;
    }

    private void addDivider(LinearLayout panel) {
        View divider = new View(getContext());
        divider.setBackgroundColor(dividerColor);
        LinearLayout.LayoutParams dividerParams = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(1));
        dividerParams.setMargins(dp(4), dp(8), dp(4), dp(8));
        panel.addView(divider, dividerParams);
    }

    private static final class SettingsRowHolder {
        final ImageView icon;
        final TextView subtitle;

        SettingsRowHolder(ImageView icon, TextView subtitle) {
            this.icon = icon;
            this.subtitle = subtitle;
        }
    }

    private SettingsRowHolder addSettingsRow(int titleRes, int iconRes, boolean hasBottomMargin,
                                             View.OnClickListener onClick) {
        return addSettingsRow(settingsPanel, titleRes, iconRes, hasBottomMargin, onClick);
    }

    private SettingsRowHolder addSettingsRow(LinearLayout targetPanel, int titleRes, int iconRes,
                                             boolean hasBottomMargin, View.OnClickListener onClick) {
        Context context = getContext();
        LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(targetSize);
        row.setFocusable(false);
        row.setPadding(dp(8), dp(6), dp(10), dp(6));
        row.setBackground(selectableRowBackground(12));

        FrameLayout badge = createIconBadge(iconRes, 32, 10, 18);
        ImageView icon = (ImageView) badge.getChildAt(0);
        row.addView(badge);

        LinearLayout textCol = new LinearLayout(context);
        textCol.setOrientation(LinearLayout.VERTICAL);
        TextView title = label(13.5f, textColor);
        title.setTypeface(mediumTypeface);
        title.setText(titleRes);
        TextView subtitle = label(11.5f, secondaryTextColor);
        subtitle.setMaxLines(1);
        subtitle.setEllipsize(TextUtils.TruncateAt.END);
        textCol.addView(title);
        textCol.addView(subtitle);
        LinearLayout.LayoutParams textParams = new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        textParams.setMarginStart(dp(10));
        row.addView(textCol, textParams);

        ImageView chevron = createChevron();
        chevron.setAlpha(0.55f);
        LinearLayout.LayoutParams chevronParams = new LinearLayout.LayoutParams(dp(14), dp(14));
        chevronParams.setMarginStart(dp(6));
        row.addView(chevron, chevronParams);

        row.setOnClickListener(onClick);
        LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        if (hasBottomMargin) {
            rowParams.bottomMargin = dp(4);
        }
        targetPanel.addView(row, rowParams);
        return new SettingsRowHolder(icon, subtitle);
    }

    private LinearLayout addPanel() {
        LinearLayout panel = new LinearLayout(getContext());
        panel.setLayoutDirection(LAYOUT_DIRECTION_LOCALE);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setClipToPadding(false);
        panel.setPadding(dp(8), dp(8), dp(8), dp(8));
        panel.setBackground(shape(surfaceColor, outlineColor, 18));
        panels.addView(panel, new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
        return panel;
    }

    private TextView label(float sizeSp, int color) {
        TextView label = new TextView(getContext());
        label.setTextSize(sizeSp);
        label.setTextColor(color);
        return label;
    }

    private RippleDrawable tileBackground(int color, int stroke, int radius) {
        GradientDrawable normal = shape(color, stroke, radius);
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_selected}, shape(selectedColor, selectedOutlineColor, radius));
        states.addState(new int[0], normal);
        return new RippleDrawable(ColorStateList.valueOf(rippleColor), states,
                shape(Color.WHITE, Color.TRANSPARENT, radius));
    }

    private RippleDrawable selectableRowBackground(int radius) {
        GradientDrawable normal = shape(Color.TRANSPARENT, Color.TRANSPARENT, radius);
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_selected}, shape(selectedColor, selectedOutlineColor, radius));
        states.addState(new int[0], normal);
        return new RippleDrawable(ColorStateList.valueOf(rippleColor), states,
                shape(Color.WHITE, Color.TRANSPARENT, radius));
    }

    private RippleDrawable buttonBackground(int color, int stroke, int radius, int inset) {
        GradientDrawable normal = shape(color, stroke, radius);
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_selected}, shape(selectedColor, selectedOutlineColor, radius));
        states.addState(new int[0], normal);
        return new RippleDrawable(ColorStateList.valueOf(rippleColor), new InsetDrawable(states, dp(inset)),
                new InsetDrawable(shape(Color.WHITE, Color.TRANSPARENT, radius), dp(inset)));
    }

    private GradientDrawable shape(int color, int stroke, int radius) {
        GradientDrawable background = new GradientDrawable();
        background.setColor(color);
        background.setStroke(dp(1), stroke);
        background.setCornerRadius(dp(radius));
        return background;
    }

    private void setFunctionKeysVisible(boolean visible) {
        specialKeysContent.setVisibility(visible ? GONE : VISIBLE);
        functionKeysContent.setVisibility(visible ? VISIBLE : GONE);
        popup.scrollTo(0, 0);
        requestLayout();
    }

    private void setActiveSubPanel(LinearLayout target) {
        activeSubPanel = target;
        specialKeys.setVisibility(target == specialKeys ? VISIBLE : GONE);
        if (target != specialKeys) {
            specialKeysContent.setVisibility(VISIBLE);
            functionKeysContent.setVisibility(GONE);
        }
        settingsPanel.setVisibility(target == settingsPanel ? VISIBLE : GONE);
        appsPanel.setVisibility(target == appsPanel ? VISIBLE : GONE);
        specialDisclosure.setSelected(target == specialKeys);
        settingsDisclosure.setSelected(target == settingsPanel);
        appsDisclosure.setSelected(target == appsPanel);
        spectatorAppsDisclosure.setSelected(target == appsPanel);
        if (target == null || target == settingsPanel || target == appsPanel) {
            popup.scrollTo(0, 0);
        }
        requestLayout();
    }

    private static void layoutAt(View view, Rect bounds) {
        if (view.getVisibility() != GONE) {
            view.layout(bounds.left, bounds.top, bounds.right, bounds.bottom);
        }
    }

    private static void measureExactly(View view, int width, int height) {
        view.measure(exact(width), exact(height));
    }

    private static int exact(int size) {
        return MeasureSpec.makeMeasureSpec(size, MeasureSpec.EXACTLY);
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(value, max));
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
