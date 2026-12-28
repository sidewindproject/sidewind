package org.schabi.newpipe.util;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.grack.nanojson.JsonArray;
import com.grack.nanojson.JsonObject;
import com.grack.nanojson.JsonParser;
import com.grack.nanojson.JsonParserException;

import java.io.UnsupportedEncodingException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Pure (Android-free) SponsorBlock logic: checking the API url, building the request path,
 * parsing the response and working out what to skip.
 * Kept separate from {@link SponsorBlockUtils} so it can be unit tested on the JVM.
 */
public final class SponsorBlockSegments {

    /**
     * How many leading hex chars of the video id hash are sent. Four is what SponsorBlock
     * recommends: each prefix matches thousands of videos, so the server can't tell which
     * one is being watched.
     */
    static final int HASH_PREFIX_LENGTH = 4;

    /**
     * Far more segments than any real video has. The player goes through them every second, so
     * a broken or hostile server must not be able to slow it down.
     */
    static final int MAX_SEGMENTS = 1000;

    private static final int MAX_PORT = 65535;

    private SponsorBlockSegments() {
    }

    /**
     * Checks a SponsorBlock API url typed by the user and puts it in a canonical form.
     *
     * @param apiUrl the url as entered, may be {@code null}
     * @return the url with surrounding blanks removed and a trailing {@code /}, or {@code null}
     * if it is empty or not an absolute {@code https} url with a host and, if any, a valid port
     * (which {@link URI} doesn't check). Plain {@code http} is
     * refused: the app blocks unencrypted traffic, so it could never work.
     */
    @Nullable
    public static String normalizeApiUrl(@Nullable final String apiUrl) {
        if (apiUrl == null) {
            return null;
        }
        final String trimmed = apiUrl.trim();
        if (trimmed.isEmpty()) {
            return null;
        }

        final URI uri;
        try {
            uri = new URI(trimmed);
        } catch (final URISyntaxException e) {
            return null;
        }

        final String scheme = uri.getScheme();
        if (scheme == null || uri.getHost() == null || uri.getHost().isEmpty()
                || uri.getPort() == 0 || uri.getPort() > MAX_PORT
                || uri.getRawQuery() != null || uri.getRawFragment() != null
                || uri.getRawUserInfo() != null) {
            return null;
        }
        final String lowerScheme = scheme.toLowerCase(Locale.ROOT);
        if (!lowerScheme.equals("https")) {
            return null;
        }

        return trimmed.endsWith("/") ? trimmed : trimmed + "/";
    }

    /**
     * Builds the privacy-preserving request path for the SponsorBlock API.
     * Only the first {@value #HASH_PREFIX_LENGTH} hex chars of the SHA-256 hash of the video id
     * are sent, so the server cannot tell which video is being watched.
     *
     * @param videoId    the YouTube video id
     * @param categories the SponsorBlock category names to request (must not be empty)
     * @return the path relative to the API base url, or {@code null} if it can't be built
     */
    @Nullable
    public static String buildRequestPath(@NonNull final String videoId,
                                          @NonNull final List<String> categories) {
        if (categories.isEmpty()) {
            return null;
        }

        final String videoIdHash = toSha256(videoId);
        if (videoIdHash == null) {
            return null;
        }

        final String categoryJson = "[\"" + String.join("\",\"", categories) + "\"]";
        final String encodedCategories;
        try {
            encodedCategories = URLEncoder.encode(categoryJson, "utf-8");
        } catch (final UnsupportedEncodingException e) {
            return null;
        }

        return "skipSegments/" + videoIdHash.substring(0, HASH_PREFIX_LENGTH)
                + "?categories=" + encodedCategories;
    }

    /**
     * Parses a SponsorBlock {@code skipSegments} response.
     * The response may contain segments for several videos that share the hash
     * prefix; only those for {@code videoId} are returned. Segments that are malformed,
     * negative or empty are dropped, and so are any after the first {@value #MAX_SEGMENTS}.
     *
     * @param responseBody the raw JSON response
     * @param videoId      the video id the segments are wanted for
     * @return the segments sorted by start time, with times in milliseconds
     * @throws JsonParserException      if the response is not a JSON array
     * @throws IllegalArgumentException if the response is nested too deeply to be read
     */
    @NonNull
    public static VideoSegment[] parseSegments(@NonNull final String responseBody,
                                               @NonNull final String videoId)
            throws JsonParserException {
        final JsonArray responseArray;
        try {
            responseArray = JsonParser.array().from(responseBody);
        } catch (final StackOverflowError e) {
            // The parser calls itself for each level. As an Error this would crash the app.
            throw new IllegalArgumentException("SponsorBlock response is nested too deeply", e);
        }
        final List<VideoSegment> result = new ArrayList<>();

        for (final Object videoObj : responseArray) {
            if (!(videoObj instanceof JsonObject)) {
                continue;
            }
            final JsonObject video = (JsonObject) videoObj;
            if (!videoId.equals(video.getString("videoID"))) {
                continue;
            }

            final JsonArray segments = video.getArray("segments", null);
            if (segments == null) {
                continue;
            }

            for (final Object segmentObj : segments) {
                if (result.size() >= MAX_SEGMENTS) {
                    break;
                }
                if (!(segmentObj instanceof JsonObject)) {
                    continue;
                }
                final JsonObject segment = (JsonObject) segmentObj;
                final JsonArray times = segment.getArray("segment", null);
                final String category = segment.getString("category");
                if (times == null || times.size() < 2 || category == null
                        || !times.isNumber(0) || !times.isNumber(1)) {
                    continue;
                }

                final double start = times.getDouble(0) * 1000;
                final double end = times.getDouble(1) * 1000;
                if (!(start >= 0 && end > start) || Double.isInfinite(end)) {
                    continue; // also rejects NaN
                }

                result.add(new VideoSegment(start, end, category));
            }
        }

        result.sort(Comparator.comparingDouble(s -> s.startTime));
        return result.toArray(new VideoSegment[0]);
    }

    /**
     * Finds the segment that should be skipped at the given playback position.
     * A segment covers its start but not its end, so playback that was moved to the
     * end of a segment is outside it.
     *
     * @param segments   the segments of the current video, may be {@code null}
     * @param progressMs the current playback position in milliseconds
     * @return the segment containing {@code progressMs}, or {@code null} if there is none
     */
    @Nullable
    public static VideoSegment findSkippableSegment(@Nullable final VideoSegment[] segments,
                                                    final long progressMs) {
        if (segments == null) {
            return null;
        }

        for (final VideoSegment segment : segments) {
            if (progressMs >= segment.startTime && progressMs < segment.endTime) {
                return segment;
            }
        }

        return null;
    }

    /**
     * @param segments   the segments of the current video, sorted by start time
     * @param progressMs the current playback position in milliseconds
     * @return the start of the first segment starting after {@code progressMs}, in
     * milliseconds, or {@code -1} if there is none
     */
    public static long findNextSegmentStart(@NonNull final VideoSegment[] segments,
                                            final long progressMs) {
        for (final VideoSegment segment : segments) {
            if (segment.startTime > progressMs) {
                return (long) Math.ceil(segment.startTime);
            }
        }
        return -1;
    }

    /**
     * Works out where to jump to so that playback leaves {@code segment} and any segments
     * overlapping or directly following it, in one seek rather than one per segment.
     *
     * @param segments all segments of the video, sorted by start time
     * @param segment  the segment being skipped, one of {@code segments}
     * @return the position to seek to, in milliseconds
     */
    public static long findSkipEnd(@NonNull final VideoSegment[] segments,
                                   @NonNull final VideoSegment segment) {
        double end = segment.endTime;
        for (final VideoSegment other : segments) {
            if (other.startTime > end) {
                break; // and so do all that follow
            }
            end = Math.max(end, other.endTime);
        }
        return (long) Math.ceil(end);
    }

    /**
     * Like {@link #findSkipEnd}, backwards: where the run of overlapping or adjacent segments
     * containing {@code segment} starts.
     *
     * @param segments all segments of the video, sorted by start time
     * @param segment  the segment being skipped, one of {@code segments}
     * @return the run's start, in milliseconds
     */
    public static long findSkipStart(@NonNull final VideoSegment[] segments,
                                     @NonNull final VideoSegment segment) {
        double start = segment.startTime;
        // From the last to the first, once is enough: one that is passed over starts no earlier
        // than those still to come, so it can't make the run any longer later on.
        for (int i = segments.length - 1; i >= 0; i--) {
            if (segments[i].endTime >= start) {
                start = Math.min(start, segments[i].startTime);
            }
        }
        return (long) Math.floor(start);
    }

    @Nullable
    static String toSha256(@NonNull final String input) {
        final MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (final NoSuchAlgorithmException e) {
            return null;
        }

        final byte[] bytes = digest.digest(input.getBytes(StandardCharsets.UTF_8));
        final StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (final byte b : bytes) {
            sb.append(Character.forDigit((b >> 4) & 0xf, 16));
            sb.append(Character.forDigit(b & 0xf, 16));
        }
        return sb.toString();
    }
}
