/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package org.schabi.newpipe.player.sleeptimer

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.internal.runner.junit4.statement.UiThreadStatement
import com.google.android.exoplayer2.ExoPlayer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Nothing is played: the timer only looks at whether the player is set to play. */
@RunWith(AndroidJUnit4::class)
class SleepTimerTest {
    private var now = 1_000_000L
    private var changes = 0
    private lateinit var exoPlayer: ExoPlayer
    private lateinit var timer: SleepTimer

    @Before
    fun setUp() = onUiThread {
        exoPlayer = newExoPlayer()
        timer = SleepTimer({ exoPlayer }, { exoPlayer.pause() }, { now })
        timer.attach(exoPlayer)
        timer.addListener { changes++ }
    }

    @After
    fun tearDown() = onUiThread {
        timer.cancel()
        exoPlayer.release()
    }

    @Test
    fun pausesWhenTheTimeIsUp() = onUiThread {
        exoPlayer.playWhenReady = true
        timer.start(10)
        assertEquals(1, changes)

        now += minutes(10)
        timer.check()
        assertFalse(exoPlayer.playWhenReady)
        assertFalse(timer.isActive)
        assertEquals(1f, exoPlayer.volume, DELTA)
        assertEquals(2, changes)
    }

    @Test
    fun theVolumeGoesDownAtTheEnd() = onUiThread {
        exoPlayer.playWhenReady = true
        timer.start(10)
        now += minutes(10) - SleepTimerSchedule.FADE_MILLIS / 2
        timer.check()
        assertTrue(exoPlayer.playWhenReady)
        assertEquals(0.5f, exoPlayer.volume, DELTA)
    }

    @Test
    fun goesOnAfterAShortPause() = onUiThread {
        exoPlayer.playWhenReady = true
        timer.start(10)
        exoPlayer.playWhenReady = false
        now += minutes(4)
        exoPlayer.playWhenReady = true
        assertTrue(timer.isActive)
        assertEquals(6, timer.minutesLeft)
    }

    @Test
    fun aTimeThatRanOutDuringAPauseDoesNotStopPlaybackAgain() = onUiThread {
        exoPlayer.playWhenReady = true
        timer.start(10)
        exoPlayer.playWhenReady = false
        now += minutes(8 * 60)
        exoPlayer.playWhenReady = true
        assertTrue(exoPlayer.playWhenReady)
        assertFalse(timer.isActive)
        assertEquals(2, changes)
    }

    @Test
    fun aTimeThatRanOutDuringAPauseDoesNotStopANewQueue() = onUiThread {
        timer.start(10)
        now += minutes(8 * 60)
        exoPlayer.release()
        exoPlayer = newExoPlayer()
        exoPlayer.playWhenReady = true
        timer.attach(exoPlayer)
        assertTrue(exoPlayer.playWhenReady)
        assertFalse(timer.isActive)
    }

    private fun newExoPlayer() = ExoPlayer.Builder(ApplicationProvider.getApplicationContext<Context>()).build()

    private fun minutes(count: Int) = SleepTimerSchedule.minutesToMillis(count)

    private fun onUiThread(test: () -> Unit) = UiThreadStatement.runOnUiThread(test)

    companion object {
        private const val DELTA = 0.0001f
    }
}
