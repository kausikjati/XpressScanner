package com.xpressscanner.viewmodel;

import androidx.lifecycle.ViewModel;

import java.util.concurrent.ConcurrentLinkedQueue;

public class ScannerViewModel extends ViewModel {
    private static final long DUPLICATE_SCAN_WINDOW_MS = 1800;
    private static final int MAX_PENDING_CAMERA_SCANS = 8;

    private final ConcurrentLinkedQueue<String> scanQueue = new ConcurrentLinkedQueue<>();
    private boolean autoScanMode = true;
    private volatile String currentValue;
    private long nextScanWarning;
    private String lastSent = "";
    private long lastSentAt = 0L;

    public boolean toggleAutoScanMode() {
        autoScanMode = !autoScanMode;
        return autoScanMode;
    }

    public boolean isAutoScanMode() {
        return autoScanMode;
    }

    public boolean isDuplicateScan(String value, long now) {
        // A long QR payload can take longer to type than the duplicate window.
        return value.equals(currentValue) || scanQueue.contains(value)
                || (value.equals(lastSent) && now - lastSentAt < DUPLICATE_SCAN_WINDOW_MS);
    }

    public boolean shouldReportScanWarning(long now) {
        if (now < nextScanWarning) return false;
        nextScanWarning = now + DUPLICATE_SCAN_WINDOW_MS;
        return true;
    }

    public boolean queueCameraScan(String value, long now) {
        if (scanQueue.size() >= MAX_PENDING_CAMERA_SCANS) return false;
        lastSent = value;
        lastSentAt = now;
        enqueueScan(value);
        return true;
    }

    public void clearPendingScans() {
        scanQueue.clear();
        lastSent = "";
    }

    public void startTyping(String value) {
        currentValue = value;
    }

    public void finishTyping() {
        currentValue = null;
    }

    public void enqueueScan(String value) {
        scanQueue.add(value);
    }

    public boolean hasPendingScans() {
        return !scanQueue.isEmpty();
    }

    public String pollScan() {
        return scanQueue.poll();
    }

    public boolean isTyping() {
        return currentValue != null;
    }
}
