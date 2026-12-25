package com.matrix.launcher.core;

import org.junit.Test;
import static org.junit.Assert.*;

public class IptvPlaylistTest {
    @Test public void readsNamesGroupsAndQuotedCommas() {
        String text = "#EXTM3U url-tvg=\"https://guide.example/epg.xml\"\n"
            + "#EXTINF:-1 tvg-name=\"Fallback\" group-title=\"News, World\",City News\n"
            + "https://cdn.example/live/city.m3u8\n"
            + "#EXTGRP:Sport\n"
            + "#EXTINF:-1,Match\n"
            + "http://streams.example/match\n"
            + "#EXTINF:-1 tvg-name=\"Named only\"\n"
            + "rtsp://streams.example/named\n";
        IptvPlaylist playlist = IptvPlaylist.parse(text);
        assertEquals("https://guide.example/epg.xml", playlist.guideUrl);
        assertEquals(3, playlist.channels.size());
        assertEquals("City News", playlist.channels.get(0).name);
        assertEquals("News, World", playlist.channels.get(0).group);
        assertEquals("Match", playlist.channels.get(1).name);
        assertEquals("Sport", playlist.channels.get(1).group);
        assertEquals("Named only", playlist.channels.get(2).name);
        assertEquals("Sport", playlist.channels.get(2).group);
        assertEquals(2, playlist.groups.size());
        assertEquals(2, playlist.inGroup("Sport").size());
    }

    @Test public void skipsUnsafeOrIncompleteStreams() {
        String text = "#EXTM3U\n"
            + "#EXTINF:-1,Bad\n"
            + "file:///etc/passwd\n"
            + "#EXTINF:-1,Good\n"
            + "https://cdn.example/good\n"
            + "javascript:alert(1)\n";
        IptvPlaylist playlist = IptvPlaylist.parse(text);
        assertEquals(1, playlist.channels.size());
        assertEquals("Good", playlist.channels.get(0).name);
        assertFalse(IptvPlaylist.streamAddress("intent://scan"));
        assertFalse(IptvPlaylist.playlistAddress("ftp://lists.example/tv.m3u"));
        assertTrue(IptvPlaylist.playlistAddress("https://user:secret@lists.example/tv.m3u?token=abc"));
        assertEquals("lists.example", IptvPlaylist.playlistLabel("https://user:secret@lists.example/tv.m3u?token=abc"));
    }

    @Test public void capsChannelCount() {
        StringBuilder text = new StringBuilder("#EXTM3U\n");
        for (int i = 0; i < IptvPlaylist.MAX_CHANNELS + 5; i++) {
            text.append("#EXTINF:-1,Ch").append(i).append('\n');
            text.append("https://cdn.example/").append(i).append('\n');
        }
        assertEquals(IptvPlaylist.MAX_CHANNELS, IptvPlaylist.parse(text.toString()).channels.size());
    }
}
