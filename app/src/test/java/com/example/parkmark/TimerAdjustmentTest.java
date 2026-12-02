package com.example.parkmark;

import com.example.parkmark.data.TimerAdjustment;
import org.junit.Test;
import static com.example.parkmark.data.TimerAdjustment.Mode.*;
import static org.junit.Assert.*;

public class TimerAdjustmentTest {
    private static final long NOW = 1_800_000_000_000L;
    private static final long MINUTE = 60_000L;

    @Test public void eachModeChangesOnlyItsRequestedAmount() {
        long expiry = NOW + 60 * MINUTE;
        assertEquals(NOW + 30 * MINUTE, TimerAdjustment.expiration(NOW, expiry, SET_TOTAL, 30));
        assertEquals(NOW + 90 * MINUTE, TimerAdjustment.expiration(NOW, expiry, ADD, 30));
        assertEquals(NOW + 30 * MINUTE, TimerAdjustment.expiration(NOW, expiry, REMOVE, 30));
    }

    @Test public void limitAppliesToResultNotJustAmountAdded() {
        assertEquals(NOW + 1440 * MINUTE, TimerAdjustment.expiration(NOW, 0, SET_TOTAL, 1440));
        assertEquals(NOW + 1440 * MINUTE, TimerAdjustment.expiration(NOW, NOW + 1410 * MINUTE, ADD, 30));
        assertThrows(IllegalArgumentException.class, () -> TimerAdjustment.expiration(NOW, NOW + 1411 * MINUTE, ADD, 30));
        assertThrows(IllegalArgumentException.class, () -> TimerAdjustment.expiration(NOW, 0, SET_TOTAL, 1441));
        assertThrows(IllegalArgumentException.class, () -> TimerAdjustment.expiration(NOW, 0, SET_TOTAL, 0));
    }

    @Test public void removalCannotRoundUpOrUseAnExpiredTimer() {
        assertEquals(NOW, TimerAdjustment.expiration(NOW, NOW + 30 * MINUTE, REMOVE, 30));
        assertThrows(IllegalArgumentException.class, () -> TimerAdjustment.expiration(NOW, NOW + 30 * MINUTE - 1, REMOVE, 30));
        assertThrows(IllegalArgumentException.class, () -> TimerAdjustment.expiration(NOW, NOW - 1, REMOVE, 1));
        assertThrows(IllegalArgumentException.class, () -> TimerAdjustment.expiration(NOW, 0, REMOVE, 1));
    }

    @Test public void recheckingLaterRejectsRemovalThatNoLongerFits() {
        long expiry = NOW + 30 * MINUTE;
        TimerAdjustment.expiration(NOW, expiry, REMOVE, 30);
        assertThrows(IllegalArgumentException.class, () -> TimerAdjustment.expiration(NOW + 1, expiry, REMOVE, 30));
    }

    @Test public void expiredTimerCanRestartAndLegacyLongTimerCanBeReplaced() {
        assertEquals(NOW + 30 * MINUTE, TimerAdjustment.expiration(NOW, NOW - 60 * MINUTE, ADD, 30));
        assertEquals(NOW + 30 * MINUTE, TimerAdjustment.expiration(NOW, NOW + 7 * 1440 * MINUTE, SET_TOTAL, 30));
        assertThrows(IllegalArgumentException.class, () -> TimerAdjustment.expiration(NOW, NOW + 7 * 1440 * MINUTE, REMOVE, 30));
    }

    @Test public void reminderUsesNewDeadlineAndChecksTimeOnlyWhenEnabled() {
        long expiry = NOW + 30 * MINUTE;
        assertEquals(NOW + 20 * MINUTE, TimerAdjustment.reminder(NOW, expiry, 10, true));
        assertEquals(expiry, TimerAdjustment.reminder(NOW, expiry, 0, true));
        assertThrows(IllegalArgumentException.class, () -> TimerAdjustment.reminder(NOW, expiry, 30, true));
        assertThrows(IllegalArgumentException.class, () -> TimerAdjustment.reminder(NOW, expiry, 31, true));
        assertEquals(NOW - MINUTE, TimerAdjustment.reminder(NOW, expiry, 31, false));
        assertEquals(NOW, TimerAdjustment.reminder(NOW, NOW, 10, true));
        assertThrows(IllegalArgumentException.class, () -> TimerAdjustment.reminder(NOW, expiry, -1, false));
    }
}
