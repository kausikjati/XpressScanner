package com.xpressscanner;

import static com.xpressscanner.ui.AppColors.*;

import android.Manifest;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.ComponentActivity;
import androidx.core.widget.NestedScrollView;
import androidx.annotation.NonNull;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import com.xpressscanner.logic.OfflineCsvStore;
import com.xpressscanner.ui.ScannerLayout;
import com.xpressscanner.ui.ScannerUi;

import java.io.IOException;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class OfflineScanActivity extends ComponentActivity {
    private static final int CAMERA_PERMISSION_REQUEST = 201;
    private static final int CREATE_CSV_FILE_REQUEST = 202;
    private static final long DUPLICATE_SCAN_WINDOW_MS = 1800;

    private final ArrayList<OfflineCsvStore.ScanRow> pendingRows = new ArrayList<>();
    private final SimpleDateFormat displayFormat = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US);

    private OfflineCsvStore csvStore;
    private ScannerCamera camera;

    private LinearLayout pendingList;
    private View emptySession;

    // UI Styling Elements
    private ScannerUi ui;
    private ScannerLayout screen;
    private Button startButton;
    private Button endButton;

    // Scanning Features
    private boolean isAutoScanMode = true;

    private ToneGenerator toneGenerator;
    private String lastScan = "";
    private long lastScanAt = 0L;
    private OfflineCsvStore.CsvFile csvFileToSave;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        csvStore = new OfflineCsvStore(this);
        toneGenerator = new ToneGenerator(AudioManager.STREAM_MUSIC, 100);

        buildLayout();

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.CAMERA}, CAMERA_PERMISSION_REQUEST);
        }
    }

    private void buildLayout() {
        ui = new ScannerUi(this);
        screen = new ScannerLayout(this, ui);
        ImageButton back = ui.iconButton(R.drawable.ic_back, R.string.back, TEXT, PANEL);
        back.setOnClickListener(v -> finish());
        screen.header.addView(back, dp(48), dp(48));
        ui.gap(screen.header, 10);
        screen.title(R.string.offline_title);
        Button files = ui.button(R.string.files, R.drawable.ic_files, VIOLET, VIOLET_SURFACE);
        files.setOnClickListener(v -> showCsvListDialog());
        screen.header.addView(files);

        screen.showStatus(getString(R.string.ready_offline), MUTED);
        screen.status.setBackground(ui.shape(PANEL, LINE, 16));
        ui.pad(screen.status, 16, 14);
        screen.above.addView(screen.status);
        camera = new ScannerCamera(this, screen.preview, screen.overlay, this::collectScan,
                () -> updateStatusUI("Camera init failed.", CORAL));
        camera.setEnabled(false);
        screen.mode.setOnClickListener(v -> {
            isAutoScanMode = !isAutoScanMode;
            camera.setAutoScan(isAutoScanMode);
            screen.showMode(isAutoScanMode);
        });
        screen.flash.setOnClickListener(v -> {
            if (!camera.toggleTorch()) toast("Flash not supported.");
        });
        camera.observeTorch(screen::showFlash);

        startButton = ui.button(R.string.start, R.drawable.ic_play, INK, MINT);
        startButton.setOnClickListener(v -> startOfflineSession());
        endButton = ui.button(R.string.end, R.drawable.ic_check, TEXT, RAISED);
        endButton.setOnClickListener(v -> endOfflineSession());
        screen.below.addView(ui.actions(startButton, endButton), ui.line(0));

        screen.below.addView(ui.caption(R.string.session), ui.line(screen.spacing));
        FrameLayout session = new FrameLayout(this);
        session.setBackground(ui.shape(PANEL, LINE, 18));
        emptySession = ui.empty(R.drawable.ic_barcode, R.string.empty_session);
        session.addView(emptySession, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        NestedScrollView scroll = new NestedScrollView(this);
        pendingList = ui.column();
        scroll.addView(pendingList);
        session.addView(scroll);
        LinearLayout.LayoutParams sessionSize = ui.line(8);
        sessionSize.height = dp(120);
        screen.below.addView(session, sessionSize);

        showSession(false);
        screen.install();
    }

    private void updateStatusUI(String message, int color) {
        runOnUiThread(() -> screen.showStatus(message, color));
    }

    private void showSession(boolean running) {
        screen.showIdle(!running);
        startButton.setEnabled(!running);
        endButton.setEnabled(running);
        ui.style(startButton, R.string.start, R.drawable.ic_play, running ? MUTED : INK, running ? RAISED : MINT);
        ui.style(endButton, R.string.end, R.drawable.ic_check, running ? INK : MUTED, running ? MINT : RAISED);
    }

    private void startOfflineSession() {
        pendingRows.clear();
        pendingList.removeAllViews();
        camera.setEnabled(true);
        lastScan = "";
        lastScanAt = 0L;
        emptySession.setVisibility(View.VISIBLE);
        showSession(true);
        updateStatusUI("Scanning offline...", MINT);
    }

    private void endOfflineSession() {
        camera.setEnabled(false);
        showSession(false);
        if (pendingRows.isEmpty()) {
            updateStatusUI("No scans collected.", MUTED);
            return;
        }
        try {
            OfflineCsvStore.CsvFile csvFile = csvStore.createCsv(new ArrayList<>(pendingRows));
            pendingRows.clear();
            pendingList.removeAllViews();
            emptySession.setVisibility(View.VISIBLE);
            updateStatusUI("Saved " + csvFile.name, MUTED);
        } catch (IOException e) {
            updateStatusUI("Could not save CSV file.", CORAL);
        }
    }

    // --- CSV DIALOG SYSTEM ---
    private void showCsvListDialog() {
        ScannerUi.Sheet sheet = ui.new Sheet(R.string.csv_title);
        List<OfflineCsvStore.CsvFile> files = csvStore.listCsvFiles();
        if (files.isEmpty()) {
            sheet.body.addView(ui.empty(R.drawable.ic_files, R.string.no_csv));
        }
        for (OfflineCsvStore.CsvFile file : files) {
            sheet.body.addView(csvFileRow(file), ui.line(8));
        }
        sheet.show();
        camera.setDialogOpen(true);
        sheet.dialog.setOnDismissListener(d -> camera.setDialogOpen(false));
    }

    private LinearLayout csvFileRow(OfflineCsvStore.CsvFile file) {
        LinearLayout card = ui.card();
        card.addView(ui.text(file.name, 15, TEXT, true));
        LinearLayout actions = ui.row();
        Button save = ui.button(R.string.save, R.drawable.ic_download, VIOLET, VIOLET_SURFACE);
        save.setOnClickListener(v -> saveCsv(file));
        actions.addView(save, ui.grow());
        ui.gap(actions, 8);
        ImageButton share = ui.iconButton(R.drawable.ic_share, R.string.share, TEXT, RAISED);
        share.setOnClickListener(v -> shareCsv(file));
        actions.addView(share, dp(48), dp(48));
        ui.gap(actions, 8);
        ImageButton delete = ui.iconButton(R.drawable.ic_delete, R.string.delete, CORAL, DANGER);
        delete.setOnClickListener(v -> deleteCsvPrompt(file));
        actions.addView(delete, dp(48), dp(48));
        card.addView(actions, ui.line(12));
        return card;
    }

    private void deleteCsvPrompt(OfflineCsvStore.CsvFile file) {
        AlertDialog dialog = new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("Delete CSV")
                .setMessage("Are you sure you want to permanently delete\n\n" + file.name + "?")
                .setPositiveButton("Delete", (d, which) -> {
                    try {
                        csvStore.deleteCsv(file);
                        toast("Deleted " + file.name);

                        // Close the current dialog and reopen it to refresh the list
                        d.dismiss();
                        finish();
                        startActivity(getIntent());

                    } catch (Exception e) {
                        toast("Failed to delete file.");
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();

        // Apply dark theme styling to the dialog box
        dialog.getWindow().setBackgroundDrawable(ui.shape(PANEL, LINE, 24));
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(CORAL);
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setTextColor(MUTED);
    }

    private void toast(String message) {
        runOnUiThread(() -> Toast.makeText(this, message, Toast.LENGTH_SHORT).show());
    }

    private void collectScan(String value) {
        long now = SystemClock.elapsedRealtime();
        if (value.equals(lastScan) && now - lastScanAt < DUPLICATE_SCAN_WINDOW_MS) return;
        lastScan = value;
        lastScanAt = now;

        // Play the success beep sound
        triggerSuccessBeep();

        OfflineCsvStore.ScanRow row = new OfflineCsvStore.ScanRow(value, System.currentTimeMillis());
        pendingRows.add(row);
        runOnUiThread(() -> {
            updateStatusUI("Collected " + pendingRows.size() + " scans.", MINT);
            addScanRow(row);
        });
    }

    private void addScanRow(OfflineCsvStore.ScanRow row) {
        emptySession.setVisibility(View.GONE);
        LinearLayout item = ui.column();
        ui.pad(item, 16, 10);
        TextView value = ui.text(row.awbNumber, 16, TEXT, true);
        value.setTypeface(Typeface.MONOSPACE);
        item.addView(value);
        item.addView(ui.text(displayFormat.format(new Date(row.timestampMillis)), 12, MUTED, false), ui.line(2));
        pendingList.addView(item, 0);
    }

    private void saveCsv(OfflineCsvStore.CsvFile file) {
        csvFileToSave = file;
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("text/csv");
        intent.putExtra(Intent.EXTRA_TITLE, file.name);
        startActivityForResult(intent, CREATE_CSV_FILE_REQUEST);
    }

    private void shareCsv(OfflineCsvStore.CsvFile file) {
        Uri uri = csvStore.getShareUri(file);
        Intent intent = new Intent(Intent.ACTION_SEND);
        intent.setType("text/csv");
        intent.putExtra(Intent.EXTRA_STREAM, uri);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(Intent.createChooser(intent, "Share offline CSV"));
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == CREATE_CSV_FILE_REQUEST && resultCode == RESULT_OK && data != null && data.getData() != null && csvFileToSave != null) {
            try (OutputStream outputStream = getContentResolver().openOutputStream(data.getData())) {
                if (outputStream != null) {
                    csvStore.copyTo(csvFileToSave, outputStream);
                    Toast.makeText(this, "CSV saved.", Toast.LENGTH_SHORT).show();
                }
            } catch (IOException e) {
                Toast.makeText(this, "Could not save CSV.", Toast.LENGTH_SHORT).show();
            }
        }
        csvFileToSave = null;
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == CAMERA_PERMISSION_REQUEST && grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            camera.startIfReady();
        } else {
            updateStatusUI("Camera permission denied.", CORAL);
        }
    }

    private int dp(int value) {
        return ui.dp(value);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (toneGenerator != null) toneGenerator.release();
    }

    private void triggerSuccessBeep() {
        try { if (toneGenerator != null) toneGenerator.startTone(ToneGenerator.TONE_PROP_BEEP, 150); } catch (Exception ignored) {}
    }

    private void triggerConnectBeep() {
        try { if (toneGenerator != null) toneGenerator.startTone(ToneGenerator.TONE_PROP_PROMPT, 200); } catch (Exception ignored) {}
    }
}
