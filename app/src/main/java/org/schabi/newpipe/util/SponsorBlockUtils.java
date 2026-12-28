package org.schabi.newpipe.util;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.os.SystemClock;
import android.util.Log;

import androidx.annotation.ColorInt;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.core.content.ContextCompat;
import androidx.preference.PreferenceManager;

import com.grack.nanojson.JsonParserException;

import org.schabi.newpipe.App;
import org.schabi.newpipe.MainActivity;
import org.schabi.newpipe.R;
import org.schabi.newpipe.extractor.ServiceList;
import org.schabi.newpipe.extractor.exceptions.ParsingException;
import org.schabi.newpipe.player.playqueue.PlayQueueItem;
import org.schabi.newpipe.views.MarkableSeekBar;
import org.schabi.newpipe.views.SeekBarMarker;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import io.reactivex.rxjava3.schedulers.Schedulers;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;
import okio.BufferedSource;

public final class SponsorBlockUtils {
    private static final String TAG = SponsorBlockUtils.class.getSimpleName();
    private static final boolean DEBUG = MainActivity.DEBUG;

    /**
     * A client of its own, so no cookies or headers meant for the video service are ever sent
     * to SponsorBlock. The timeouts are short: segments that arrive late are of little use, as
     * whatever they cover may already have played.
     */
    private static final OkHttpClient HTTP_CLIENT = new OkHttpClient.Builder()
            .callTimeout(5, TimeUnit.SECONDS)
            .connectTimeout(3, TimeUnit.SECONDS)
            .readTimeout(3, TimeUnit.SECONDS)
            // requests go to the server the user chose and nowhere else, and never over http
            .followRedirects(false)
            .followSslRedirects(false)
            .build();

    /** Largest response accepted; real ones are a few KB. */
    private static final long MAX_RESPONSE_BYTES = 512 * 1024;

    /** How long to wait before each new try when the server can't be reached. */
    private static final long[] RETRY_DELAYS_SECONDS = {3, 15};

    /** People add and correct segments all the time, mostly for videos that are new. */
    private static final long CACHE_MILLIS = TimeUnit.HOURS.toMillis(1);
    private static final long CACHE_NO_SEGMENTS_MILLIS = TimeUnit.MINUTES.toMillis(10);
    private static final int MAX_CACHED_VIDEOS = 64;
    /** Segments of recently played videos, keyed by API url, categories and video id. */
    private static final Map<String, CachedSegments> SEGMENTS_CACHE = Collections.synchronizedMap(
            new LinkedHashMap<String, CachedSegments>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(final Map.Entry<String, CachedSegments> e) {
                    return size() > MAX_CACHED_VIDEOS;
                }
            });

    private static final class CachedSegments {
        private final VideoSegment[] segments;
        private final long expiresAt;

        private CachedSegments(@NonNull final VideoSegment[] segments) {
            this.segments = segments;
            this.expiresAt = SystemClock.elapsedRealtime()
                    + (segments.length == 0 ? CACHE_NO_SEGMENTS_MILLIS : CACHE_MILLIS);
        }

        private boolean isExpired() {
            return SystemClock.elapsedRealtime() >= expiresAt;
        }
    }

    private SponsorBlockUtils() {
    }

    // Whether SponsorBlock is switched on in the settings, with a server it can use. The switch
    // can be left on with a server that is no longer valid, e.g. an http:// one from a backup.
    public static boolean isEnabled(@NonNull final Context context,
                                    @NonNull final SharedPreferences prefs) {
        return prefs.getBoolean(context.getString(R.string.sponsor_block_enable_key), false)
                && getApiUrl(context, prefs) != null;
    }

    // The server's API url in canonical form, or null if none or an invalid one is set.
    @Nullable
    private static String getApiUrl(@NonNull final Context context,
                                    @NonNull final SharedPreferences prefs) {
        return SponsorBlockSegments.normalizeApiUrl(prefs.getString(
                context.getString(R.string.sponsor_block_api_url_key),
                context.getString(R.string.sponsor_block_default_api_url)));
    }

    public static boolean isCategoryEnabled(@NonNull final Context context,
                                            @NonNull final SharedPreferences prefs,
                                            @NonNull final SponsorBlockCategory category) {
        return prefs.getBoolean(context.getString(category.enabledKey),
                category.enabledByDefault);
    }

    // Fetches the segments of a queued stream in the background and sets them on its item. It
    // runs while the stream itself loads, which usually takes longer, so the segments are known
    // before playback starts without ever delaying it; if they come later, the player picks
    // them up then. A failed fetch keeps the segments the item already had, and is tried again
    // if the server could not be reached.
    public static void fetchSegmentsFor(@NonNull final PlayQueueItem item) {
        final Context context = App.getInstance();
        final SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        if (!isEnabled(context, prefs)
                || item.getServiceId() != ServiceList.YouTube.getServiceId()) {
            return;
        }
        fetchSegmentsFor(item, context, prefs, 0);
    }

    private static void fetchSegmentsFor(@NonNull final PlayQueueItem item,
                                         @NonNull final Context context,
                                         @NonNull final SharedPreferences prefs,
                                         final int retries) {
        final long delay = retries == 0 ? 0 : RETRY_DELAYS_SECONDS[retries - 1];
        Schedulers.io().scheduleDirect(() -> {
            // it can have been switched off while waiting
            if (!isEnabled(context, prefs)) {
                return;
            }
            try {
                final VideoSegment[] segments =
                        getYouTubeVideoSegments(context, prefs, item.getUrl());
                if (segments != null) {
                    item.setVideoSegments(segments);
                }
            } catch (final Exception e) {
                // Whatever went wrong here must not crash the app: the video plays without it
                if (DEBUG) {
                    Log.w(TAG, "Could not get SponsorBlock segments", e);
                }
                if (e instanceof IOException && retries < RETRY_DELAYS_SECONDS.length) {
                    fetchSegmentsFor(item, context, prefs, retries + 1);
                }
            }
        }, delay, TimeUnit.SECONDS);
    }

    // Blocks: call it off the main thread. Returns null if there is nothing to ask for, or the
    // server refused; throws an IOException if it is worth trying again.
    @Nullable
    private static VideoSegment[] getYouTubeVideoSegments(@NonNull final Context context,
                                                          @NonNull final SharedPreferences prefs,
                                                          @NonNull final String url)
            throws IOException, JsonParserException {
        final String videoId;
        try {
            videoId = ServiceList.YouTube.getStreamLHFactory().getId(url);
        } catch (final ParsingException e) {
            return null;
        }

        final String requestUrl = getRequestUrl(context, prefs, videoId);
        if (requestUrl == null) {
            return null;
        }

        final String cacheKey = cacheKeyOf(requestUrl, videoId);
        final CachedSegments cached = SEGMENTS_CACHE.get(cacheKey);
        if (cached != null && !cached.isExpired()) {
            return cached.segments;
        }

        final VideoSegment[] segments;
        final Request request = new Request.Builder().url(requestUrl).build();
        try (Response response = HTTP_CLIENT.newCall(request).execute()) {
            final ResponseBody body = response.body();
            if (response.code() == 404) {
                // the API's way of saying that none of these videos has segments
                segments = new VideoSegment[0];
            } else if (response.code() >= 500) {
                throw new IOException("HTTP " + response.code());
            } else if (!response.isSuccessful() || body == null) {
                if (DEBUG) {
                    Log.w(TAG, "SponsorBlock request failed: HTTP " + response.code());
                }
                return null;
            } else {
                final BufferedSource source = body.source();
                if (source.request(MAX_RESPONSE_BYTES + 1)) {
                    if (DEBUG) {
                        Log.w(TAG, "SponsorBlock response too large, ignored");
                    }
                    return null;
                }
                segments = SponsorBlockSegments.parseSegments(source.readUtf8(), videoId);
            }
        }

        SEGMENTS_CACHE.put(cacheKey, new CachedSegments(segments));
        return segments;
    }

    // Where to ask for a video's segments with the current settings, or null if there is no
    // valid server or nothing to ask for.
    @Nullable
    private static String getRequestUrl(@NonNull final Context context,
                                        @NonNull final SharedPreferences prefs,
                                        @NonNull final String videoId) {
        final String apiUrl = getApiUrl(context, prefs);
        if (apiUrl == null) {
            return null;
        }

        final List<String> categories = new ArrayList<>();
        for (final SponsorBlockCategory category : SponsorBlockCategory.values()) {
            if (isCategoryEnabled(context, prefs, category)) {
                categories.add(category.apiName);
            }
        }

        final String path = SponsorBlockSegments.buildRequestPath(videoId, categories);
        return path == null ? null : apiUrl + path;
    }

    // The url holds only a hash prefix shared by many videos, so the id must be part of the key
    // or two such videos would get each other's segments.
    @NonNull
    private static String cacheKeyOf(@NonNull final String requestUrl,
                                     @NonNull final String videoId) {
        return requestUrl + "#" + videoId;
    }

    // Makes a video have these segments, with the current settings, without asking a server.
    @VisibleForTesting
    static void cacheSegments(@NonNull final Context context,
                              @NonNull final SharedPreferences prefs,
                              @NonNull final String videoId,
                              @NonNull final VideoSegment[] segments) {
        final String requestUrl =
                Objects.requireNonNull(getRequestUrl(context, prefs, videoId));
        SEGMENTS_CACHE.put(cacheKeyOf(requestUrl, videoId), new CachedSegments(segments));
    }

    // The seek bar color of a category: the user's choice if it is valid, else the default.
    @ColorInt
    public static int getCategoryColor(@NonNull final Context context,
                                       @NonNull final SharedPreferences prefs,
                                       @NonNull final SponsorBlockCategory category) {
        final Integer color =
                parseColor(prefs.getString(context.getString(category.colorKey), null));
        return color == null ? ContextCompat.getColor(context, category.defaultColor) : color;
    }

    // The color written as text, e.g. #FF00D400, or null if it isn't one.
    @Nullable
    public static Integer parseColor(@Nullable final String text) {
        final String trimmed = text == null ? "" : text.trim();
        if (trimmed.isEmpty()) {
            return null; // Color.parseColor() fails on it with another exception than below
        }
        try {
            return Color.parseColor(trimmed);
        } catch (final IllegalArgumentException e) {
            return null;
        }
    }

    // Whether the settings, as they are now, say to skip this segment.
    public static boolean shouldSkip(@NonNull final Context context,
                                     @NonNull final SharedPreferences prefs,
                                     @NonNull final VideoSegment segment) {
        return isEnabled(context, prefs) && isInEnabledCategory(context, prefs, segment);
    }

    private static boolean isInEnabledCategory(@NonNull final Context context,
                                               @NonNull final SharedPreferences prefs,
                                               @NonNull final VideoSegment segment) {
        final SponsorBlockCategory category = SponsorBlockCategory.fromApiName(segment.category);
        return category != null && isCategoryEnabled(context, prefs, category);
    }

    // The segments whose category is known and switched on.
    @NonNull
    public static VideoSegment[] filterEnabled(@NonNull final Context context,
                                               @NonNull final SharedPreferences prefs,
                                               @Nullable final VideoSegment[] segments) {
        if (segments == null || segments.length == 0) {
            return new VideoSegment[0];
        }
        final List<VideoSegment> result = new ArrayList<>(segments.length);
        for (final VideoSegment segment : segments) {
            if (isInEnabledCategory(context, prefs, segment)) {
                result.add(segment);
            }
        }
        return result.toArray(new VideoSegment[0]);
    }

    // Marks the segments of the video now playing on a seek bar. Nothing is marked while the
    // duration (in milliseconds) is unknown.
    public static void markSegments(@Nullable final VideoSegment[] segments,
                                    final long durationMs,
                                    @NonNull final MarkableSeekBar seekBar,
                                    @NonNull final Context context,
                                    @NonNull final SharedPreferences prefs) {
        final List<SeekBarMarker> markers = new ArrayList<>();
        if (durationMs > 0) {
            for (final VideoSegment segment : filterEnabled(context, prefs, segments)) {
                final SponsorBlockCategory category =
                        SponsorBlockCategory.fromApiName(segment.category);
                if (category != null) {
                    markers.add(new SeekBarMarker(segment.startTime, segment.endTime,
                            durationMs, getCategoryColor(context, prefs, category)));
                }
            }
        }
        seekBar.setMarkers(markers);
    }

    // Uploaders are excluded from SponsorBlock by channel url. Older versions stored the
    // uploader's name, so names are still matched and removed.
    public static boolean isUploaderExcluded(@NonNull final Context context,
                                             @NonNull final SharedPreferences prefs,
                                             @Nullable final String uploaderUrl,
                                             @Nullable final String uploaderName) {
        final Set<String> excluded = prefs.getStringSet(
                context.getString(R.string.sponsor_block_whitelist_key), null);
        if (excluded == null || excluded.isEmpty()) {
            return false;
        }
        return (uploaderUrl != null && !uploaderUrl.isEmpty() && excluded.contains(uploaderUrl))
                || (uploaderName != null && !uploaderName.isEmpty()
                && excluded.contains(uploaderName));
    }

    // Whether there is anything to remember the channel by.
    public static boolean canExcludeUploader(@Nullable final String uploaderUrl,
                                             @Nullable final String uploaderName) {
        return (uploaderUrl != null && !uploaderUrl.isEmpty())
                || (uploaderName != null && !uploaderName.isEmpty());
    }

    public static void setUploaderExcluded(@NonNull final Context context,
                                           @NonNull final SharedPreferences prefs,
                                           @Nullable final String uploaderUrl,
                                           @Nullable final String uploaderName,
                                           final boolean exclude) {
        final String key = context.getString(R.string.sponsor_block_whitelist_key);
        // never modify the set returned by getStringSet()
        final Set<String> excluded = new HashSet<>(prefs.getStringSet(key, new HashSet<>()));
        if (exclude) {
            if (uploaderUrl != null && !uploaderUrl.isEmpty()) {
                excluded.add(uploaderUrl);
            } else if (uploaderName != null && !uploaderName.isEmpty()) {
                excluded.add(uploaderName);
            }
        } else {
            excluded.remove(uploaderUrl);
            excluded.remove(uploaderName);
        }
        prefs.edit().putStringSet(key, excluded).apply();
    }
}
