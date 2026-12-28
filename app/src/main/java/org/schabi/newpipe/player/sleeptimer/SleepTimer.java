package org.schabi.newpipe.player.sleeptimer;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.google.android.exoplayer2.ExoPlayer;

import org.schabi.newpipe.player.Player;

import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * Pauses playback after a set time, or at the end of the stream now playing. In the last
 * seconds the volume goes down, so playback doesn't stop with a jolt.
 *
 * <p>
 * It belongs to the {@link Player}, not to a UI, so it keeps running whichever player UI is
 * shown, and also in the background. Each ExoPlayer the player makes is passed to
 * {@link #attach(ExoPlayer)}, so the timer carries on when a new queue is played.
 * </p>
 */
public final class SleepTimer implements com.google.android.exoplayer2.Player.Listener {

    /** Told when the timer is set, changed or ends. */
    public interface Listener {
        void onSleepTimerChanged();
    }

    private static final long NO_DEADLINE = -1;

    /** The ExoPlayer now in use, or null if there is none. */
    @NonNull
    private final Supplier<ExoPlayer> currentExoPlayer;
    @NonNull
    private final Runnable pausePlayback;
    @NonNull
    private final LongSupplier clock;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable check = this::check;
    private final Set<Listener> listeners = new CopyOnWriteArraySet<>();

    /** When the timer ends, by the clock, which counts deep sleep. */
    private long deadline = NO_DEADLINE;
    private boolean endOfStream = false;

    public SleepTimer(@NonNull final Player player) {
        this(() -> player.exoPlayerIsNull() ? null : player.getExoPlayer(), player::pause,
                SystemClock::elapsedRealtime);
    }

    @VisibleForTesting
    SleepTimer(@NonNull final Supplier<ExoPlayer> currentExoPlayer,
               @NonNull final Runnable pausePlayback,
               @NonNull final LongSupplier clock) {
        this.currentExoPlayer = currentExoPlayer;
        this.pausePlayback = pausePlayback;
        this.clock = clock;
    }

    /**
     * Called with each new ExoPlayer the player makes, once its volume is set.
     *
     * @param exoPlayer the new ExoPlayer
     */
    public void attach(@NonNull final ExoPlayer exoPlayer) {
        exoPlayer.addListener(this);
        exoPlayer.setPauseAtEndOfMediaItems(endOfStream);
        checkBeforePlaying();
    }

    public void addListener(@NonNull final Listener listener) {
        listeners.add(listener);
    }

    public void removeListener(@NonNull final Listener listener) {
        listeners.remove(listener);
    }

    /**
     * Pauses playback after a number of minutes, replacing any timer already set.
     *
     * @param minutes how long until playback pauses
     */
    public void start(final int minutes) {
        stop();
        deadline = clock.getAsLong() + SleepTimerSchedule.minutesToMillis(minutes);
        check();
        notifyListeners();
    }

    /** Pauses playback when the stream now playing ends, replacing any timer already set. */
    public void startEndOfStream() {
        stop();
        endOfStream = true;
        setPauseAtEnd(true);
        notifyListeners();
    }

    /** Turns the timer off, without pausing. */
    public void cancel() {
        final boolean wasActive = isActive();
        stop();
        if (wasActive) {
            notifyListeners();
        }
    }

    public boolean isActive() {
        return deadline != NO_DEADLINE || endOfStream;
    }

    /** @return whether the timer pauses at the end of the stream rather than after a time */
    public boolean isEndOfStream() {
        return endOfStream;
    }

    /** @return the whole minutes left until a timed pause, rounded up, or 0 if none is set */
    public int getMinutesLeft() {
        if (deadline == NO_DEADLINE) {
            return 0;
        }
        return SleepTimerSchedule.minutesLeft(deadline - clock.getAsLong());
    }

    @Override
    public void onPlayWhenReadyChanged(final boolean playWhenReady, final int reason) {
        if (reason == com.google.android.exoplayer2.Player
                .PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM && endOfStream) {
            // ExoPlayer has paused at the end of the stream by itself
            stop();
            notifyListeners();
        } else if (playWhenReady) {
            checkBeforePlaying();
        }
    }

    @Override
    public void onPositionDiscontinuity(
            @NonNull final com.google.android.exoplayer2.Player.PositionInfo oldPosition,
            @NonNull final com.google.android.exoplayer2.Player.PositionInfo newPosition,
            final int reason) {
        // A seek to the very end, such as a skipped segment that runs to the end of the video,
        // goes straight on to the next stream without ExoPlayer pausing first
        if (endOfStream && reason == com.google.android.exoplayer2.Player
                .DISCONTINUITY_REASON_AUTO_TRANSITION) {
            finish();
        }
    }

    @Override
    public void onPlaybackStateChanged(final int playbackState) {
        // The last stream in the player ended without a pause first, e.g. after a skip to its
        // end. Left on, the timer would pause whatever is played next. (An empty player also
        // counts as ended, but then nothing has played yet.)
        final ExoPlayer exoPlayer = getExoPlayer();
        if (endOfStream && playbackState == com.google.android.exoplayer2.Player.STATE_ENDED
                && exoPlayer != null && !exoPlayer.getCurrentTimeline().isEmpty()) {
            finish();
        }
    }

    /**
     * The handler doesn't count deep sleep, so after a long pause it is behind and has to be set
     * again. If the time was up during the pause, the timer is over: pausing now would stop what
     * the user has only just started.
     */
    private void checkBeforePlaying() {
        if (deadline != NO_DEADLINE && deadline <= clock.getAsLong()) {
            cancel();
        } else {
            check();
        }
    }

    @VisibleForTesting
    void check() {
        handler.removeCallbacks(check);
        if (deadline == NO_DEADLINE) {
            return;
        }
        final long remaining = deadline - clock.getAsLong();
        if (remaining <= 0) {
            finish();
            return;
        }
        setVolume(SleepTimerSchedule.volumeAt(remaining));
        handler.postDelayed(check, SleepTimerSchedule.nextCheckDelay(remaining));
    }

    private void finish() {
        // pause before the volume goes back up, so the end isn't heard at full volume
        pausePlayback.run();
        stop();
        notifyListeners();
    }

    private void stop() {
        handler.removeCallbacks(check);
        deadline = NO_DEADLINE;
        if (endOfStream) {
            endOfStream = false;
            setPauseAtEnd(false);
        }
        setVolume(1f);
    }

    private void setPauseAtEnd(final boolean pauseAtEnd) {
        final ExoPlayer exoPlayer = getExoPlayer();
        if (exoPlayer != null) {
            exoPlayer.setPauseAtEndOfMediaItems(pauseAtEnd);
        }
    }

    private void setVolume(final float volume) {
        final ExoPlayer exoPlayer = getExoPlayer();
        // A volume of 0 means the user muted the player: leave it muted
        if (exoPlayer != null && exoPlayer.getVolume() > 0 && exoPlayer.getVolume() != volume) {
            exoPlayer.setVolume(volume);
        }
    }

    @Nullable
    private ExoPlayer getExoPlayer() {
        return currentExoPlayer.get();
    }

    private void notifyListeners() {
        for (final Listener listener : listeners) {
            listener.onSleepTimerChanged();
        }
    }
}
