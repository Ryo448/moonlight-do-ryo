package com.limelight.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Rect;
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
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import com.limelight.R;
import com.limelight.nvstream.input.KeyboardPacket;
import com.limelight.preferences.PreferenceConfiguration.KeyboardInputMode;
import com.limelight.preferences.PreferenceConfiguration.ScreenOrientation;
import com.limelight.preferences.PreferenceConfiguration.TouchMode;

public final class StreamKeyboardMenu extends ViewGroup {
    private static final int HANDLE_ALPHA_IDLE = 0xB8;
    private static final int HANDLE_ALPHA_ACTIVE = 0xEE;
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
        void onDelete();
        void onPrintScreen();
        void onModifier(Modifier modifier);
        void onTouchModeSettings();
        void onKeyboardSettings();
        void onScreenSettings();
        void onExtrasSettings();
        void onToggleKeyboard();
    }

    private final int surfaceColor;
    private final int controlColor;
    private final int selectedColor;
    private final int outlineColor;
    private final int textColor;
    private final int secondaryTextColor;
    private final int activeDotColor;
    private final int rippleColor;

    private final int targetSize = dp(48);
    private final int gap = dp(6);
    private final int touchSlop;
    private final Rect insets = new Rect();
    private final Rect safe = new Rect();
    private final Rect handlePosition = new Rect();
    private final Rect keyboardHandlePosition = new Rect();
    private final Rect clusterBounds = new Rect();
    private final Rect chipPosition = new Rect();
    private final Rect popupPosition = new Rect();
    private final Modifier[] modifiers = Modifier.values();
    private final View[] modifierIndicators = new View[modifiers.length];
    private final TextView[] modifierChips = new TextView[modifiers.length];
    private final ImageButton handle;
    private final ImageButton keyboardHandle;
    private final ImageView specialChevron;
    private final ImageView settingsChevron;
    private final LinearLayout chips;
    private final ScrollView popup;
    private final LinearLayout panels;
    private final LinearLayout shortcuts;
    private final LinearLayout specialDisclosure;
    private final LinearLayout specialKeys;
    private final LinearLayout settingsDisclosure;
    private final LinearLayout settingsPanel;
    private final ImageView touchModeIcon;
    private final TextView touchModeLabel;
    private final TextView keyboardModeLabel;
    private final ImageView screenSettingsIcon;
    private final TextView screenSettingsLabel;
    private final TextView extrasLabel;
    private LinearLayout activeSubPanel;
    private int extraBottomInset;
    private boolean showFloatingKeyboardButton;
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
        touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        surfaceColor = ContextCompat.getColor(context, R.color.velvet_keyboard_surface);
        controlColor = ContextCompat.getColor(context, R.color.velvet_keyboard_control);
        selectedColor = ContextCompat.getColor(context, R.color.velvet_keyboard_selected);
        outlineColor = ContextCompat.getColor(context, R.color.velvet_keyboard_outline);
        textColor = ContextCompat.getColor(context, R.color.velvet_keyboard_text);
        secondaryTextColor = ContextCompat.getColor(context, R.color.velvet_keyboard_text_secondary);
        activeDotColor = ContextCompat.getColor(context, R.color.velvet_keyboard_active_dot);
        rippleColor = ContextCompat.getColor(context, R.color.velvet_keyboard_ripple);

        popup = new ScrollView(context);
        popup.setClipToPadding(false);
        popup.setOverScrollMode(OVER_SCROLL_IF_CONTENT_SCROLLS);
        popup.setScrollbarFadingEnabled(false);
        popup.setScrollBarStyle(SCROLLBARS_INSIDE_OVERLAY);
        popup.setFocusable(false);
        popup.setVisibility(GONE);
        addView(popup);

        panels = new LinearLayout(context);
        panels.setGravity(Gravity.TOP | Gravity.START);
        popup.addView(panels, new ScrollView.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        shortcuts = addPanel();
        addShortcut(R.string.stream_keyboard_select_all, "Ctrl+A", KeyEvent.KEYCODE_A, listener);
        addShortcut(R.string.stream_keyboard_copy, "Ctrl+C", KeyEvent.KEYCODE_C, listener);
        addShortcut(R.string.stream_keyboard_paste, "Ctrl+V", KeyEvent.KEYCODE_V, listener);
        addShortcut(R.string.stream_keyboard_cut, "Ctrl+X", KeyEvent.KEYCODE_X, listener);

        specialDisclosure = addRow(shortcuts, context.getString(R.string.stream_keyboard_special));
        specialChevron = new ImageView(context);
        specialChevron.setImageResource(R.drawable.ic_stream_menu_chevron);
        specialDisclosure.addView(specialChevron, new LinearLayout.LayoutParams(dp(16), dp(16)));

        View divider = new View(context);
        divider.setBackgroundColor(Color.argb(0x55, Color.red(outlineColor), Color.green(outlineColor), Color.blue(outlineColor)));
        LinearLayout.LayoutParams dividerParams = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(1));
        dividerParams.setMargins(dp(10), dp(3), dp(10), dp(3));
        shortcuts.addView(divider, dividerParams);

        settingsDisclosure = addRow(shortcuts, context.getString(R.string.stream_menu_settings));
        settingsChevron = new ImageView(context);
        settingsChevron.setImageResource(R.drawable.ic_stream_menu_chevron);
        settingsDisclosure.addView(settingsChevron, new LinearLayout.LayoutParams(dp(16), dp(16)));

        specialKeys = addPanel();
        specialKeys.setVisibility(GONE);
        specialDisclosure.setOnClickListener(view ->
                setActiveSubPanel(activeSubPanel == specialKeys ? null : specialKeys));

        settingsPanel = addPanel();
        settingsPanel.setVisibility(GONE);
        settingsDisclosure.setOnClickListener(view ->
                setActiveSubPanel(activeSubPanel == settingsPanel ? null : settingsPanel));

        SettingsRowHolder touchRow = addSettingsRow(
                R.string.stream_menu_touch_mode,
                R.drawable.ic_velvet_touch_trackpad,
                view -> {
                    closeMenus();
                    listener.onTouchModeSettings();
                });
        touchModeIcon = touchRow.icon;
        touchModeLabel = touchRow.subtitle;

        SettingsRowHolder keyboardRow = addSettingsRow(
                R.string.stream_menu_keyboard,
                R.drawable.ic_stream_keyboard,
                view -> {
                    closeMenus();
                    listener.onKeyboardSettings();
                });
        keyboardModeLabel = keyboardRow.subtitle;

        SettingsRowHolder screenRow = addSettingsRow(
                R.string.stream_menu_screen,
                R.drawable.ic_velvet_orient_landscape,
                view -> {
                    closeMenus();
                    listener.onScreenSettings();
                });
        screenSettingsIcon = screenRow.icon;
        screenSettingsLabel = screenRow.subtitle;

        SettingsRowHolder extrasRow = addSettingsRow(
                R.string.stream_menu_extras,
                R.drawable.ic_velvet_extras,
                view -> {
                    closeMenus();
                    listener.onExtrasSettings();
                });
        extrasLabel = extrasRow.subtitle;

        setTouchMode(TouchMode.TRACKPAD);
        setKeyboardInputMode(KeyboardInputMode.INSTANT);
        setScreenSettings(ScreenOrientation.LANDSCAPE, false);
        setExtrasSummary(false);

        addRow(specialKeys, "Esc").setOnClickListener(view -> {
            listener.onEscape();
            closeMenus();
        });
        addRow(specialKeys, context.getString(R.string.stream_keyboard_delete)).setOnClickListener(view -> {
            listener.onDelete();
            closeMenus();
        });
        addRow(specialKeys, context.getString(R.string.stream_keyboard_print_screen)).setOnClickListener(view -> {
            listener.onPrintScreen();
            closeMenus();
        });

        chips = new LinearLayout(context);
        chips.setOrientation(LinearLayout.HORIZONTAL);
        chips.setVisibility(GONE);
        addView(chips);
        for (int i = 0; i < modifiers.length; i++) {
            Modifier modifier = modifiers[i];
            LinearLayout row = addRow(specialKeys, modifier.label);
            row.setOnClickListener(view -> listener.onModifier(modifier));
            View indicator = new View(context);
            indicator.setBackground(shape(activeDotColor, Color.TRANSPARENT, 4));
            indicator.setVisibility(INVISIBLE);
            row.addView(indicator, new LinearLayout.LayoutParams(dp(7), dp(7)));
            modifierIndicators[i] = indicator;

            TextView chip = label(12, textColor);
            chip.setText(modifier.label);
            chip.setGravity(Gravity.CENTER);
            chip.setBackground(buttonBackground(selectedColor, 15, 4));
            chip.setContentDescription(context.getString(R.string.stream_keyboard_release_key, modifier.label));
            chip.setOnClickListener(view -> listener.onModifier(modifier));
            chip.setFocusable(false);
            chip.setVisibility(GONE);
            chips.addView(chip, new LinearLayout.LayoutParams(targetSize, targetSize));
            modifierChips[i] = chip;
        }

        handle = new ImageButton(context);
        handle.setFocusable(false);
        handle.setContentDescription(context.getString(R.string.stream_keyboard_shortcuts));
        handle.setImageResource(R.mipmap.ic_launcher);
        handle.setScaleType(ImageView.ScaleType.FIT_CENTER);
        handle.setPadding(dp(9), dp(9), dp(9), dp(9));
        handle.setImageAlpha(HANDLE_ALPHA_IDLE);
        handle.setBackground(buttonBackground(controlColor, 18, 6));
        handle.setOnClickListener(view -> {
            if (!closeMenus()) {
                popup.scrollTo(0, 0);
                popup.setVisibility(VISIBLE);
                handle.setSelected(true);
                handle.setImageAlpha(HANDLE_ALPHA_ACTIVE);
                showChipsIfClosed();
            }
        });
        handle.setOnTouchListener(this::dragHandle);
        addView(handle);

        keyboardHandle = new ImageButton(context);
        keyboardHandle.setFocusable(false);
        keyboardHandle.setContentDescription(context.getString(R.string.stream_kb_cd_toggle_button));
        keyboardHandle.setImageResource(R.drawable.ic_stream_keyboard);
        keyboardHandle.setScaleType(ImageView.ScaleType.CENTER);
        keyboardHandle.setImageAlpha(HANDLE_ALPHA_IDLE);
        keyboardHandle.setBackground(buttonBackground(controlColor, 18, 6));
        keyboardHandle.setVisibility(GONE);
        keyboardHandle.setOnClickListener(view -> {
            closeMenus();
            listener.onToggleKeyboard();
        });
        keyboardHandle.setOnTouchListener(this::dragHandle);
        addView(keyboardHandle);
    }

    public void setTouchMode(TouchMode mode) {
        touchModeIcon.setImageResource(TouchModeDialog.getIconRes(mode));
        touchModeLabel.setText(TouchModeDialog.getShortLabelRes(mode));
    }

    public void setKeyboardInputMode(KeyboardInputMode mode) {
        keyboardModeLabel.setText(KeyboardSettingsDialog.getInputModeShortLabelRes(mode));
    }

    public void setScreenSettings(ScreenOrientation orientation, boolean allowZoom) {
        screenSettingsIcon.setImageResource(ScreenSettingsDialog.getOrientationIconRes(orientation));
        String orientLabel = getContext().getString(ScreenSettingsDialog.getOrientationShortLabelRes(orientation));
        if (allowZoom) {
            screenSettingsLabel.setText(getContext().getString(R.string.stream_screen_summary_with_zoom, orientLabel));
        } else {
            screenSettingsLabel.setText(orientLabel);
        }
    }

    public void setExtrasSummary(boolean syncClipboard) {
        extrasLabel.setText(syncClipboard
                ? R.string.stream_extras_summary_on
                : R.string.stream_extras_summary_off);
    }

    public void setShowFloatingKeyboardButton(boolean show) {
        this.showFloatingKeyboardButton = show;
        keyboardHandle.setVisibility(show ? VISIBLE : GONE);
        requestLayout();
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
            View row = (View) modifierIndicators[i].getParent();
            row.setSelected(active);
            modifierIndicators[i].setVisibility(active ? VISIBLE : INVISIBLE);
            modifierChips[i].setVisibility(active ? VISIBLE : GONE);
            if (active) {
                activeCount++;
            }
        }
        showChipsIfClosed();
    }

    public boolean closeMenus() {
        if (popup.getVisibility() != VISIBLE) {
            return false;
        }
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
        int mainWidth = Math.min(dp(204), safe.width());
        int subWidth = activeSubPanel == settingsPanel ? dp(192) : dp(112);
        boolean hasSub = activeSubPanel != null;
        boolean sideBySide = hasSub && mainWidth + subWidth + gap <= safe.width();
        boolean alignRight = handlePosition.centerX() > safe.centerX();
        panels.setOrientation(sideBySide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        panels.setLayoutDirection(alignRight && sideBySide ? LAYOUT_DIRECTION_RTL : LAYOUT_DIRECTION_LTR);
        shortcuts.getLayoutParams().width = mainWidth;
        if (hasSub) {
            LinearLayout.LayoutParams subParams = (LinearLayout.LayoutParams) activeSubPanel.getLayoutParams();
            subParams.width = sideBySide ? subWidth : mainWidth;
            subParams.leftMargin = sideBySide && !alignRight ? gap : 0;
            subParams.rightMargin = sideBySide && alignRight ? gap : 0;
            subParams.topMargin = sideBySide ? 0 : gap;
        }
        specialChevron.setRotation(activeSubPanel == specialKeys ? (sideBySide && alignRight ? 180 : !sideBySide ? 90 : 0) : 0);
        settingsChevron.setRotation(activeSubPanel == settingsPanel ? (sideBySide && alignRight ? 180 : !sideBySide ? 90 : 0) : 0);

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

    private static final class SettingsRowHolder {
        final ImageView icon;
        final TextView subtitle;

        SettingsRowHolder(ImageView icon, TextView subtitle) {
            this.icon = icon;
            this.subtitle = subtitle;
        }
    }

    private SettingsRowHolder addSettingsRow(int titleRes, int iconRes, View.OnClickListener onClick) {
        Context context = getContext();
        LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(targetSize);
        row.setFocusable(false);
        row.setPadding(dp(10), dp(6), dp(10), dp(6));
        row.setBackground(buttonBackground(Color.TRANSPARENT, 10, 0));

        ImageView icon = new ImageView(context);
        icon.setImageResource(iconRes);
        icon.setColorFilter(textColor);
        LinearLayout.LayoutParams iconParams = new LinearLayout.LayoutParams(dp(18), dp(18));
        iconParams.setMarginEnd(dp(10));
        row.addView(icon, iconParams);

        LinearLayout textCol = new LinearLayout(context);
        textCol.setOrientation(LinearLayout.VERTICAL);
        TextView title = label(14, textColor);
        title.setText(titleRes);
        TextView subtitle = label(11, secondaryTextColor);
        subtitle.setMaxLines(1);
        subtitle.setEllipsize(TextUtils.TruncateAt.END);
        textCol.addView(title);
        textCol.addView(subtitle);
        row.addView(textCol, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
        row.setOnClickListener(onClick);
        settingsPanel.addView(row, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        return new SettingsRowHolder(icon, subtitle);
    }

    private LinearLayout addPanel() {
        LinearLayout panel = new LinearLayout(getContext());
        panel.setLayoutDirection(LAYOUT_DIRECTION_LOCALE);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(4), dp(4), dp(4), dp(4));
        panel.setBackground(shape(surfaceColor, outlineColor, 14));
        panels.addView(panel, new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
        return panel;
    }

    private LinearLayout addRow(LinearLayout panel, String text) {
        LinearLayout row = new LinearLayout(getContext());
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(targetSize);
        row.setFocusable(false);
        row.setPadding(dp(10), dp(4), dp(10), dp(4));
        row.setBackground(buttonBackground(Color.TRANSPARENT, 10, 0));
        TextView title = label(14, textColor);
        title.setText(text);
        row.addView(title, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
        panel.addView(row, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        return row;
    }

    private void addShortcut(int labelRes, String keys, int keyCode, Listener listener) {
        LinearLayout row = addRow(shortcuts, getContext().getString(labelRes));
        TextView hint = label(12, secondaryTextColor);
        hint.setText(keys);
        hint.setPaddingRelative(dp(8), 0, 0, 0);
        hint.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.addView(hint);
        row.setOnClickListener(view -> {
            listener.onShortcut(keyCode);
            closeMenus();
        });
    }

    private TextView label(int size, int color) {
        TextView label = new TextView(getContext());
        label.setTextSize(size);
        label.setTextColor(color);
        return label;
    }

    private RippleDrawable buttonBackground(int color, int radius, int inset) {
        GradientDrawable normal = shape(color, inset > 0 ? outlineColor : Color.TRANSPARENT, radius);
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_selected}, shape(selectedColor, Color.TRANSPARENT, radius));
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

    private void setActiveSubPanel(LinearLayout target) {
        activeSubPanel = target;
        specialKeys.setVisibility(target == specialKeys ? VISIBLE : GONE);
        settingsPanel.setVisibility(target == settingsPanel ? VISIBLE : GONE);
        specialDisclosure.setSelected(target == specialKeys);
        settingsDisclosure.setSelected(target == settingsPanel);
        if (target == null) {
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
