package com.matrix.launcher.core;

import java.net.URI;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;

/** Android-free M3U/M3U8 parser, curated legal free-to-air source catalog, and channel filters. */
public final class IptvPlaylist {
    public static final int MAX_CHANNELS = 2500;
    public static final int MAX_PLAYLIST_BYTES = 12 * 1024 * 1024;

    public static final class Source {
        public final String id;
        public final String name;
        public final String url;
        public final String description;
        public final boolean builtIn;

        public Source(String id, String name, String url, String description, boolean builtIn) {
            this.id = id;
            this.name = name;
            this.url = url;
            this.description = description;
            this.builtIn = builtIn;
        }
    }

    public static final class Channel {
        public final String id;
        public final String name;
        public final String streamUrl;
        public final String logoUrl;
        public final String group;
        public final String tvgId;
        public final String sourceId;

        public Channel(String id, String name, String streamUrl, String logoUrl,
                       String group, String tvgId, String sourceId) {
            this.id = id;
            this.name = name;
            this.streamUrl = streamUrl;
            this.logoUrl = logoUrl;
            this.group = group;
            this.tvgId = tvgId;
            this.sourceId = sourceId;
        }
    }

    /** Public, community-maintained free-to-air IPTV playlists (verified HTTP 200). */
    public static final List<Source> BUILT_IN_SOURCES = Collections.unmodifiableList(Arrays.asList(
            new Source("free-tv", "Free-TV (Curated FTA)",
                    "https://raw.githubusercontent.com/Free-TV/IPTV/master/playlist.m3u8",
                    "Curated free-to-air international channels with logos", true),
            new Source("iptv-org-news", "News",
                    "https://iptv-org.github.io/iptv/categories/news.m3u",
                    "Free live news networks from iptv-org", true),
            new Source("iptv-org-movies", "Movies",
                    "https://iptv-org.github.io/iptv/categories/movies.m3u",
                    "Free movie channels from iptv-org", true),
            new Source("iptv-org-sports", "Sports",
                    "https://iptv-org.github.io/iptv/categories/sports.m3u",
                    "Free live sports streams from iptv-org", true),
            new Source("iptv-org-entertainment", "Entertainment",
                    "https://iptv-org.github.io/iptv/categories/entertainment.m3u",
                    "Entertainment & general TV from iptv-org", true),
            new Source("iptv-org-music", "Music",
                    "https://iptv-org.github.io/iptv/categories/music.m3u",
                    "Music television & live concerts from iptv-org", true),
            new Source("iptv-org-kids", "Kids",
                    "https://iptv-org.github.io/iptv/categories/kids.m3u",
                    "Family & kids channels from iptv-org", true),
            new Source("iptv-org-documentary", "Documentary",
                    "https://iptv-org.github.io/iptv/categories/documentary.m3u",
                    "Science, nature & documentary channels from iptv-org", true),
            new Source("iptv-org-in", "India",
                    "https://iptv-org.github.io/iptv/countries/in.m3u",
                    "Free-to-air channels from India (iptv-org)", true),
            new Source("iptv-org-us", "United States",
                    "https://iptv-org.github.io/iptv/countries/us.m3u",
                    "Free-to-air channels from the United States (iptv-org)", true),
            new Source("iptv-org-uk", "United Kingdom",
                    "https://iptv-org.github.io/iptv/countries/uk.m3u",
                    "Free-to-air channels from the United Kingdom (iptv-org)", true),
            new Source("iptv-org-global", "Global Index",
                    "https://iptv-org.github.io/iptv/index.m3u",
                    "Large worldwide directory (capped at " + MAX_CHANNELS + " channels)", true)
    ));

    public static final String DEFAULT_SOURCE_ID = "free-tv";

    private IptvPlaylist() { }

    public static boolean isDirectStreamUrl(String raw) {
        if (!isValidSourceUrl(raw)) return false;
        String lower = raw.trim().toLowerCase(Locale.ROOT);
        if (lower.contains("youtube.com/") || lower.contains("youtu.be/")
                || lower.contains("twitch.tv/") || lower.contains("facebook.com/")
                || lower.contains("dailymotion.com/")) {
            return false;
        }
        return true;
    }

    public static boolean isValidSourceUrl(String raw) {
        if (raw == null) return false;
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) return false;
        try {
            URI uri = URI.create(trimmed);
            String scheme = uri.getScheme();
            String host = uri.getHost();
            return scheme != null
                    && (scheme.equalsIgnoreCase("https") || scheme.equalsIgnoreCase("http"))
                    && host != null && !host.isEmpty();
        } catch (IllegalArgumentException ignored) {
            return false;
        }
    }

    public static List<Channel> parse(String m3uText, String sourceId) {
        return parse(m3uText, sourceId, MAX_CHANNELS);
    }

    public static List<Channel> parse(String m3uText, String sourceId, int maxChannels) {
        if (m3uText == null || m3uText.isEmpty() || maxChannels <= 0) return Collections.emptyList();
        String content = m3uText.charAt(0) == '\uFEFF' ? m3uText.substring(1) : m3uText;
        String safeSource = sourceId == null ? "" : sourceId;
        String[] lines = content.split("\\r?\\n");
        List<Channel> channels = new ArrayList<>();
        Set<String> seenUrls = new HashSet<>();

        String pendingName = "";
        String pendingLogo = "";
        String pendingGroup = "";
        String pendingTvgId = "";
        boolean hasExtInf = false;

        for (String rawLine : lines) {
            String line = rawLine.trim();
            if (line.isEmpty()) continue;

            if (line.startsWith("#EXTINF:")) {
                String info = line.substring("#EXTINF:".length());
                pendingTvgId = attr(info, "tvg-id");
                pendingLogo = attr(info, "tvg-logo");
                pendingGroup = attr(info, "group-title");
                String tvgName = attr(info, "tvg-name");
                int comma = lastUnquotedComma(info);
                String displayName = comma >= 0 ? info.substring(comma + 1).trim() : "";
                pendingName = !displayName.isEmpty() ? displayName : tvgName;
                hasExtInf = true;
                continue;
            }
            if (line.startsWith("#EXTGRP:")) {
                if (pendingGroup.isEmpty()) {
                    pendingGroup = line.substring("#EXTGRP:".length()).trim();
                }
                continue;
            }
            if (line.startsWith("#")) continue;

            if (isDirectStreamUrl(line) && seenUrls.add(line)) {
                String name = hasExtInf && !pendingName.isEmpty() ? pendingName : fallbackName(line, channels.size() + 1);
                String id = safeSource + ":" + channels.size() + ":" + Integer.toHexString(line.hashCode());
                String group = pendingGroup.isEmpty() ? "General" : normalizeGroup(pendingGroup);
                channels.add(new Channel(id, name, line, pendingLogo, group, pendingTvgId, safeSource));
                if (channels.size() >= maxChannels) break;
            }
            pendingName = "";
            pendingLogo = "";
            pendingGroup = "";
            pendingTvgId = "";
            hasExtInf = false;
        }
        return channels;
    }

    public static List<String> groups(List<Channel> channels) {
        if (channels == null || channels.isEmpty()) return Collections.emptyList();
        TreeSet<String> sorted = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (Channel channel : channels) {
            if (channel.group != null && !channel.group.trim().isEmpty()) {
                sorted.add(channel.group.trim());
            }
        }
        return new ArrayList<>(sorted);
    }

    public static List<Channel> filter(List<Channel> channels, String query, String group, Set<String> favoriteUrls) {
        if (channels == null || channels.isEmpty()) return Collections.emptyList();
        String needle = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        String targetGroup = group == null ? "" : group.trim();
        boolean favoritesOnly = "__favorites__".equals(targetGroup);
        Set<String> favs = favoriteUrls == null ? Collections.emptySet() : favoriteUrls;

        List<Channel> out = new ArrayList<>();
        for (Channel channel : channels) {
            if (favoritesOnly && !favs.contains(channel.streamUrl)) continue;
            if (!favoritesOnly && !targetGroup.isEmpty() && !channel.group.equalsIgnoreCase(targetGroup)) continue;
            if (!needle.isEmpty()) {
                String name = channel.name.toLowerCase(Locale.ROOT);
                String grp = channel.group.toLowerCase(Locale.ROOT);
                if (!name.contains(needle) && !grp.contains(needle)) continue;
            }
            out.add(channel);
        }
        return out;
    }

    public static String sourceIdFromName(String name) {
        String base = name == null ? "custom" : name.toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "-").replaceAll("^-+|-+$", "");
        if (base.isEmpty()) base = "custom";
        return "custom-" + base + "-" + Integer.toHexString((int) (System.nanoTime() & 0xFFFFF));
    }

    public static Set<String> deduplicateUrls(List<Channel> channels) {
        Set<String> urls = new LinkedHashSet<>();
        for (Channel c : channels) urls.add(c.streamUrl);
        return urls;
    }

    private static String normalizeGroup(String raw) {
        String cleaned = raw.trim();
        int semi = cleaned.indexOf(';');
        if (semi > 0) cleaned = cleaned.substring(0, semi).trim();
        return cleaned.isEmpty() ? "General" : cleaned;
    }

    private static String fallbackName(String url, int number) {
        try {
            String path = URI.create(url).getPath();
            if (path != null && !path.isEmpty()) {
                int slash = path.lastIndexOf('/');
                String tail = slash >= 0 ? path.substring(slash + 1) : path;
                if (!tail.isEmpty() && !tail.endsWith(".m3u8") && !tail.endsWith(".m3u")) {
                    return tail;
                }
            }
        } catch (IllegalArgumentException ignored) { }
        return "Channel " + number;
    }

    private static String attr(String extInf, String key) {
        String token = key + "=\"";
        int start = extInf.indexOf(token);
        if (start < 0) return "";
        int valueStart = start + token.length();
        int end = extInf.indexOf('"', valueStart);
        if (end < 0) return "";
        return extInf.substring(valueStart, end).trim();
    }

    private static int lastUnquotedComma(String value) {
        boolean inQuotes = false;
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (ch == '"') inQuotes = !inQuotes;
            else if (ch == ',' && !inQuotes) return i;
        }
        return -1;
    }
}
