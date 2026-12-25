package com.matrix.launcher.core;

import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Bounded M3U channel list. Parsing stays free of Android and of any network client. */
public final class IptvPlaylist {
    public static final int MAX_CHANNELS = 2000;
    public static final int MAX_TEXT_CHARS = 2 * 1024 * 1024;
    public static final int MAX_LINE_CHARS = 4096;
    public static final int MAX_URL_CHARS = 2048;

    public final String guideUrl;
    public final List<Channel> channels;
    public final List<String> groups;

    private IptvPlaylist(String guideUrl, List<Channel> channels, List<String> groups) {
        this.guideUrl = guideUrl;
        this.channels = channels;
        this.groups = groups;
    }

    public static final class Channel {
        public final String name;
        public final String url;
        public final String group;

        Channel(String name, String url, String group) {
            this.name = name;
            this.url = url;
            this.group = group;
        }
    }

    /** Playlist addresses are http or https. User info is allowed and must not be shown. */
    public static boolean playlistAddress(String value) {
        URI uri = httpUri(value);
        return uri != null;
    }

    /** Host only, for settings text. Credentials and the query stay hidden. */
    public static String playlistLabel(String value) {
        URI uri = httpUri(value);
        if (uri == null || uri.getHost() == null || uri.getHost().isEmpty()) return "";
        return uri.getHost();
    }

    public static boolean streamAddress(String value) {
        if (value == null) return false;
        String trimmed = value.trim();
        if (trimmed.isEmpty() || trimmed.length() > MAX_URL_CHARS) return false;
        try {
            URI uri = new URI(trimmed);
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
            if (!(scheme.equals("http") || scheme.equals("https") || scheme.equals("rtsp") || scheme.equals("rtsps"))) return false;
            return uri.getHost() != null && !uri.getHost().isEmpty();
        } catch (Exception invalid) {
            return false;
        }
    }

    public static IptvPlaylist parse(String text) {
        if (text == null) text = "";
        if (text.length() > MAX_TEXT_CHARS) text = text.substring(0, MAX_TEXT_CHARS);
        String guide = "";
        String pendingName = null;
        String pendingGroup = "";
        String extGroup = "";
        List<Channel> channels = new ArrayList<>();
        LinkedHashMap<String, Boolean> groups = new LinkedHashMap<>();
        String[] lines = text.split("\\r?\\n", -1);
        for (String raw : lines) {
            if (channels.size() >= MAX_CHANNELS) break;
            String line = raw.length() > MAX_LINE_CHARS ? raw.substring(0, MAX_LINE_CHARS) : raw;
            line = line.trim();
            if (line.isEmpty()) continue;
            if (line.regionMatches(true, 0, "#EXTM3U", 0, 7)) {
                String headerGuide = attribute(line, "url-tvg");
                if (headerGuide.isEmpty()) headerGuide = attribute(line, "x-tvg-url");
                if (playlistAddress(headerGuide)) guide = headerGuide.trim();
                continue;
            }
            if (line.regionMatches(true, 0, "#EXTGRP:", 0, 8)) {
                extGroup = clean(line.substring(8));
                continue;
            }
            if (line.regionMatches(true, 0, "#EXTINF:", 0, 8)) {
                pendingName = channelName(line);
                pendingGroup = attribute(line, "group-title");
                if (pendingGroup.isEmpty()) pendingGroup = extGroup;
                continue;
            }
            if (line.startsWith("#")) continue;
            if (!streamAddress(line)) {
                pendingName = null;
                continue;
            }
            String name = pendingName == null || pendingName.isEmpty() ? "Channel " + (channels.size() + 1) : pendingName;
            String group = pendingGroup == null ? "" : pendingGroup;
            channels.add(new Channel(name, line, group));
            if (!group.isEmpty()) groups.put(group, Boolean.TRUE);
            pendingName = null;
            pendingGroup = "";
        }
        return new IptvPlaylist(guide, Collections.unmodifiableList(channels), Collections.unmodifiableList(new ArrayList<>(groups.keySet())));
    }

    public List<Channel> inGroup(String group) {
        if (group == null || group.isEmpty()) return channels;
        List<Channel> matched = new ArrayList<>();
        for (Channel channel : channels) if (group.equals(channel.group)) matched.add(channel);
        return matched;
    }

    private static URI httpUri(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        if (trimmed.isEmpty() || trimmed.length() > MAX_URL_CHARS) return null;
        try {
            URI uri = new URI(trimmed);
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
            if (!(scheme.equals("http") || scheme.equals("https"))) return null;
            if (uri.getHost() == null || uri.getHost().isEmpty()) return null;
            return uri;
        } catch (Exception invalid) {
            return null;
        }
    }

    private static String channelName(String line) {
        int comma = commaOutsideQuotes(line);
        String named = comma >= 0 ? clean(line.substring(comma + 1)) : "";
        if (!named.isEmpty()) return named;
        String tvg = attribute(line, "tvg-name");
        return tvg.isEmpty() ? "" : tvg;
    }

    private static int commaOutsideQuotes(String line) {
        boolean quoted = false;
        char quote = 0;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (quoted) {
                if (c == quote) quoted = false;
            } else if (c == '"' || c == '\'') {
                quoted = true;
                quote = c;
            } else if (c == ',') {
                return i;
            }
        }
        return -1;
    }

    static String attribute(String line, String key) {
        String needle = key.toLowerCase(Locale.ROOT) + "=";
        String lower = line.toLowerCase(Locale.ROOT);
        int at = 0;
        while (at < lower.length()) {
            int found = lower.indexOf(needle, at);
            if (found < 0) return "";
            if (found > 0) {
                char before = lower.charAt(found - 1);
                if (Character.isLetterOrDigit(before) || before == '-' || before == '_') {
                    at = found + needle.length();
                    continue;
                }
            }
            int valueAt = found + needle.length();
            if (valueAt >= line.length()) return "";
            char quote = line.charAt(valueAt);
            if (quote == '"' || quote == '\'') {
                int end = line.indexOf(quote, valueAt + 1);
                if (end < 0) return "";
                return clean(line.substring(valueAt + 1, end));
            }
            int end = valueAt;
            while (end < line.length() && !Character.isWhitespace(line.charAt(end)) && line.charAt(end) != ',') end++;
            return clean(line.substring(valueAt, end));
        }
        return "";
    }

    private static String clean(String value) {
        String trimmed = value == null ? "" : value.trim();
        if (trimmed.length() > 120) trimmed = trimmed.substring(0, 120);
        return trimmed;
    }
}
