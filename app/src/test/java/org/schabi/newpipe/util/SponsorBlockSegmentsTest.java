package org.schabi.newpipe.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import com.grack.nanojson.JsonParserException;

import org.junit.Test;

import java.net.URLDecoder;
import java.util.Arrays;
import java.util.Collections;

public class SponsorBlockSegmentsTest {

    private static final String VIDEO_ID = "dQw4w9WgXcQ";

    @Test
    public void sha256MatchesKnownValue() {
        // sha256("abc") from the FIPS 180-2 test vectors
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
                SponsorBlockSegments.toSha256("abc"));
    }

    @Test
    public void requestPathOnlySendsHashPrefix() throws Exception {
        final String path = SponsorBlockSegments.buildRequestPath(
                VIDEO_ID, Arrays.asList("sponsor", "selfpromo"));
        assertNotNull(path);

        final String hashPrefix = SponsorBlockSegments.toSha256(VIDEO_ID).substring(0, 4);
        assertTrue(path.startsWith("skipSegments/" + hashPrefix + "?categories="));
        // the video id itself must never be sent
        assertTrue(!path.contains(VIDEO_ID));

        final String categories = URLDecoder.decode(
                path.substring(path.indexOf('=') + 1), "utf-8");
        assertEquals("[\"sponsor\",\"selfpromo\"]", categories);
    }

    @Test
    public void requestPathIsNullWithoutCategories() {
        assertNull(SponsorBlockSegments.buildRequestPath(VIDEO_ID, Collections.emptyList()));
    }

    @Test
    public void parsesOnlySegmentsOfRequestedVideo() throws JsonParserException {
        final String response = "["
                + "{\"videoID\":\"otherVideo1\",\"segments\":["
                + "  {\"segment\":[1.0,2.0],\"category\":\"sponsor\"}]},"
                + "{\"videoID\":\"" + VIDEO_ID + "\",\"segments\":["
                + "  {\"segment\":[10.5,20.25],\"category\":\"sponsor\",\"UUID\":\"x\"},"
                + "  {\"segment\":[0,5],\"category\":\"intro\"}]}"
                + "]";

        final VideoSegment[] segments = SponsorBlockSegments.parseSegments(response, VIDEO_ID);

        // sorted by start time
        assertEquals(2, segments.length);
        assertEquals(0, segments[0].startTime, 0.001);
        assertEquals(5000, segments[0].endTime, 0.001);
        assertEquals("intro", segments[0].category);
        assertEquals(10500, segments[1].startTime, 0.001);
        assertEquals(20250, segments[1].endTime, 0.001);
        assertEquals("sponsor", segments[1].category);
    }

    @Test
    public void skipsMalformedEntries() throws JsonParserException {
        final String response = "["
                + "{\"videoID\":\"" + VIDEO_ID + "\"},"
                + "{\"videoID\":\"" + VIDEO_ID + "\",\"segments\":["
                + "  {\"category\":\"sponsor\"},"
                + "  {\"segment\":[3],\"category\":\"sponsor\"},"
                + "  {\"segment\":[30,40],\"category\":\"outro\"}]}"
                + "]";

        final VideoSegment[] segments = SponsorBlockSegments.parseSegments(response, VIDEO_ID);

        assertEquals(1, segments.length);
        assertEquals("outro", segments[0].category);
    }

    @Test
    public void emptyResponseGivesNoSegments() throws JsonParserException {
        assertEquals(0, SponsorBlockSegments.parseSegments("[]", VIDEO_ID).length);
    }

    @Test(expected = JsonParserException.class)
    public void nonJsonResponseThrows() throws JsonParserException {
        // e.g. the server answering "Not Found" as plain text
        SponsorBlockSegments.parseSegments("Not Found", VIDEO_ID);
    }

    @Test(expected = IllegalArgumentException.class)
    public void tooDeeplyNestedResponseDoesNotOverflowTheStack() throws JsonParserException {
        final char[] nested = new char[512 * 1024];
        Arrays.fill(nested, '[');
        SponsorBlockSegments.parseSegments(new String(nested), VIDEO_ID);
    }

    @Test
    public void keepsALimitedNumberOfSegments() throws JsonParserException {
        final String segment = "{\"segment\":[1,2],\"category\":\"sponsor\"}";
        final String response = "[{\"videoID\":\"" + VIDEO_ID + "\",\"segments\":["
                + String.join(",", Collections.nCopies(SponsorBlockSegments.MAX_SEGMENTS + 1,
                        segment)) + "]}]";

        assertEquals(SponsorBlockSegments.MAX_SEGMENTS,
                SponsorBlockSegments.parseSegments(response, VIDEO_ID).length);
    }

    @Test
    public void dropsInvalidTimesAndSortsByStart() throws JsonParserException {
        final String response = "[{\"videoID\":\"" + VIDEO_ID + "\",\"segments\":["
                + "  {\"segment\":[50,60],\"category\":\"sponsor\"},"
                + "  {\"segment\":[\"a\",\"b\"],\"category\":\"sponsor\"},"
                + "  {\"segment\":[20,10],\"category\":\"sponsor\"},"
                + "  {\"segment\":[-5,3],\"category\":\"sponsor\"},"
                + "  {\"segment\":[7,7],\"category\":\"sponsor\"},"
                + "  {\"segment\":[1,2]},"
                + "  {\"segment\":[5,6],\"category\":\"intro\"}]}]";

        final VideoSegment[] segments = SponsorBlockSegments.parseSegments(response, VIDEO_ID);

        assertEquals(2, segments.length);
        assertEquals("intro", segments[0].category);
        assertEquals(5000, segments[0].startTime, 0.001);
        assertEquals("sponsor", segments[1].category);
        assertEquals(50000, segments[1].startTime, 0.001);
    }

    @Test
    public void findsSegmentContainingPosition() {
        final VideoSegment intro = new VideoSegment(0, 5000, "intro");
        final VideoSegment sponsor = new VideoSegment(60000, 90000, "sponsor");
        final VideoSegment[] segments = {intro, sponsor};

        assertSame(intro, SponsorBlockSegments.findSkippableSegment(segments, 0));
        assertSame(intro, SponsorBlockSegments.findSkippableSegment(segments, 4999));
        // the end is outside the segment, so a skip to the end is not skipped again
        assertNull(SponsorBlockSegments.findSkippableSegment(segments, 5000));
        assertNull(SponsorBlockSegments.findSkippableSegment(segments, 59999));
        assertSame(sponsor, SponsorBlockSegments.findSkippableSegment(segments, 60000));
        assertSame(sponsor, SponsorBlockSegments.findSkippableSegment(segments, 75000));
        assertNull(SponsorBlockSegments.findSkippableSegment(segments, 90000));
    }

    @Test
    public void skipEndCoversOverlappingAndAdjacentSegments() {
        final VideoSegment a = new VideoSegment(10000, 20000, "sponsor");
        final VideoSegment b = new VideoSegment(15000, 30000, "selfpromo");
        final VideoSegment c = new VideoSegment(30000, 35500.2, "interaction");
        final VideoSegment far = new VideoSegment(60000, 70000, "sponsor");
        final VideoSegment[] segments = {a, b, c, far};

        assertEquals(35501, SponsorBlockSegments.findSkipEnd(segments, a));
        assertEquals(35501, SponsorBlockSegments.findSkipEnd(segments, b));
        assertEquals(70000, SponsorBlockSegments.findSkipEnd(segments, far));

        assertEquals(10000, SponsorBlockSegments.findSkipStart(segments, c));
        assertEquals(10000, SponsorBlockSegments.findSkipStart(segments, a));
        assertEquals(60000, SponsorBlockSegments.findSkipStart(segments, far));
    }

    @Test
    public void skipCoversSegmentsInsideOthersAndStopsAtGaps() {
        final VideoSegment before = new VideoSegment(0, 900, "intro");
        final VideoSegment outer = new VideoSegment(1000, 9000, "sponsor");
        final VideoSegment inner = new VideoSegment(2000, 3000, "selfpromo");
        final VideoSegment last = new VideoSegment(8000, 12000, "interaction");
        final VideoSegment after = new VideoSegment(12001, 13000, "outro");
        final VideoSegment[] segments = {before, outer, inner, last, after};

        for (final VideoSegment segment : new VideoSegment[] {outer, inner, last}) {
            assertEquals(12000, SponsorBlockSegments.findSkipEnd(segments, segment));
            assertEquals(1000, SponsorBlockSegments.findSkipStart(segments, segment));
        }
        assertEquals(900, SponsorBlockSegments.findSkipEnd(segments, before));
        assertEquals(12001, SponsorBlockSegments.findSkipStart(segments, after));
    }

    @Test
    public void findsNextSegmentStart() {
        final VideoSegment[] segments = {
                new VideoSegment(1000.4, 2000, "intro"),
                new VideoSegment(60000, 70000, "sponsor")};

        assertEquals(1001, SponsorBlockSegments.findNextSegmentStart(segments, 0));
        assertEquals(60000, SponsorBlockSegments.findNextSegmentStart(segments, 1500));
        assertEquals(-1, SponsorBlockSegments.findNextSegmentStart(segments, 60000));
        assertEquals(-1, SponsorBlockSegments.findNextSegmentStart(new VideoSegment[0], 0));
    }

    @Test
    public void normalizesApiUrls() {
        assertEquals("https://sponsor.ajay.app/api/",
                SponsorBlockSegments.normalizeApiUrl("https://sponsor.ajay.app/api/"));
        assertEquals("https://sponsor.ajay.app/api/",
                SponsorBlockSegments.normalizeApiUrl("  https://sponsor.ajay.app/api  "));
        assertEquals("https://192.168.1.2:8443/api/",
                SponsorBlockSegments.normalizeApiUrl("https://192.168.1.2:8443/api"));
        assertEquals("HTTPS://example.org/",
                SponsorBlockSegments.normalizeApiUrl("HTTPS://example.org"));
    }

    @Test
    public void rejectsBadApiUrls() {
        assertNull(SponsorBlockSegments.normalizeApiUrl(null));
        assertNull(SponsorBlockSegments.normalizeApiUrl(""));
        assertNull(SponsorBlockSegments.normalizeApiUrl("   "));
        assertNull(SponsorBlockSegments.normalizeApiUrl("sponsor.ajay.app/api/"));
        assertNull(SponsorBlockSegments.normalizeApiUrl("ftp://example.org/api/"));
        assertNull(SponsorBlockSegments.normalizeApiUrl("javascript:alert(1)"));
        assertNull(SponsorBlockSegments.normalizeApiUrl("file:///sdcard/api/"));
        assertNull(SponsorBlockSegments.normalizeApiUrl("https:///api/"));
        assertNull(SponsorBlockSegments.normalizeApiUrl("http://sponsor.ajay.app/api/"));
        assertNull(SponsorBlockSegments.normalizeApiUrl("https://example.org/api/?x=1"));
        assertNull(SponsorBlockSegments.normalizeApiUrl("https://example.org/api/#x"));
        assertNull(SponsorBlockSegments.normalizeApiUrl("https://user:pw@example.org/api/"));
        assertNull(SponsorBlockSegments.normalizeApiUrl("https://exa mple.org/api/"));
        // java.net.URI accepts these, but no request can be made to them
        assertNull(SponsorBlockSegments.normalizeApiUrl("https://example.org:99999/api/"));
        assertNull(SponsorBlockSegments.normalizeApiUrl("https://example.org:0/api/"));
    }

    @Test
    public void noSegmentsMeansNothingToSkip() {
        assertNull(SponsorBlockSegments.findSkippableSegment(null, 1000));
        assertNull(SponsorBlockSegments.findSkippableSegment(new VideoSegment[0], 1000));
    }

    @Test
    public void everyCategoryHasAUniqueApiName() {
        final java.util.Set<String> names = new java.util.HashSet<>();
        for (final SponsorBlockCategory category : SponsorBlockCategory.values()) {
            assertTrue(names.add(category.apiName));
            assertSame(category, SponsorBlockCategory.fromApiName(category.apiName));
        }
        assertNull(SponsorBlockCategory.fromApiName("poi_highlight"));
        assertNull(SponsorBlockCategory.fromApiName(null));
    }

    // Every SponsorBlock category that can be skipped, as listed in the "categorySupport" of
    // the SponsorBlock extension's config.json.example. When SponsorBlock adds one, add it here.
    @Test
    public void everySkippableSponsorBlockCategoryIsKnown() {
        final String[] skippable = {"sponsor", "selfpromo", "interaction", "intro", "outro",
                "preview", "hook", "filler", "music_offtopic"};
        for (final String apiName : skippable) {
            assertNotNull(apiName, SponsorBlockCategory.fromApiName(apiName));
        }
        assertEquals(skippable.length, SponsorBlockCategory.values().length);
    }
}
