package com.xpressscanner;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.pm.PackageManager;
import android.graphics.Rect;
import android.util.Log;
import android.view.MotionEvent;

import androidx.activity.ComponentActivity;
import androidx.annotation.NonNull;
import androidx.camera.core.CameraControl;
import androidx.camera.core.CameraInfo;
import androidx.camera.core.FocusMeteringAction;
import androidx.camera.core.ImageAnalysis;
import androidx.camera.core.MeteringPoint;
import androidx.camera.core.TorchState;
import androidx.camera.core.ZoomState;
import androidx.camera.mlkit.vision.MlKitAnalyzer;
import androidx.camera.view.CameraController;
import androidx.camera.view.LifecycleCameraController;
import androidx.camera.view.PreviewView;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.lifecycle.LifecycleOwner;

import com.google.common.util.concurrent.ListenableFuture;
import com.google.mlkit.vision.barcode.BarcodeScanner;
import com.google.mlkit.vision.barcode.BarcodeScannerOptions;
import com.google.mlkit.vision.barcode.BarcodeScanning;
import com.google.mlkit.vision.barcode.ZoomSuggestionOptions;
import com.google.mlkit.vision.barcode.common.Barcode;
import com.xpressscanner.logic.ScanSelection;
import com.xpressscanner.ui.BarcodeOverlayView;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/** Shared camera for Bluetooth and offline scanning. UI and session state live on the main thread. */
final class ScannerCamera implements DefaultLifecycleObserver {
    private static final float MAX_AUTO_ZOOM = 3f;
    private final ComponentActivity activity;
    private final PreviewView preview;
    private final BarcodeOverlayView overlay;
    private final Consumer<String> onScan;
    private final Runnable onError;
    private final LifecycleCameraController controller;
    private final ScanSelection selection = new ScanSelection();
    private final Executor main;
    private BarcodeScanner scanner;
    private boolean initialized;
    private boolean resumed;
    private boolean dialogOpen;
    private boolean manualZoom;
    private boolean held;
    private boolean autoScan = true;
    private boolean enabled = true;

    @SuppressLint("ClickableViewAccessibility")
    ScannerCamera(ComponentActivity activity, PreviewView preview, BarcodeOverlayView overlay,
                  Consumer<String> onScan, Runnable onError) {
        this.activity = activity;
        this.preview = preview;
        this.overlay = overlay;
        this.onScan = onScan;
        this.onError = onError;
        main = ContextCompat.getMainExecutor(activity);
        controller = new LifecycleCameraController(activity);
        controller.setEnabledUseCases(CameraController.IMAGE_ANALYSIS);
        controller.setImageAnalysisBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST);
        // Focus on press, including long presses in hold mode. PreviewView still handles pinch zoom.
        controller.setTapToFocusEnabled(false);
        preview.setClickable(true);
        preview.setOnTouchListener((view, event) -> {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    held = true;
                    focus(event.getX(), event.getY());
                    break;
                case MotionEvent.ACTION_POINTER_DOWN:
                    manualZoom = true;
                    held = false;
                    clearTarget();
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    held = false;
                    if (!autoScan) clearTarget();
                    break;
            }
            return false;
        });
        activity.getLifecycle().addObserver(this);
        ListenableFuture<Void> ready = controller.getInitializationFuture();
        ready.addListener(() -> {
            if (activity.isDestroyed()) return;
            try {
                ready.get();
                initialized = true;
                startIfReady();
            } catch (Exception error) {
                Log.e("ScannerCamera", "Camera initialization failed", error);
                onError.run();
            }
        }, main);
    }

    @Override
    public void onResume(@NonNull LifecycleOwner owner) {
        resumed = true;
        startIfReady();
    }

    @Override
    public void onPause(@NonNull LifecycleOwner owner) {
        resumed = false;
        stop();
    }

    void setDialogOpen(boolean open) {
        dialogOpen = open;
        if (open) stop();
        else startIfReady();
    }

    void setEnabled(boolean enabled) {
        this.enabled = enabled;
        clearTarget();
    }

    void setAutoScan(boolean autoScan) {
        this.autoScan = autoScan;
        clearTarget();
    }

    void startIfReady() {
        if (!initialized || !resumed || dialogOpen || scanner != null
                || ContextCompat.checkSelfPermission(activity, Manifest.permission.CAMERA)
                != PackageManager.PERMISSION_GRANTED) return;

        try {
            // Keep all bundled formats available, including ITF shipping labels and Data Matrix.
            BarcodeScannerOptions options = new BarcodeScannerOptions.Builder()
                    .setZoomSuggestionOptions(new ZoomSuggestionOptions.Builder(this::suggestZoom)
                            .setMaxSupportedZoomRatio(MAX_AUTO_ZOOM).build())
                    .build();
            BarcodeScanner session = BarcodeScanning.getClient(options);
            scanner = session;
            // MlKitAnalyzer requests 1280x720 for barcodes, releases each frame on completion
            // (including errors), and maps detections into the visible preview's coordinates.
            Executor worker = ForkJoinPool.commonPool();
            controller.setImageAnalysisAnalyzer(worker, new MlKitAnalyzer(
                    Collections.singletonList(session), ImageAnalysis.COORDINATE_SYSTEM_VIEW_REFERENCED,
                    worker, result -> main.execute(() -> {
                        if (scanner == session) showResult(result.getValue(session));
                    })));
            controller.bindToLifecycle(activity);
            preview.setController(controller);
        } catch (RuntimeException error) {
            stop();
            Log.e("ScannerCamera", "Could not start scanner", error);
            onError.run();
        }
    }

    private void stop() {
        held = false;
        manualZoom = false;
        clearTarget();
        if (scanner == null) return;
        // Detach only this preview's use cases, leaving other activities' cameras alone.
        preview.setController(null);
        controller.clearImageAnalysisAnalyzer();
        scanner.close();
        scanner = null;
    }

    private void focus(float x, float y) {
        CameraControl control = controller.getCameraControl();
        if (control == null) return;
        MeteringPoint point = preview.getMeteringPointFactory().createPoint(x, y);
        control.startFocusAndMetering(new FocusMeteringAction.Builder(point,
                FocusMeteringAction.FLAG_AF | FocusMeteringAction.FLAG_AE)
                .setAutoCancelDuration(2, TimeUnit.SECONDS).build());
    }

    private boolean canScan() {
        return scanner != null && enabled && (autoScan || held) && preview.hasWindowFocus();
    }

    private boolean suggestZoom(float ratio) {
        if (!canScan() || manualZoom) return false;
        ZoomState zoom = controller.getZoomState().getValue();
        if (zoom == null) return false;
        float limit = Math.min(MAX_AUTO_ZOOM, zoom.getMaxZoomRatio());
        controller.setZoomRatio(Math.max(zoom.getMinZoomRatio(), Math.min(ratio, limit)));
        return true;
    }

    boolean toggleTorch() {
        CameraInfo info = controller.getCameraInfo();
        if (info == null || !info.hasFlashUnit()) return false;
        controller.enableTorch(!Integer.valueOf(TorchState.ON).equals(controller.getTorchState().getValue()));
        return true;
    }

    void observeTorch(Consumer<Boolean> listener) {
        controller.getTorchState().observe(activity, state -> listener.accept(state == TorchState.ON));
    }

    private void clearTarget() {
        selection.reset();
        overlay.showTarget(null);
    }

    private void showResult(List<Barcode> codes) {
        if (!canScan() || codes == null || codes.isEmpty()) {
            clearTarget();
            return;
        }
        selection.beginFrame();
        int width = preview.getWidth();
        int height = preview.getHeight();
        for (int i = 0; i < codes.size(); i++) {
            Barcode code = codes.get(i);
            Rect box = code.getBoundingBox();
            if (box == null || box.isEmpty()) {
                // A lone decoded value is still useful if the detector omitted geometry.
                if (codes.size() == 1) {
                    selection.consider(i, code.getRawValue(), code.getFormat(),
                            width / 2f, height / 2f, width, height);
                }
                continue;
            }
            selection.consider(i, code.getRawValue(), code.getFormat(),
                    box.exactCenterX(), box.exactCenterY(), width, height);
        }
        int index = selection.confirmedIndex();
        Barcode target = index < 0 ? null : codes.get(index);
        overlay.showTarget(target == null ? null : target.getBoundingBox());
        if (target != null) onScan.accept(target.getRawValue().trim());
    }
}
