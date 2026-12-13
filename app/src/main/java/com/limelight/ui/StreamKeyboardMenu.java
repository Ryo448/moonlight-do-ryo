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

import com.limelight.R;
import com.limelight.nvstream.input.KeyboardPacket;

public final class StreamKeyboardMenu extends ViewGroup {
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
        void onModifier(Modifier modifier);
    }

    private static final int SURFACE = 0xCA22182B;
    private static final int CONTROL = 0x7D24192D;
    private static final int SELECTED = 0xEE554062;
    private static final int OUTLINE = 0x70CBB2D6;
    private static final int TEXT = 0xFFF9F1FB;
    private static final int SECONDARY_TEXT = 0xFFE0CCE9;
    private static final int RIPPLE = 0x40FAE5FF;

    private final int targetSize = dp(48);
    private final int gap = dp(6);
    private final int touchSlop;
    private final Rect insets = new Rect();
    private final Rect safe = new Rect();
    private final Rect handlePosition = new Rect();
    private final Rect chipPosition = new Rect();
    private final Rect popupPosition = new Rect();
    private final Modifier[] modifiers = Modifier.values();
    private final View[] modifierIndicators = new View[modifiers.length];
    private final TextView[] modifierChips = new TextView[modifiers.length];
    private final ImageButton handle;
    private final ImageView chevron;
    private final LinearLayout chips;
    private final ScrollView popup;
    private final LinearLayout panels;
    private final LinearLayout shortcuts;
    private final LinearLayout specialKeys;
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

        LinearLayout disclosure = addRow(shortcuts, context.getString(R.string.stream_keyboard_special));
        chevron = new ImageView(context);
        chevron.setImageResource(R.drawable.ic_stream_menu_chevron);
        disclosure.addView(chevron, new LinearLayout.LayoutParams(dp(16), dp(16)));
        specialKeys = addPanel();
        specialKeys.setVisibility(GONE);
        disclosure.setOnClickListener(view -> {
            boolean expand = !specialKeysVisible();
            specialKeys.setVisibility(expand ? VISIBLE : GONE);
            disclosure.setSelected(expand);
            if (!expand) {
                popup.scrollTo(0, 0);
            }
            requestLayout();
        });

        addRow(specialKeys, "Esc").setOnClickListener(view -> {
            listener.onEscape();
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
            indicator.setBackground(shape(SECONDARY_TEXT, Color.TRANSPARENT, 4));
            indicator.setVisibility(INVISIBLE);
            row.addView(indicator, new LinearLayout.LayoutParams(dp(7), dp(7)));
            modifierIndicators[i] = indicator;

            TextView chip = label(12, TEXT);
            chip.setText(modifier.label);
            chip.setGravity(Gravity.CENTER);
            chip.setBackground(buttonBackground(SELECTED, 15, 4));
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
        handle.setImageResource(R.drawable.ic_stream_keyboard);
        handle.setScaleType(ImageView.ScaleType.CENTER);
        handle.setBackground(buttonBackground(CONTROL, 18, 6));
        handle.setOnClickListener(view -> {
            if (!closeMenus()) {
                popup.scrollTo(0, 0);
                popup.setVisibility(VISIBLE);
                handle.setSelected(true);
                showChipsIfClosed();
            }
        });
        handle.setOnTouchListener(this::dragHandle);
        addView(handle);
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
        popup.setVisibility(GONE);
        handle.setSelected(false);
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
        safe.set(left, top, Math.max(left, width - insets.right - gap),
                Math.max(top, height - insets.bottom - gap));

        int x = clamp(anchorX, safe.left, safe.right - targetSize);
        int y = clamp(anchorY, safe.top, safe.bottom - targetSize);
        handlePosition.set(x, y, x + targetSize, y + targetSize);
        measureExactly(handle, targetSize, targetSize);

        if (chips.getVisibility() == VISIBLE) {
            measureChips();
        }
        if (popup.getVisibility() == VISIBLE) {
            measurePopup();
        }
    }

    private void measureChips() {
        int width = Math.min(activeCount * targetSize, safe.width());
        int leftSpace = handlePosition.left - safe.left;
        int rightSpace = safe.right - handlePosition.right;
        int x = handlePosition.right;
        int y = handlePosition.top;
        if (rightSpace < width) {
            if (leftSpace >= width) {
                x = handlePosition.left - width;
            }
            else {
                // A centered handle may have less room on either side than the whole row needs.
                x = clamp(handlePosition.centerX() - width / 2, safe.left, safe.right - width);
                y = handlePosition.bottom + targetSize <= safe.bottom ?
                        handlePosition.bottom : Math.max(safe.top, handlePosition.top - targetSize);
            }
        }
        chipPosition.set(x, y, x + width, y + targetSize);
        measureExactly(chips, width, targetSize);
    }

    private void measurePopup() {
        int mainWidth = Math.min(dp(204), safe.width());
        int specialWidth = dp(112);
        boolean sideBySide = specialKeysVisible() && mainWidth + specialWidth + gap <= safe.width();
        boolean alignRight = handlePosition.centerX() > safe.centerX();
        panels.setOrientation(sideBySide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        panels.setLayoutDirection(alignRight && sideBySide ? LAYOUT_DIRECTION_RTL : LAYOUT_DIRECTION_LTR);
        shortcuts.getLayoutParams().width = mainWidth;
        LinearLayout.LayoutParams specialParams = (LinearLayout.LayoutParams) specialKeys.getLayoutParams();
        specialParams.width = sideBySide ? specialWidth : mainWidth;
        specialParams.leftMargin = sideBySide && !alignRight ? gap : 0;
        specialParams.rightMargin = sideBySide && alignRight ? gap : 0;
        specialParams.topMargin = sideBySide ? 0 : gap;
        chevron.setRotation(sideBySide && alignRight ? 180 : specialKeysVisible() && !sideBySide ? 90 : 0);

        int width = sideBySide ? mainWidth + specialWidth + gap : mainWidth;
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
            if (!popupPosition.contains(x, y) && !handlePosition.contains(x, y) && closeMenus()) {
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

    private LinearLayout addPanel() {
        LinearLayout panel = new LinearLayout(getContext());
        panel.setLayoutDirection(LAYOUT_DIRECTION_LOCALE);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(4), dp(4), dp(4), dp(4));
        panel.setBackground(shape(SURFACE, OUTLINE, 14));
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
        TextView title = label(14, TEXT);
        title.setText(text);
        row.addView(title, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
        panel.addView(row, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        return row;
    }

    private void addShortcut(int labelRes, String keys, int keyCode, Listener listener) {
        LinearLayout row = addRow(shortcuts, getContext().getString(labelRes));
        TextView hint = label(12, SECONDARY_TEXT);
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
        GradientDrawable normal = shape(color, inset > 0 ? OUTLINE : Color.TRANSPARENT, radius);
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_selected}, shape(SELECTED, Color.TRANSPARENT, radius));
        states.addState(new int[0], normal);
        return new RippleDrawable(ColorStateList.valueOf(RIPPLE), new InsetDrawable(states, dp(inset)),
                new InsetDrawable(shape(Color.WHITE, Color.TRANSPARENT, radius), dp(inset)));
    }

    private GradientDrawable shape(int color, int stroke, int radius) {
        GradientDrawable background = new GradientDrawable();
        background.setColor(color);
        background.setStroke(dp(1), stroke);
        background.setCornerRadius(dp(radius));
        return background;
    }

    private boolean specialKeysVisible() {
        return specialKeys.getVisibility() == VISIBLE;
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
