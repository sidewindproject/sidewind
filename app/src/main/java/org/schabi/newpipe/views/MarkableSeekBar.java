package org.schabi.newpipe.views;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.AppCompatSeekBar;
import androidx.core.content.ContextCompat;

import java.util.ArrayList;
import java.util.List;

/**
 * A seek bar that can color parts of its track, e.g. the SponsorBlock segments of a video.
 * The markers are drawn over the track with the same drawable the progress uses, so they have
 * the same thickness, and the thumb is drawn again on top of them.
 */
public class MarkableSeekBar extends AppCompatSeekBar {
    private final List<SeekBarMarker> markers = new ArrayList<>();
    @Nullable
    private Drawable markerDrawable;

    public MarkableSeekBar(final Context context) {
        super(context);
    }

    public MarkableSeekBar(final Context context, final AttributeSet attrs) {
        super(context, attrs);
    }

    public MarkableSeekBar(final Context context,
                           final AttributeSet attrs,
                           final int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    // Replaces the markers shown, or removes them all if newMarkers is empty.
    public void setMarkers(@NonNull final List<SeekBarMarker> newMarkers) {
        if (markers.isEmpty() && newMarkers.isEmpty()) {
            return;
        }
        markers.clear();
        markers.addAll(newMarkers);
        invalidate();
    }

    public void clearMarkers() {
        setMarkers(new ArrayList<>());
    }

    @Override
    protected synchronized void onDraw(@NonNull final Canvas canvas) {
        super.onDraw(canvas);
        if (markers.isEmpty()) {
            return;
        }

        final Drawable track = getProgressDrawable();
        final Drawable marker = getMarkerDrawable();
        if (track == null || marker == null) {
            return;
        }

        // the track is drawn inside the padding, with these bounds
        final Rect bounds = track.getBounds();
        final int width = bounds.width();
        if (width <= 0) {
            return;
        }

        final int save = canvas.save();
        canvas.translate(getPaddingLeft(), getPaddingTop());
        for (final SeekBarMarker m : markers) {
            final int left = bounds.left + (int) Math.floor(width * m.fractionStart);
            final int right = bounds.left + (int) Math.ceil(width * m.fractionEnd);
            marker.setBounds(left, bounds.top, Math.max(right, left + 1), bounds.bottom);
            marker.setColorFilter(m.colorFilter);
            marker.draw(canvas);
        }
        canvas.restoreToCount(save);

        // keep the thumb visible above the markers
        final Drawable thumb = getThumb();
        if (thumb != null) {
            final int thumbSave = canvas.save();
            canvas.translate(getPaddingLeft() - getThumbOffset(), getPaddingTop());
            thumb.draw(canvas);
            canvas.restoreToCount(thumbSave);
        }
    }

    @Nullable
    private Drawable getMarkerDrawable() {
        if (markerDrawable == null) {
            @SuppressLint("PrivateResource")
            final Drawable d = ContextCompat.getDrawable(getContext(),
                    androidx.appcompat.R.drawable.abc_scrubber_primary_mtrl_alpha);
            // mutate, so tinting it doesn't tint the progress drawable sharing its state
            markerDrawable = d == null ? null : d.mutate();
        }
        return markerDrawable;
    }
}
