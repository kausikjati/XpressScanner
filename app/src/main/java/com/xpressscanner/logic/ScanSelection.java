package com.xpressscanner.logic;

import com.google.mlkit.vision.barcode.common.Barcode;

/** Picks one visible code per frame, independent of ML Kit's detection order. */
public final class ScanSelection {
    private String previousValue;
    private int previousFormat;

    private String value;
    private int format;
    private double distance;
    private int index;
    private int visibleCount;

    public void beginFrame() {
        value = null;
        index = -1;
        distance = Double.POSITIVE_INFINITY;
        visibleCount = 0;
    }

    public void consider(int candidate, String raw, int type, float x, float y, int width, int height) {
        if (raw == null || raw.trim().isEmpty() || x < 0 || x >= width || y < 0 || y >= height) {
            return;
        }
        visibleCount++;
        double dx = x - width / 2.0;
        double dy = y - height / 2.0;
        double score = Math.hypot(dx, dy);
        // Hand shake near the midpoint between two labels shouldn't alternate the winner.
        if (type == previousFormat && raw.equals(previousValue)) {
            score -= Math.min(width, height) * 0.05;
        }
        if (index < 0 || score < distance || (score == distance && raw.compareTo(value) < 0)) {
            distance = score;
            index = candidate;
            value = raw;
            format = type;
        }
    }

    public int confirmedIndex() {
        // These linear formats don't require a checksum. Also confirm crowded frames
        // to avoid sending a neighboring label during a brief change in framing.
        boolean checkAgain = visibleCount > 1 || format == Barcode.FORMAT_CODE_39
                || format == Barcode.FORMAT_ITF || format == Barcode.FORMAT_CODABAR;
        boolean matches = value != null && value.equals(previousValue) && format == previousFormat;
        previousValue = value;
        previousFormat = format;
        return checkAgain && !matches ? -1 : index;
    }

    public void reset() {
        previousValue = null;
        beginFrame();
    }
}
