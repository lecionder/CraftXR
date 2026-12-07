package dev.craftxr.launcher.ui;

import android.content.Context;
import android.content.res.TypedArray;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;

import java.util.Locale;

import dev.craftxr.launcher.R;

/**
 * A text field (the EditText inside it, styled CX.Field) with a label above, and below it an error line and an
 * optional character counter ({@code app:cxCounter}). Errors show in CraftXR's colours instead of the system popup.
 */
public class CxTextField extends LinearLayout {
    private final int counter;
    private final CharSequence label;
    private EditText edit;
    private TextView error, count;

    public CxTextField(Context c, @Nullable AttributeSet attrs) {
        super(c, attrs);
        setOrientation(VERTICAL);
        TypedArray a = c.obtainStyledAttributes(attrs, R.styleable.CxTextField);
        counter = a.getInt(R.styleable.CxTextField_cxCounter, 0);
        a.recycle();
        TypedArray h = c.obtainStyledAttributes(attrs, new int[]{android.R.attr.hint});
        label = h.getText(0);
        h.recycle();
    }

    /** A field built in code (forms inside dialogs). */
    public static CxTextField create(Context c, CharSequence label) {
        CxTextField f = new CxTextField(c, null, label);
        f.attach(new EditText(c));
        return f;
    }

    private CxTextField(Context c, @Nullable AttributeSet attrs, CharSequence label) {
        super(c, attrs);
        setOrientation(VERTICAL);
        counter = 0;
        this.label = label;
    }

    @Override
    protected void onFinishInflate() {
        super.onFinishInflate();
        for (int k = 0; k < getChildCount(); k++) {
            if (getChildAt(k) instanceof EditText) {
                EditText e = (EditText) getChildAt(k);
                removeViewAt(k);
                attach(e);
                return;
            }
        }
        attach(new EditText(getContext()));
    }

    private void attach(EditText e) {
        float dp = getResources().getDisplayMetrics().density;
        edit = e;
        if (label != null) {
            TextView l = new TextView(getContext());
            l.setTextAppearance(R.style.CX_Label);
            l.setText(label);
            LayoutParams lp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = Math.round(6 * dp);
            addView(l, lp);
            if (e.getHint() == null) e.setHint(label);
        }
        addView(e, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout row = new LinearLayout(getContext());
        error = new TextView(getContext());
        error.setTextColor(getContext().getColor(R.color.cx_error));
        error.setTextSize(12);
        error.setVisibility(View.GONE);
        row.addView(error, new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (counter > 0) {
            count = new TextView(getContext());
            count.setTextColor(getContext().getColor(R.color.cx_text_faint));
            count.setTextSize(12);
            row.addView(count);
        }
        LayoutParams rl = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rl.topMargin = Math.round(4 * dp);
        rl.setMarginStart(Math.round(4 * dp));
        rl.setMarginEnd(Math.round(4 * dp));
        addView(row, rl);
        e.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) {
                setError(null);
                updateCount();
            }
        });
        updateCount();
    }

    private void updateCount() {
        if (count == null) return;
        int n = edit.length();
        count.setText(String.format(Locale.ROOT, "%d / %d", n, counter));
        count.setTextColor(getContext().getColor(n > counter ? R.color.cx_error : R.color.cx_text_faint));
    }

    public EditText getEditText() {
        return edit;
    }

    /** Shows (null: clears) an error under the field and outlines it in red. */
    public void setError(@Nullable CharSequence msg) {
        if (error == null) return;
        error.setText(msg);
        error.setVisibility(msg == null ? View.GONE : View.VISIBLE);
        edit.setActivated(msg != null);
        if (msg != null) {
            edit.requestFocus();
            Motion.shake(edit);
            Motion.swap(error);
        }
    }
}
