package com.xpressscanner.ui;

import static android.view.View.MeasureSpec.*;
import static org.junit.Assert.*;

import android.Manifest;
import android.app.Activity;
import android.app.Dialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.core.graphics.ColorUtils;
import androidx.core.widget.NestedScrollView;

import com.xpressscanner.MainActivity;
import com.xpressscanner.OfflineScanActivity;
import com.xpressscanner.R;
import com.xpressscanner.logic.OfflineCsvStore;
import com.xpressscanner.logic.ScanHistoryRepository;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowDialog;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "w390dp-h844dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class ScannerDesignTest {
    @Test public void scannerControlsAndDialogs() throws Exception {
        MainActivity activity = Robolectric.buildActivity(MainActivity.class).setup().get();
        View root = activity.findViewById(android.R.id.content);
        render(root, 390, 790, "scanner");
        button(root, R.string.auto).performClick();
        assertNotNull(button(root, R.string.hold));
        EditText field = find(root, EditText.class);
        View send = button(root, R.string.send);
        assertFalse(send.isEnabled());
        field.setText("123456789012");
        assertTrue(send.isEnabled());
        render(root, 390, 790, "hold");
        checkDialog(root, R.string.history, "history");
        ScanHistoryRepository history = new ScanHistoryRepository(
                activity.getSharedPreferences("XpressPrefs", Context.MODE_PRIVATE));
        for (int i = 0; i < 6; i++) history.saveScan("XS-00000" + i);
        checkDialog(root, R.string.history, "history-full", R.string.copy, R.string.resend, R.string.clear);
        checkDialog(root, R.string.bulk, "bulk");
        checkDialog(root, R.string.help, "help");
    }

    @Test public void offlineSessionAndFiles() throws Exception {
        OfflineScanActivity activity = Robolectric.buildActivity(OfflineScanActivity.class).setup().get();
        View root = activity.findViewById(android.R.id.content);
        render(root, 390, 790, "offline");
        View start = button(root, R.string.start);
        View end = button(root, R.string.end);
        assertTrue(start.isEnabled());
        assertFalse(end.isEnabled());
        start.performClick();
        assertFalse(start.isEnabled());
        assertTrue(end.isEnabled());
        render(root, 390, 790, "running");
        end.performClick();
        assertTrue(start.isEnabled());
        assertFalse(end.isEnabled());
        checkDialog(root, R.string.files, "files");
        new OfflineCsvStore(activity).createCsv(Collections.singletonList(
                new OfflineCsvStore.ScanRow("XS-12345", System.currentTimeMillis())));
        checkDialog(root, R.string.files, "files-full", R.string.save, R.string.share, R.string.delete);
    }

    @Test @Config(qualifiers = "w320dp-h568dp-mdpi")
    public void compactPhone() throws Exception {
        View main = content(MainActivity.class);
        render(main, 320, 520, "small");
        assertVisible(main, R.string.history);
        find(main, NestedScrollView.class).scrollTo(0, main.getHeight());
        assertVisible(main, R.string.send);
        View offline = content(OfflineScanActivity.class);
        render(offline, 320, 520, "small-offline");
        assertVisible(offline, R.string.start);
        assertVisible(offline, R.string.end);
    }

    @Test @Config(qualifiers = "w800dp-h390dp-land-mdpi")
    public void landscapePhone() throws Exception {
        View main = content(MainActivity.class);
        render(main, 800, 342, "landscape");
        assertVisible(main, R.string.send);
        assertTrue(bounds(main, find(main, BarcodeOverlayView.class)).right
                < bounds(main, button(main, R.string.history)).left);
        View offline = content(OfflineScanActivity.class);
        render(offline, 800, 342, "landscape-offline");
        assertVisible(offline, R.string.start);
        assertVisible(offline, R.string.end);
    }

    @Test public void devicePicker() throws Exception {
        MainActivity activity = Robolectric.buildActivity(MainActivity.class).setup().get();
        View root = activity.findViewById(android.R.id.content);
        Shadows.shadowOf(activity.getApplication()).grantPermissions(Manifest.permission.BLUETOOTH_CONNECT);
        BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
        Shadows.shadowOf(adapter).setEnabled(true);
        checkDialog(root, R.string.device, "devices", R.string.no_devices);
        BluetoothDevice laptop = adapter.getRemoteDevice("00:11:22:33:44:55");
        Shadows.shadowOf(laptop).setName("Shipping desk");
        Shadows.shadowOf(adapter).setBondedDevices(Collections.singleton(laptop));
        checkDialog(root, R.string.device, "devices-full", R.string.devices);
    }

    @Test public void largeText() throws Exception {
        RuntimeEnvironment.setFontScale(1.5f);
        View main = content(MainActivity.class);
        render(main, 390, 790, "large-text");
        assertVisible(main, R.string.device);
        assertVisible(main, R.string.connect);
        View offline = content(OfflineScanActivity.class);
        render(offline, 390, 790, "large-text-offline");
        assertEquals(button(offline, R.string.start).getHeight(), button(offline, R.string.end).getHeight());
    }

    @Test @Config(qualifiers = "w1024dp-h768dp-land-mdpi")
    public void tabletAndScanHighlight() throws Exception {
        View main = content(MainActivity.class);
        BarcodeOverlayView overlay = find(main, BarcodeOverlayView.class);
        render(main, 1024, 720, "tablet");
        assertVisible(main, R.string.send);
        assertTrue(overlay.getWidth() >= 500);
        overlay.showTarget(new Rect(170, 275, 420, 400));
        render(main, 1024, 720, "tablet-target");
        overlay.showTarget(null);
    }

    @Test public void textContrast() {
        assertContrast(AppColors.TEXT, AppColors.INK);
        assertContrast(AppColors.MUTED, AppColors.RAISED);
        assertContrast(AppColors.MINT, AppColors.PANEL);
        assertContrast(AppColors.INK, AppColors.MINT);
        assertContrast(AppColors.VIOLET, AppColors.VIOLET_SURFACE);
        assertContrast(AppColors.CORAL, AppColors.DANGER);
    }

    private void assertContrast(int foreground, int background) {
        assertTrue(ColorUtils.calculateContrast(foreground, background) >= 4.5);
    }

    private Rect bounds(View root, View child) {
        Rect rect = new Rect();
        child.getDrawingRect(rect);
        ((ViewGroup) root).offsetDescendantRectToMyCoords(child, rect);
        return rect;
    }

    private void assertVisible(View root, int id) {
        Rect position = bounds(root, button(root, id));
        assertTrue(root.getResources().getString(id) + " clipped at " + position,
                new Rect(0, 0, root.getWidth(), root.getHeight()).contains(position));
    }

    private View content(Class<? extends Activity> type) {
        return Robolectric.buildActivity(type).setup().get().findViewById(android.R.id.content);
    }

    private void checkDialog(View screen, int action, String name, int... labels) throws IOException {
        button(screen, action).performClick();
        Dialog dialog = ShadowDialog.getLatestDialog();
        assertTrue(dialog.isShowing());
        View root = dialog.findViewById(android.R.id.content);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        draw(root, 366, makeMeasureSpec(700, AT_MOST), name);
        for (int label : labels) assertNotNull(button(root, label));
        if (action == R.string.history && labels.length > 0) {
            ScrollView list = find(root, ScrollView.class);
            list.scrollTo(0, list.getChildAt(0).getHeight());
            assertVisible(root, R.string.clear);
        }
        button(root, R.string.close).performClick();
        assertFalse(dialog.isShowing());
    }

    private List<View> views(View root) {
        List<View> nodes = new ArrayList<>();
        nodes.add(root);
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) nodes.addAll(views(group.getChildAt(i)));
        }
        return nodes;
    }

    private <T extends View> T find(View root, Class<T> type) {
        for (View node : views(root)) if (type.isInstance(node)) return type.cast(node);
        throw new AssertionError("Missing " + type.getName());
    }

    private View button(View root, int id) {
        String label = root.getResources().getString(id);
        for (View v : views(root)) {
            if (label.equals(v.getContentDescription())
                    || (v instanceof TextView && label.contentEquals(((TextView) v).getText()))) return v;
        }
        throw new AssertionError("Missing " + label);
    }

    private void render(View root, int width, int height, String name) throws IOException {
        draw(root, width, makeMeasureSpec(height, EXACTLY), name);
        BarcodeOverlayView overlay = find(root, BarcodeOverlayView.class);
        assertTrue(name + " preview too small", overlay.getWidth() >= 240 && overlay.getHeight() >= 240);
    }

    private void draw(View root, int width, int heightSpec, String name) throws IOException {
        root.measure(makeMeasureSpec(width, EXACTLY), heightSpec);
        root.layout(0, 0, width, root.getMeasuredHeight());
        Bitmap image = Bitmap.createBitmap(width, root.getHeight(), Bitmap.Config.ARGB_8888);
        root.draw(new Canvas(image));
        File dir = new File("build/reports/design");
        assertTrue(dir.isDirectory() || dir.mkdirs());
        try (FileOutputStream out = new FileOutputStream(new File(dir, name + ".png"))) {
            assertTrue(image.compress(Bitmap.CompressFormat.PNG, 100, out));
        }
        for (View v : views(root)) {
            if (v instanceof ImageButton) assertNotNull(v.getContentDescription());
            if (v.isClickable() && v.getVisibility() == View.VISIBLE) {
                assertTrue(name + " small target " + v, v.getWidth() >= 48 && v.getHeight() >= 48);
            }
        }
    }
}
