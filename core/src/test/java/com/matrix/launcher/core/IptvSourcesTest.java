package com.matrix.launcher.core;

import org.junit.Test;
import static org.junit.Assert.*;

public class IptvSourcesTest {
    @Test public void publicPlaylistsAreHttpsAndRecognized() {
        assertTrue(IptvSources.PUBLIC.length >= 6);
        for (IptvSources.Source source : IptvSources.PUBLIC) {
            assertTrue(source.id, IptvPlaylist.playlistAddress(source.url));
            assertTrue(source.url.startsWith("https://iptv-org.github.io/iptv/"));
            assertEquals(source.id, IptvSources.match(source.url).id);
        }
        assertNull(IptvSources.match("https://lists.example/tv.m3u"));
        assertNull(IptvSources.match("https://iptv-org.github.io/iptv/index.m3u"));
    }
}
