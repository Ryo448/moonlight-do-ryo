package com.limelight.ui;

import android.content.Context;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.TextView;

import com.limelight.R;
import com.limelight.preferences.PreferenceConfiguration.KeyboardInputMode;

/**
 * Preview bar docked directly above the soft keyboard during streaming.
 * Supports read-only 3-line scrollable live preview in Instant mode, and an
 * editable 3-line notepad with Send or empty-state Backspace/Enter actions in Compose mode.
 */
public final class StreamKeyboardPreviewBar extends FrameLayout {

    public interface Listener {
        void onHideKeyboard();
        void onSendComposedText(String text);
        void onImmediateBackspace();
        void onImmediateEnter();
    }

    private final View contentRow;
    private final int basePaddingLeft;
    private final int basePaddingTop;
    private final int basePaddingRight;
    private final int basePaddingBottom;
    private int insetLeftPx;
    private int insetRightPx;
    private final View instantContainer;
    private final ThreeLineScrollView instantScroll;
    private final TextView instantText;
    private final EditText composeEdit;
    private final ImageButton sendButton;
    private final ImageButton backspaceButton;
    private final ImageButton enterButton;
    private final StringBuilder instantBuffer = new StringBuilder();
    private KeyboardInputMode inputMode = KeyboardInputMode.INSTANT;

    public StreamKeyboardPreviewBar(Context context, final Listener listener) {
        super(context);
        LayoutInflater.from(context).inflate(R.layout.view_keyboard_preview_bar, this, true);

        contentRow = findViewById(R.id.previewBarContentRow);
        basePaddingLeft = Math.max(contentRow.getPaddingLeft(), contentRow.getPaddingStart());
        basePaddingTop = contentRow.getPaddingTop();
        basePaddingRight = Math.max(contentRow.getPaddingRight(), contentRow.getPaddingEnd());
        basePaddingBottom = contentRow.getPaddingBottom();

        instantContainer = findViewById(R.id.previewInstantContainer);
        instantScroll = findViewById(R.id.previewInstantScroll);
        instantText = findViewById(R.id.previewInstantText);
        composeEdit = findViewById(R.id.previewComposeEdit);
        sendButton = findViewById(R.id.previewSendBtn);
        backspaceButton = findViewById(R.id.previewBackspaceBtn);
        enterButton = findViewById(R.id.previewEnterBtn);
        ImageButton hideButton = findViewById(R.id.previewHideKeyboardBtn);

        hideButton.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (listener != null) {
                    listener.onHideKeyboard();
                }
            }
        });

        sendButton.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                Editable text = composeEdit.getText();
                if (text != null && text.length() > 0 && listener != null) {
                    String payload = text.toString();
                    text.clear();
                    listener.onSendComposedText(payload);
                }
            }
        });

        backspaceButton.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (listener != null) {
                    listener.onImmediateBackspace();
                }
            }
        });

        enterButton.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (listener != null) {
                    listener.onImmediateEnter();
                }
            }
        });

        composeEdit.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                updateActionButtons();
            }
        });

        setInputMode(KeyboardInputMode.INSTANT);
    }

    public void setHorizontalInsets(int leftPx, int rightPx) {
        int clampedLeft = Math.max(0, leftPx);
        int clampedRight = Math.max(0, rightPx);
        if (clampedLeft == insetLeftPx && clampedRight == insetRightPx) {
            return;
        }
        insetLeftPx = clampedLeft;
        insetRightPx = clampedRight;
        contentRow.setPadding(
                basePaddingLeft + insetLeftPx,
                basePaddingTop,
                basePaddingRight + insetRightPx,
                basePaddingBottom);
    }

    public void setInputMode(KeyboardInputMode mode) {
        this.inputMode = mode != null ? mode : KeyboardInputMode.INSTANT;
        if (this.inputMode == KeyboardInputMode.COMPOSE) {
            instantContainer.setVisibility(GONE);
            composeEdit.setVisibility(VISIBLE);
        } else {
            composeEdit.setVisibility(GONE);
            instantContainer.setVisibility(VISIBLE);
        }
        updateActionButtons();
    }

    public EditText getComposeEditText() {
        return composeEdit;
    }

    public boolean isComposeFocused() {
        return inputMode == KeyboardInputMode.COMPOSE && composeEdit.hasFocus();
    }

    public void appendInstantText(String text) {
        if (text == null || text.isEmpty()) {
            return;
        }
        instantBuffer.append(text);
        refreshInstantView();
    }

    public void backspaceInstantText() {
        int len = instantBuffer.length();
        if (len > 0) {
            int lastCharStart = Character.offsetByCodePoints(instantBuffer, len, -1);
            instantBuffer.delete(lastCharStart, len);
            refreshInstantView();
        }
    }

    public void clearText() {
        instantBuffer.setLength(0);
        instantText.setText("");
        Editable editable = composeEdit.getText();
        if (editable != null) {
            editable.clear();
        }
        updateActionButtons();
    }

    private void refreshInstantView() {
        instantText.setText(instantBuffer.toString());
        instantScroll.post(new Runnable() {
            @Override
            public void run() {
                instantScroll.fullScroll(View.FOCUS_DOWN);
            }
        });
    }

    private void updateActionButtons() {
        if (inputMode != KeyboardInputMode.COMPOSE) {
            sendButton.setVisibility(GONE);
            backspaceButton.setVisibility(GONE);
            enterButton.setVisibility(GONE);
            return;
        }

        Editable editable = composeEdit.getText();
        boolean hasText = editable != null && editable.length() > 0;
        sendButton.setVisibility(hasText ? VISIBLE : GONE);
        backspaceButton.setVisibility(hasText ? GONE : VISIBLE);
        enterButton.setVisibility(hasText ? GONE : VISIBLE);
    }
}
