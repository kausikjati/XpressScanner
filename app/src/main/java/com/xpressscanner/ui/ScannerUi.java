package com.xpressscanner.ui;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;
import static com.xpressscanner.ui.AppColors.*;

import android.app.Activity;
import android.app.Dialog;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import com.xpressscanner.R;

/** Shared controls for the two scanner screens and their dialogs. */
public final class ScannerUi {
    private final Activity activity;

    public ScannerUi(Activity activity) {
        this.activity = activity;
    }

    public int dp(int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }

    public GradientDrawable shape(int fill, int stroke, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        if (stroke != 0) d.setStroke(dp(1), stroke);
        d.setCornerRadius(dp(radius));
        return d;
    }

    public Drawable action(int fill, int radius) {
        return new RippleDrawable(ColorStateList.valueOf(fill == MINT ? 0x33000000 : 0x30FFFFFF),
                shape(fill, 0, radius), shape(TEXT, 0, radius));
    }

    public LinearLayout column() {
        LinearLayout layout = new LinearLayout(activity);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    public LinearLayout row() {
        LinearLayout layout = new LinearLayout(activity);
        layout.setGravity(Gravity.CENTER_VERTICAL);
        return layout;
    }

    public LinearLayout.LayoutParams grow() {
        return new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1);
    }

    public LinearLayout actions(Button first, Button second) {
        if (activity.getResources().getConfiguration().fontScale >= 1.4f) {
            LinearLayout stack = column();
            stack.addView(first, line(0));
            stack.addView(second, line(8));
            return stack;
        }
        LinearLayout actions = row();
        actions.addView(first, grow());
        gap(actions, 10);
        actions.addView(second, grow());
        return actions;
    }

    public LinearLayout.LayoutParams line(int top) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        params.topMargin = dp(top);
        return params;
    }

    public void gap(LinearLayout parent, int width) {
        parent.addView(new android.widget.Space(activity), dp(width), 1);
    }

    public void pad(View view, int horizontal, int vertical) {
        view.setPadding(dp(horizontal), dp(vertical), dp(horizontal), dp(vertical));
    }

    public TextView text(CharSequence value, int size, int color, boolean bold) {
        TextView view = new TextView(activity);
        view.setText(value);
        view.setTextColor(color);
        view.setTextSize(size);
        if (bold) view.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return view;
    }

    public TextView caption(int resource) {
        TextView view = text(activity.getText(resource), 11, MUTED, true);
        view.setLetterSpacing(0.11f);
        return view;
    }

    public void oneLine(TextView text) {
        text.setSingleLine();
        text.setEllipsize(TextUtils.TruncateAt.END);
    }

    public Drawable drawable(int icon, int tint, int size) {
        Drawable d = ContextCompat.getDrawable(activity, icon).mutate();
        d.setTint(tint);
        d.setBounds(0, 0, dp(size), dp(size));
        return d;
    }

    public ImageView icon(int icon, int tint) {
        ImageView view = new ImageView(activity);
        view.setImageResource(icon);
        view.setColorFilter(tint);
        return view;
    }

    public ImageButton iconButton(int icon, int description, int tint, int fill) {
        ImageButton button = new ImageButton(activity);
        button.setImageResource(icon);
        button.setColorFilter(tint);
        button.setContentDescription(activity.getText(description));
        button.setBackground(action(fill, 24));
        button.setScaleType(ImageView.ScaleType.FIT_CENTER);
        button.setMinimumWidth(dp(48));
        button.setMinimumHeight(dp(48));
        pad(button, 13, 13);
        return button;
    }

    public Button button(int label, int icon, int tint, int fill) {
        Button button = new Button(activity);
        button.setStateListAnimator(null);
        button.setAllCaps(false);
        button.setLetterSpacing(0);
        button.setTextSize(14);
        button.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        button.setMinWidth(0);
        button.setMinimumWidth(dp(48));
        button.setMinHeight(dp(48));
        button.setMinimumHeight(dp(48));
        button.setGravity(Gravity.CENTER);
        style(button, label, icon, tint, fill);
        return button;
    }

    public void style(Button button, int label, int icon, int tint, int fill) {
        button.setText(label);
        button.setTextColor(tint);
        button.setBackground(action(fill, 16));
        pad(button, 12, 8);
        button.setCompoundDrawablePadding(dp(7));
        button.setCompoundDrawablesRelative(icon == 0 ? null : drawable(icon, tint, 19), null, null, null);
    }

    public EditText input(int hint) {
        EditText field = new EditText(activity);
        field.setHint(hint);
        field.setTextColor(TEXT);
        field.setHintTextColor(MUTED);
        field.setTextSize(16);
        field.setMinimumHeight(dp(54));
        StateListDrawable background = new StateListDrawable();
        background.addState(new int[]{android.R.attr.state_focused}, shape(PANEL, MINT, 16));
        background.addState(new int[0], shape(PANEL, LINE, 16));
        field.setBackground(background);
        pad(field, 14, 12);
        return field;
    }

    public LinearLayout card() {
        LinearLayout card = column();
        card.setBackground(shape(PANEL, LINE, 18));
        pad(card, 14, 12);
        return card;
    }

    public LinearLayout empty(int icon, int message) {
        LinearLayout content = column();
        content.setGravity(Gravity.CENTER);
        pad(content, 4, 20);
        content.addView(icon(icon, VIOLET), dp(34), dp(34));
        TextView label = text(activity.getText(message), 15, MUTED, false);
        label.setGravity(Gravity.CENTER);
        content.addView(label, line(12));
        return content;
    }

    public final class Sheet {
        public final Dialog dialog = new Dialog(activity, android.R.style.Theme_Material_Dialog_NoActionBar);
        public final LinearLayout body = column();

        public Sheet(int title) {
            LinearLayout content = column();
            content.setBackground(shape(INK, LINE, 26));
            pad(content, 16, 16);
            LinearLayout head = row();
            TextView heading = text(activity.getText(title), 21, TEXT, true);
            heading.setAccessibilityHeading(true);
            head.addView(heading, grow());
            ImageButton close = iconButton(R.drawable.ic_close, R.string.close, TEXT, RAISED);
            close.setOnClickListener(v -> dialog.dismiss());
            head.addView(close, dp(48), dp(48));
            content.addView(head);
            ScrollView scroll = new ScrollView(activity);
            scroll.addView(body);
            content.addView(scroll, line(12));
            dialog.setContentView(content);
            dialog.setCanceledOnTouchOutside(true);
            Window window = dialog.getWindow();
            window.setBackgroundDrawableResource(android.R.color.transparent);
            window.setDimAmount(0.68f);
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }

        public void show() {
            dialog.show();
            int width = activity.getResources().getConfiguration().screenWidthDp;
            dialog.getWindow().setLayout(dp(Math.min(480, width - 24)), WRAP_CONTENT);
        }
    }
}
