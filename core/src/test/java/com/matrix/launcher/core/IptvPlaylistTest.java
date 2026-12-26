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

        assertTrue(IptvPlaylist.BUILT_IN_SOURCES.size() >= 20);
        assertTrue(IptvPlaylist.DEFAULT_ENABLED_SOURCE_IDS.contains("iptv-org-tel"));
        assertTrue(IptvPlaylist.DEFAULT_ENABLED_SOURCE_IDS.contains("iptv-org-movies"));
        assertTrue(IptvPlaylist.DEFAULT_ENABLED_SOURCE_IDS.contains("samsung-in"));
        assertTrue(IptvPlaylist.likelyHls("https://jmp2.uk/stvp-INBC2800013L6"));
        assertTrue(IptvPlaylist.likelyHls("https://example.com/live/index.m3u8"));
        assertFalse(IptvPlaylist.likelyHls("https://example.com/live/stream.mp4"));
        assertTrue(IptvPlaylist.sourceLanguages(IptvPlaylist.BUILT_IN_SOURCES).contains("Telugu"));
        assertTrue(IptvPlaylist.sourceCategories(IptvPlaylist.BUILT_IN_SOURCES).contains("Movies"));
        assertEquals(1, IptvPlaylist.filterSources(IptvPlaylist.BUILT_IN_SOURCES, "Telugu", "Regional").size());
        assertEquals(3, IptvPlaylist.filterSources(IptvPlaylist.BUILT_IN_SOURCES, "", "Movies").size());
        for (IptvPlaylist.Source source : IptvPlaylist.BUILT_IN_SOURCES) {
            assertTrue("Invalid built-in URL: " + source.url, IptvPlaylist.isValidSourceUrl(source.url));
            assertFalse(source.id.isEmpty());
            assertFalse(source.name.isEmpty());
        }
    }
}
