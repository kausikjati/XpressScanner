package com.xpressscanner.ui;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;
import static com.xpressscanner.ui.AppColors.*;

import android.app.Activity;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.camera.view.PreviewView;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.widget.NestedScrollView;

import com.xpressscanner.R;

/** Common scanner chrome. All camera and session actions are owned by the activities. */
public final class ScannerLayout {
    private final Activity activity;
    private final ScannerUi ui;
    public final PreviewView preview;
    public final BarcodeOverlayView overlay;
    public final LinearLayout header;
    public final LinearLayout above;
    public final LinearLayout below;
    public final Button mode;
    public final ImageButton flash;
    public final TextView status;
    public final int spacing;
    private final TextView instruction;
    private final FrameLayout viewport;
    private boolean automatic = true;
    private boolean idle;

    public ScannerLayout(Activity activity, ScannerUi ui) {
        this.activity = activity;
        this.ui = ui;
        spacing = activity.getResources().getConfiguration().screenHeightDp < 680 ? 8 : 14;
        header = ui.row();
        above = ui.column();
        below = ui.column();
        status = ui.text("", 13, MUTED, false);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        status.setCompoundDrawablePadding(ui.dp(7));
        status.setGravity(Gravity.CENTER_VERTICAL);
        viewport = new FrameLayout(activity);
        viewport.setBackground(ui.shape(INK, 0, 26));
        viewport.setClipToOutline(true);
        preview = new PreviewView(activity);
        preview.setScaleType(PreviewView.ScaleType.FILL_CENTER);
        preview.setBackgroundColor(INK);
        viewport.addView(preview, MATCH_PARENT, MATCH_PARENT);
        overlay = new BarcodeOverlayView(activity);
        viewport.addView(overlay, MATCH_PARENT, MATCH_PARENT);
        instruction = ui.text("", 13, TEXT, true);
        instruction.setBackground(ui.shape(SCRIM, 0, 22));
        instruction.setGravity(Gravity.CENTER);
        ui.pad(instruction, 14, 7);
        FrameLayout.LayoutParams caption = new FrameLayout.LayoutParams(
                WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        caption.setMargins(ui.dp(10), ui.dp(14), ui.dp(10), 0);
        viewport.addView(instruction, caption);
        mode = ui.button(R.string.auto, R.drawable.ic_auto, TEXT, SCRIM);
        flash = ui.iconButton(R.drawable.ic_flash_off, R.string.torch_on, TEXT, SCRIM);
        LinearLayout toolbar = ui.row();
        toolbar.addView(mode);
        toolbar.addView(new android.widget.Space(activity), ui.grow());
        toolbar.addView(flash, ui.dp(48), ui.dp(48));
        ui.pad(toolbar, 14, 12);
        viewport.addView(toolbar, new FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM));
        showMode(true);
    }

    public void title(int resource) {
        TextView title = ui.text(activity.getText(resource), 21, TEXT, true);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setLetterSpacing(-0.03f);
        title.setAccessibilityHeading(true);
        header.addView(title, ui.grow());
        ui.gap(header, 6);
    }

    public void showMode(boolean auto) {
        automatic = auto;
        ui.style(mode, auto ? R.string.auto : R.string.hold, auto ? R.drawable.ic_auto : R.drawable.ic_hold,
                auto ? MINT : VIOLET, SCRIM);
        mode.setContentDescription(activity.getText(auto ? R.string.auto_description : R.string.hold_description));
        updateHint();
    }

    public void showIdle(boolean idle) {
        this.idle = idle;
        updateHint();
    }

    private void updateHint() {
        instruction.setText(idle ? R.string.idle : automatic ? R.string.align : R.string.press);
    }

    public void showFlash(boolean on) {
        flash.setImageResource(on ? R.drawable.ic_flash : R.drawable.ic_flash_off);
        flash.setColorFilter(on ? INK : TEXT);
        flash.setContentDescription(activity.getText(on ? R.string.torch_off : R.string.torch_on));
        flash.setBackground(ui.action(on ? MINT : SCRIM, 24));
    }

    public void showStatus(String message, int color) {
        status.setTextColor(color);
        status.setText(message);
        android.graphics.drawable.GradientDrawable dot = ui.shape(color, 0, 4);
        dot.setBounds(0, 0, ui.dp(7), ui.dp(7));
        status.setCompoundDrawablesRelative(dot, null, null, null);
    }

    public void install() {
        WindowCompat.setDecorFitsSystemWindows(activity.getWindow(), false);
        activity.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        Configuration config = activity.getResources().getConfiguration();
        boolean split = config.screenWidthDp >= 640 && config.screenWidthDp > config.screenHeightDp;
        LinearLayout root = ui.row();
        root.setBackgroundColor(INK);
        root.setGravity(Gravity.CENTER);
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            Insets safe = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout() | WindowInsetsCompat.Type.ime());
            v.setPadding(safe.left, safe.top, safe.right, safe.bottom);
            return WindowInsetsCompat.CONSUMED;
        });
        NestedScrollView scroll = new NestedScrollView(activity);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(true);
        LinearLayout controls = ui.column();
        ui.pad(controls, config.screenWidthDp < 360 ? 12 : 18, spacing);
        controls.addView(header, ui.line(0));
        controls.addView(above, ui.line(spacing));
        if (split) {
            LinearLayout.LayoutParams left = new LinearLayout.LayoutParams(0, MATCH_PARENT, 1);
            left.setMargins(ui.dp(14), ui.dp(14), 0, ui.dp(14));
            root.addView(viewport, left);
            controls.setGravity(Gravity.CENTER_VERTICAL);
        } else {
            // The minimum preview height remains available even with a keyboard or large text.
            LinearLayout.LayoutParams camera = new LinearLayout.LayoutParams(MATCH_PARENT, ui.dp(244), 1);
            camera.topMargin = ui.dp(spacing);
            controls.addView(viewport, camera);
        }
        controls.addView(below, ui.line(spacing));
        scroll.addView(controls);
        int width = config.screenWidthDp > 600 ? ui.dp(600) : MATCH_PARENT;
        if (split) width = ui.dp(Math.min(420, config.screenWidthDp / 2));
        root.addView(scroll, width, MATCH_PARENT);
        activity.setContentView(root);
    }
}
