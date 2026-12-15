package com.xpressscanner.viewmodel;

import static org.junit.Assert.*;

import org.junit.Test;

public class ScannerViewModelTest {
    private final ScannerViewModel model = new ScannerViewModel();

    @Test public void distinctScansQueueInOrderDuringLongTransmission() {
        model.queueCameraScan("long QR", 0);
        model.startTyping(model.pollScan());
        assertFalse(model.isDuplicateScan("A", 10));
        model.queueCameraScan("A", 10);
        assertFalse(model.isDuplicateScan("B", 20));
        model.queueCameraScan("B", 20);
        assertTrue(model.isDuplicateScan("long QR", 3000));
        assertTrue(model.isDuplicateScan("A", 3000));
        model.finishTyping();
        assertEquals("A", model.pollScan());
        assertEquals("B", model.pollScan());
        assertFalse(model.hasPendingScans());
    }

    @Test public void duplicateWindowAppliesOnlyAfterQueueing() {
        assertFalse(model.isDuplicateScan("A", 100));
        assertTrue(model.shouldReportScanWarning(100));
        assertFalse(model.shouldReportScanWarning(101));
        assertFalse(model.isDuplicateScan("A", 101));
        model.queueCameraScan("A", 101);
        assertEquals("A", model.pollScan());
        assertTrue(model.isDuplicateScan("A", 1900));
        assertFalse(model.isDuplicateScan("A", 1901));
    }

    @Test public void queueLimitDoesNotSuppressRetryWhenSpaceOpens() {
        for (int i = 0; i < 8; i++) model.queueCameraScan("scan" + i, i);
        assertFalse(model.queueCameraScan("next", 20));
        model.pollScan();
        assertFalse(model.isDuplicateScan("next", 21));
        assertTrue(model.queueCameraScan("next", 21));
    }

    @Test public void disconnectedHostCannotLeaveQueuedValuesForAnotherHost() {
        model.queueCameraScan("A", 0);
        model.queueCameraScan("B", 10);
        model.clearPendingScans();
        assertFalse(model.hasPendingScans());
        assertFalse(model.isDuplicateScan("B", 20));
    }
}
