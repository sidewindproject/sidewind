package org.schabi.newpipe.player.sleeptimer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.schabi.newpipe.player.sleeptimer.SleepTimerSchedule.FADE_MILLIS;
import static org.schabi.newpipe.player.sleeptimer.SleepTimerSchedule.FADE_STEP_MILLIS;
import static org.schabi.newpipe.player.sleeptimer.SleepTimerSchedule.MIN_VOLUME;

import org.junit.Test;

public class SleepTimerScheduleTest {

    private static final float DELTA = 0.0001f;

    @Test
    public void fullVolumeUntilTheFadeStarts() {
        assertEquals(1f, SleepTimerSchedule.volumeAt(SleepTimerSchedule.minutesToMillis(30)),
                DELTA);
        assertEquals(1f, SleepTimerSchedule.volumeAt(FADE_MILLIS), DELTA);
    }

    @Test
    public void volumeGoesDownDuringTheFade() {
        assertEquals(0.5f, SleepTimerSchedule.volumeAt(FADE_MILLIS / 2), DELTA);
        assertTrue(SleepTimerSchedule.volumeAt(FADE_MILLIS / 4)
                < SleepTimerSchedule.volumeAt(FADE_MILLIS / 2));
    }

    @Test
    public void volumeNeverReachesZero() {
        // a volume of 0 would look to the player as if the user had muted it
        assertEquals(MIN_VOLUME, SleepTimerSchedule.volumeAt(1), DELTA);
        assertEquals(MIN_VOLUME, SleepTimerSchedule.volumeAt(0), DELTA);
        assertEquals(MIN_VOLUME, SleepTimerSchedule.volumeAt(-5000), DELTA);
        assertTrue(MIN_VOLUME > 0);
    }

    @Test
    public void waitsUntilTheFadeStarts() {
        assertEquals(SleepTimerSchedule.minutesToMillis(10) - FADE_MILLIS,
                SleepTimerSchedule.nextCheckDelay(SleepTimerSchedule.minutesToMillis(10)));
    }

    @Test
    public void stepsThroughTheFadeWithoutOvershooting() {
        assertEquals(FADE_STEP_MILLIS, SleepTimerSchedule.nextCheckDelay(FADE_MILLIS));
        assertEquals(FADE_STEP_MILLIS, SleepTimerSchedule.nextCheckDelay(FADE_STEP_MILLIS + 1));
        assertEquals(100, SleepTimerSchedule.nextCheckDelay(100));
        assertEquals(1, SleepTimerSchedule.nextCheckDelay(1));
    }

    @Test
    public void minutesLeftRoundUp() {
        assertEquals(30, SleepTimerSchedule.minutesLeft(SleepTimerSchedule.minutesToMillis(30)));
        assertEquals(30, SleepTimerSchedule.minutesLeft(
                SleepTimerSchedule.minutesToMillis(29) + 1));
        assertEquals(1, SleepTimerSchedule.minutesLeft(1));
        assertEquals(1, SleepTimerSchedule.minutesLeft(0));
    }

    @Test
    public void durationsAreInOrder() {
        final int[] durations = SleepTimerSchedule.DURATIONS_MINUTES;
        for (int i = 1; i < durations.length; i++) {
            assertTrue(durations[i - 1] < durations[i]);
        }
    }
}
