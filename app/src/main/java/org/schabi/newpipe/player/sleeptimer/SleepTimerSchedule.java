package org.schabi.newpipe.player.sleeptimer;

/**
 * The sleep timer's timing, without Android types so it can be unit tested on the JVM.
 * Times are in milliseconds.
 */
public final class SleepTimerSchedule {
    /** The lengths offered in the sleep timer dialog, in minutes. */
    static final int[] DURATIONS_MINUTES = {10, 15, 30, 45, 60, 90, 120};
    /** How long before the timer ends the volume starts going down, so playback stops gently. */
    static final long FADE_MILLIS = 30_000;
    /** How often the volume is lowered while fading. */
    static final long FADE_STEP_MILLIS = 250;
    /** The lowest volume while fading. Never 0, because a volume of 0 is how the player mutes. */
    static final float MIN_VOLUME = 0.05f;

    private static final long MINUTE_MILLIS = 60_000;

    private SleepTimerSchedule() {
    }

    static long minutesToMillis(final int minutes) {
        return minutes * MINUTE_MILLIS;
    }

    /**
     * @param remainingMs how long until the timer ends
     * @return the volume to play at, from {@link #MIN_VOLUME} to 1
     */
    static float volumeAt(final long remainingMs) {
        if (remainingMs >= FADE_MILLIS) {
            return 1f;
        }
        return Math.max(MIN_VOLUME, (float) remainingMs / FADE_MILLIS);
    }

    /**
     * @param remainingMs how long until the timer ends, more than 0
     * @return how long to wait before looking at the timer again: until the fade starts, then
     * a short step at a time so the volume goes down smoothly, and never past the end
     */
    static long nextCheckDelay(final long remainingMs) {
        if (remainingMs > FADE_MILLIS) {
            return remainingMs - FADE_MILLIS;
        }
        return Math.max(1, Math.min(FADE_STEP_MILLIS, remainingMs));
    }

    /**
     * @param remainingMs how long until the timer ends
     * @return the whole minutes left, rounded up, and at least 1 so "0 minutes" is never shown
     */
    static int minutesLeft(final long remainingMs) {
        return (int) Math.max(1, (remainingMs + MINUTE_MILLIS - 1) / MINUTE_MILLIS);
    }
}
