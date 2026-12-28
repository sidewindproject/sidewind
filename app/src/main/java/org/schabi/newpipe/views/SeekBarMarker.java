package org.schabi.newpipe.views;

import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;

import androidx.annotation.ColorInt;
import androidx.annotation.NonNull;

/** A colored part of a {@link MarkableSeekBar}, as fractions of the whole track. */
public final class SeekBarMarker {
    public final double fractionStart;
    public final double fractionEnd;
    @ColorInt
    public final int color;
    /** Made once here, as the seek bar must not allocate while drawing. */
    @NonNull
    final PorterDuffColorFilter colorFilter;

    /**
     * @param startTime the marker's start, in the same unit as {@code maxTime}
     * @param endTime   the marker's end, in the same unit as {@code maxTime}
     * @param maxTime   the length of the whole track, must be positive
     * @param color     the marker's color
     */
    public SeekBarMarker(final double startTime,
                         final double endTime,
                         final double maxTime,
                         @ColorInt final int color) {
        this.fractionStart = clamp(startTime / maxTime);
        this.fractionEnd = clamp(endTime / maxTime);
        this.color = color;
        this.colorFilter = new PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN);
    }

    private static double clamp(final double fraction) {
        return Math.max(0.0, Math.min(1.0, fraction));
    }
}
