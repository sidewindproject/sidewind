package org.schabi.newpipe.player.sleeptimer;

import android.content.Context;
import android.content.res.Resources;
import android.widget.ImageButton;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.content.res.AppCompatResources;

import org.schabi.newpipe.R;

import java.util.ArrayList;
import java.util.List;

/** The dialog where the sleep timer is set or turned off, and the button that opens it. */
public final class SleepTimerDialog {

    private SleepTimerDialog() {
    }

    /**
     * @param context an activity, which a dialog needs
     * @param timer   the player's sleep timer
     */
    public static void show(@NonNull final Context context, @NonNull final SleepTimer timer) {
        final Resources res = context.getResources();
        final List<CharSequence> items = new ArrayList<>();
        final List<Runnable> actions = new ArrayList<>();

        if (timer.isActive()) {
            items.add(res.getString(R.string.sleep_timer_off));
            actions.add(() -> {
                timer.cancel();
                toast(context, res.getString(R.string.sleep_timer_turned_off));
            });
        }
        for (final int minutes : SleepTimerSchedule.DURATIONS_MINUTES) {
            items.add(res.getQuantityString(R.plurals.sleep_timer_minutes, minutes, minutes));
            actions.add(() -> {
                timer.start(minutes);
                toast(context, res.getQuantityString(
                        R.plurals.sleep_timer_pausing_in, minutes, minutes));
            });
        }
        items.add(res.getString(R.string.sleep_timer_end_of_stream));
        actions.add(() -> {
            timer.startEndOfStream();
            toast(context, res.getString(R.string.sleep_timer_pausing_at_end_of_stream));
        });

        new AlertDialog.Builder(context)
                .setTitle(getTitle(res, timer))
                .setItems(items.toArray(new CharSequence[0]),
                        (dialog, which) -> actions.get(which).run())
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    /**
     * Shows on the player's sleep timer button whether the timer is on.
     *
     * @param button the sleep timer button
     * @param timer  the player's sleep timer
     */
    public static void showState(@NonNull final ImageButton button,
                                 @NonNull final SleepTimer timer) {
        final Context context = button.getContext();
        button.setImageDrawable(AppCompatResources.getDrawable(context, timer.isActive()
                ? R.drawable.ic_sleep_timer_on : R.drawable.ic_sleep_timer));
        button.setContentDescription(context.getString(timer.isActive()
                ? R.string.sleep_timer_on : R.string.sleep_timer));
    }

    @NonNull
    private static String getTitle(@NonNull final Resources res, @NonNull final SleepTimer timer) {
        if (timer.isEndOfStream()) {
            return res.getString(R.string.sleep_timer_title_end_of_stream);
        } else if (timer.isActive()) {
            final int minutesLeft = timer.getMinutesLeft();
            return res.getQuantityString(
                    R.plurals.sleep_timer_title_minutes_left, minutesLeft, minutesLeft);
        }
        return res.getString(R.string.sleep_timer);
    }

    private static void toast(@NonNull final Context context, @NonNull final String text) {
        Toast.makeText(context, text, Toast.LENGTH_SHORT).show();
    }
}
