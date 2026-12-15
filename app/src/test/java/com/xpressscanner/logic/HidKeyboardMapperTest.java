package com.xpressscanner.logic;

import static org.junit.Assert.*;

import java.util.HashSet;
import java.util.Set;
import org.junit.Test;

public class HidKeyboardMapperTest {
    @Test public void urlPunctuationUsesUsKeyboardReports() {
        assertKey(':', 2, 51);
        assertKey('/', 0, 56);
        assertKey('?', 2, 56);
        assertKey('=', 0, 46);
        assertKey('&', 2, 36);
        assertKey('%', 2, 34);
        assertKey('#', 2, 32);
        assertKey('_', 2, 45);
        assertKey('\n', 0, 40);
    }

    @Test public void everyPrintableAsciiCharacterHasADistinctKey() {
        Set<Integer> seen = new HashSet<>();
        for (char c = ' '; c <= '~'; c++) {
            byte[] report = HidKeyboardMapper.charToHidReport(c);
            assertTrue("Missing " + c, report[2] > 0);
            assertTrue("Duplicate " + c, seen.add(report[0] * 256 + report[2]));
        }
    }

    private void assertKey(char c, int modifier, int key) {
        assertArrayEquals(new byte[]{(byte) modifier, 0, (byte) key, 0, 0, 0, 0, 0},
                HidKeyboardMapper.charToHidReport(c));
    }
}
