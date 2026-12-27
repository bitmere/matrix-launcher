package com.matrix.launcher.core;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class IptvPlaylistTest {
    @Test
    public void parsesExtInfAttributesExtGrpAndSkipsInvalidSchemes() {
        String m3u = "\uFEFF#EXTM3U\r\n"
                + "#EXTINF:-1 tvg-id=\"bbc.uk\" tvg-logo=\"https://img.example/bbc.png\" group-title=\"News;World\",BBC World, HD\r\n"
                + "https://stream.example/bbc.m3u8\r\n"
                + "#EXTINF:-1 tvg-name=\"NASA TV\"\r\n"
                + "#EXTGRP:Science\r\n"
                + "https://stream.example/nasa.m3u8\r\n"
                + "#EXTINF:-1,Bad Local File\r\n"
                + "file:///etc/passwd\r\n"
                + "#EXTINF:-1,France 24 YouTube\r\n"
                + "https://www.youtube.com/c/france24english/live\r\n"
                + "#EXTINF:-1,Duplicate BBC\r\n"
                + "https://stream.example/bbc.m3u8\r\n";

        List<IptvPlaylist.Channel> channels = IptvPlaylist.parse(m3u, "test");
        assertEquals(2, channels.size());

        IptvPlaylist.Channel first = channels.get(0);
        assertEquals("BBC World, HD", first.name);
        assertEquals("https://stream.example/bbc.m3u8", first.streamUrl);
        assertEquals("https://img.example/bbc.png", first.logoUrl);
        assertEquals("News", first.group);
        assertEquals("bbc.uk", first.tvgId);

        IptvPlaylist.Channel second = channels.get(1);
        assertEquals("NASA TV", second.name);
        assertEquals("Science", second.group);
    }

    @Test
    public void respectsChannelCapAndFiltersByQueryGroupAndFavorites() {
        StringBuilder builder = new StringBuilder("#EXTM3U\n");
        for (int i = 0; i < 10; i++) {
            builder.append("#EXTINF:-1 group-title=\"").append(i % 2 == 0 ? "News" : "Sports")
                    .append("\",Channel ").append(i).append("\n")
                    .append("https://stream.example/ch").append(i).append(".m3u8\n");
        }
        List<IptvPlaylist.Channel> capped = IptvPlaylist.parse(builder.toString(), "cap", 6);
        assertEquals(6, capped.size());
        assertEquals(Arrays.asList("News", "Sports"), IptvPlaylist.groups(capped));

        assertEquals(3, IptvPlaylist.filter(capped, "", "News", Collections.emptySet()).size());
        assertEquals(1, IptvPlaylist.filter(capped, "channel 4", "", Collections.emptySet()).size());
        assertEquals(1, IptvPlaylist.filter(capped, "", "__favorites__",
                new HashSet<>(Collections.singletonList("https://stream.example/ch3.m3u8"))).size());
    }

    @Test
    public void validatesUrlsAndAllBuiltInSources() {
        assertTrue(IptvPlaylist.isValidSourceUrl("https://example.com/list.m3u8"));
        assertTrue(IptvPlaylist.isValidSourceUrl("http://example.com/list.m3u"));
        assertFalse(IptvPlaylist.isValidSourceUrl("ftp://example.com/list.m3u"));
        assertFalse(IptvPlaylist.isValidSourceUrl("not a url"));
        assertFalse(IptvPlaylist.isValidSourceUrl(""));

        assertEquals(41, IptvPlaylist.BUILT_IN_SOURCES.size());
        assertTrue(IptvPlaylist.DEFAULT_ENABLED_SOURCE_IDS.contains("iptv-org-tel"));
        assertTrue(IptvPlaylist.DEFAULT_ENABLED_SOURCE_IDS.contains("iptv-org-pishow"));
        assertTrue(IptvPlaylist.DEFAULT_ENABLED_SOURCE_IDS.contains("iptv-org-doordarshan"));
        assertTrue(IptvPlaylist.DEFAULT_ENABLED_SOURCE_IDS.contains("iptv-org-movies"));
        assertTrue(IptvPlaylist.DEFAULT_ENABLED_SOURCE_IDS.contains("samsung-in"));
        assertTrue(IptvPlaylist.likelyHls("https://jmp2.uk/stvp-INBC2800013L6"));
        assertTrue(IptvPlaylist.likelyHls("https://example.com/live/index.m3u8"));
        assertFalse(IptvPlaylist.likelyHls("https://example.com/live/stream.mp4"));
        assertTrue(IptvPlaylist.sourceLanguages(IptvPlaylist.BUILT_IN_SOURCES).contains("Telugu"));
        assertTrue(IptvPlaylist.sourceLanguages(IptvPlaylist.BUILT_IN_SOURCES).contains("Malayalam"));
        assertTrue(IptvPlaylist.sourceLanguages(IptvPlaylist.BUILT_IN_SOURCES).contains("Kannada"));
        assertTrue(IptvPlaylist.sourceLanguages(IptvPlaylist.BUILT_IN_SOURCES).contains("Bengali"));
        assertTrue(IptvPlaylist.sourceLanguages(IptvPlaylist.BUILT_IN_SOURCES).contains("Marathi"));
        assertTrue(IptvPlaylist.sourceCategories(IptvPlaylist.BUILT_IN_SOURCES).contains("Movies"));
        assertTrue(IptvPlaylist.sourceCategories(IptvPlaylist.BUILT_IN_SOURCES).contains("Animation"));
        assertTrue(IptvPlaylist.sourceCategories(IptvPlaylist.BUILT_IN_SOURCES).contains("Lifestyle"));
        assertEquals(1, IptvPlaylist.filterSources(IptvPlaylist.BUILT_IN_SOURCES, "Telugu", "Regional").size());
        assertEquals(3, IptvPlaylist.filterSources(IptvPlaylist.BUILT_IN_SOURCES, "", "Movies").size());

        for (IptvPlaylist.Source source : IptvPlaylist.BUILT_IN_SOURCES) {
            assertTrue("Invalid built-in URL: " + source.url, IptvPlaylist.isValidSourceUrl(source.url));
            assertFalse(source.id.isEmpty());
            assertFalse(source.name.isEmpty());
        }
    }

    @Test
    public void parsesClarityFlagsVlcOptsAndSortsByClarityFirst() {
        String m3u = "#EXTM3U\n"
                + "#EXTINF:-1 tvg-id=\"Low.in@SD\" tvg-chno=\"101\" group-title=\"News\",Low Channel (360p)\n"
                + "http://stream.example/low.m3u8\n"
                + "#EXTINF:-1 tvg-id=\"Mid.in@SD\" group-title=\"News\",Mid Channel (720p)\n"
                + "#EXTVLCOPT:http-user-agent=#EXTVLCOPT:http-user-agent=CustomUA/1.0\n"
                + "#EXTVLCOPT:http-referrer=https://ref.example/\n"
                + "https://stream.example/mid.m3u8\n"
                + "#EXTINF:-1 tvg-id=\"Full.in@HD\" group-title=\"Movies\",Full Channel (1080p) [Geo-blocked]\n"
                + "https://stream.example/full.m3u8\n"
                + "#EXTINF:-1 tvg-id=\"HdTag.in@HD\" group-title=\"Movies\",Generic HD Channel\n"
                + "https://stream.example/hd.m3u8\n"
                + "#EXTINF:-1 tvg-id=\"FakeHd.in@SD\" group-title=\"Entertainment\",Zee HD (576p)\n"
                + "https://stream.example/fakehd.m3u8\n"
                + "#EXTINF:-1 tvg-id=\"Uhd.in@HD\" group-title=\"Movies\",Ultra Channel (4K)\n"
                + "https://stream.example/uhd.m3u8\n";

        List<IptvPlaylist.Channel> parsed = IptvPlaylist.parse(m3u, "test");
        assertEquals(6, parsed.size());

        // Check EXTVLCOPT parsing (including duplicated prefix cleanup) and tvg-chno
        assertEquals("101", parsed.get(0).channelNumber);
        assertTrue(parsed.get(0).isCleartextHttp());
        assertEquals("CustomUA/1.0", parsed.get(1).userAgent);
        assertEquals("https://ref.example/", parsed.get(1).referrer);

        // Explicit pixel height overrides "HD" in name
        assertEquals(576, parsed.get(4).resolutionRank);
        assertEquals("576p", parsed.get(4).qualityLabel);
        assertFalse(parsed.get(4).isHd());

        // Geo-blocked flag and clean displayName
        assertTrue(parsed.get(2).geoBlocked);
        assertEquals("Full Channel", parsed.get(2).displayName);
        assertEquals("1080p", parsed.get(2).qualityLabel);

        // Clarity-first sorting: 4K -> 1080p -> 720p -> HD -> 576p -> 360p
        List<IptvPlaylist.Channel> byClarity = IptvPlaylist.filter(
                parsed, "", "", Collections.emptySet(), IptvPlaylist.SortMode.CLARITY, false, false);
        assertEquals("4K", byClarity.get(0).qualityLabel);
        assertEquals("1080p", byClarity.get(1).qualityLabel);
        assertEquals("720p", byClarity.get(2).qualityLabel);
        assertEquals("HD", byClarity.get(3).qualityLabel);
        assertEquals("576p", byClarity.get(4).qualityLabel);
        assertEquals("360p", byClarity.get(5).qualityLabel);

        // HD-only filter returns 4K, 1080p, 720p, and HD (excludes 576p and 360p)
        List<IptvPlaylist.Channel> hdOnly = IptvPlaylist.filter(
                parsed, "", IptvPlaylist.HD_GROUP_FILTER, Collections.emptySet());
        assertEquals(4, hdOnly.size());

        // Hide Geo-blocked & HTTP filter removes Full Channel (geo) and Low Channel (http://)
        List<IptvPlaylist.Channel> playableOnly = IptvPlaylist.filter(
                parsed, "", "", Collections.emptySet(), IptvPlaylist.SortMode.CLARITY, true, true);
        assertEquals(4, playableOnly.size());

        // Favorites-first sort puts favorited 360p channel at top
        List<IptvPlaylist.Channel> favFirst = IptvPlaylist.filter(
                parsed, "", "", Collections.singleton("http://stream.example/low.m3u8"),
                IptvPlaylist.SortMode.FAVORITES, false, false);
        assertEquals("Low Channel", favFirst.get(0).displayName);

        // Recent channels preserve MRU order and skip missing URLs
        List<IptvPlaylist.Channel> recent = IptvPlaylist.recentChannels(
                parsed,
                Arrays.asList("https://stream.example/hd.m3u8", "https://missing.example/x.m3u8", "http://stream.example/low.m3u8"));
        assertEquals(2, recent.size());
        assertEquals("Generic HD Channel", recent.get(0).displayName);
        assertEquals("Low Channel", recent.get(1).displayName);
    }
}
