package org.schabi.newpipe.util;

import androidx.annotation.NonNull;

import java.io.Serializable;

/** A SponsorBlock segment of a video, with times in milliseconds. */
public final class VideoSegment implements Serializable {
    private static final long serialVersionUID = 1L;

    public final double startTime;
    public final double endTime;
    @NonNull
    public final String category;

    public VideoSegment(final double startTime, final double endTime,
                        @NonNull final String category) {
        this.startTime = startTime;
        this.endTime = endTime;
        this.category = category;
    }
}
