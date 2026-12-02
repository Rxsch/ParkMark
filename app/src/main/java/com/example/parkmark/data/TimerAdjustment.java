package com.example.parkmark.data;

// Use the same limits in the form and again against the latest persisted deadline.
public final class TimerAdjustment {
    public enum Mode { SET_TOTAL, ADD, REMOVE }
    public static final int MAX_MINUTES = 24 * 60;
    public static final long MINUTE = 60_000L;

    private TimerAdjustment() { }

    // Apply one timer action and enforce the remaining-time limits.
    public static long expiration(long now, long currentExpiry, Mode mode, int minutes) {
        if (minutes < 1 || minutes > MAX_MINUTES)
            throw new IllegalArgumentException("Enter 1–1440 minutes (up to 24 hours).");
        long remaining = Math.max(0, currentExpiry - now);
        long amount = minutes * MINUTE;
        if (mode == Mode.REMOVE && amount > remaining)
            throw new IllegalArgumentException("You cannot remove more time than is left. Use Cancel timer to end it now.");
        long result = mode == Mode.SET_TOTAL ? amount
                : mode == Mode.ADD ? remaining + amount : remaining - amount;
        if (result > MAX_MINUTES * MINUTE)
            throw new IllegalArgumentException("The remaining timer cannot exceed 24 hours.");
        return now + result;
    }

    // Check the reminder offset against the new deadline.
    public static long reminder(long now, long expiry, int minutes, boolean enabled) {
        if (minutes < 0 || minutes > MAX_MINUTES)
            throw new IllegalArgumentException("Enter 0–1440 reminder minutes (0 = at expiry).");
        // Removing exactly the remaining duration ends the timer immediately.
        if (expiry == now) return expiry;
        long reminder = expiry - minutes * MINUTE;
        if (enabled && reminder <= now)
            throw new IllegalArgumentException("Choose a reminder shorter than the time remaining (0 = at expiry).");
        return reminder;
    }
}
