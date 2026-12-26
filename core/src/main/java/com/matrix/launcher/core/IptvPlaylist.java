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
        public final String category;
        public final String language;

        public Source(String id, String name, String url, String description, boolean builtIn) {
            this(id, name, url, description, builtIn, builtIn ? "General" : "Custom", "Multi");
        }

        public Source(String id, String name, String url, String description, boolean builtIn,
                      String category, String language) {
            this.id = id;
            this.name = name;
            this.url = url;
            this.description = description;
            this.builtIn = builtIn;
            this.category = category == null || category.trim().isEmpty() ? "General" : category.trim();
            this.language = language == null || language.trim().isEmpty() ? "Multi" : language.trim();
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
            new Source("iptv-org-tel", "Telugu",
                    "https://iptv-org.github.io/iptv/languages/tel.m3u",
                    "Free live Telugu TV channels (iptv-org)", true, "Regional", "Telugu"),
            new Source("samsung-in", "Samsung TV Plus · India",
                    "https://raw.githubusercontent.com/BuddyChewChew/app-m3u-generator/refs/heads/main/playlists/samsungtvplus_in.m3u",
                    "Free FAST movies, music & entertainment (India)", true, "TV & FAST", "Multi"),
            new Source("iptv-org-movies", "Movies",
                    "https://iptv-org.github.io/iptv/categories/movies.m3u",
                    "Free 24/7 movie channels (iptv-org)", true, "Movies", "Multi"),
            new Source("free-tv-movies", "Movies (Free-TV Curated)",
                    "https://raw.githubusercontent.com/Free-TV/IPTV/master/playlists/playlist_zz_movies.m3u8",
                    "Curated free movie streams (Free-TV)", true, "Movies", "English"),
            new Source("pluto-us", "Pluto TV (Movies & TV)",
                    "https://raw.githubusercontent.com/BuddyChewChew/app-m3u-generator/refs/heads/main/playlists/plutotv_us.m3u",
                    "Free FAST movies, comedy & TV channels", true, "TV & FAST", "English"),
            new Source("plex-us", "Plex Live TV (Movies & TV)",
                    "https://raw.githubusercontent.com/BuddyChewChew/app-m3u-generator/refs/heads/main/playlists/plex_us.m3u",
                    "Free Plex FAST movies & live channels", true, "TV & FAST", "English"),
            new Source("samsung-us", "Samsung TV Plus · US",
                    "https://raw.githubusercontent.com/BuddyChewChew/app-m3u-generator/refs/heads/main/playlists/samsungtvplus_us.m3u",
                    "Free US FAST movies, news & entertainment", true, "TV & FAST", "English"),
            new Source("iptv-org-hin", "Hindi",
                    "https://iptv-org.github.io/iptv/languages/hin.m3u",
                    "Free live Hindi TV channels (iptv-org)", true, "Regional", "Hindi"),
            new Source("iptv-org-tam", "Tamil",
                    "https://iptv-org.github.io/iptv/languages/tam.m3u",
                    "Free live Tamil TV channels (iptv-org)", true, "Regional", "Tamil"),
            new Source("iptv-org-series", "Series",
                    "https://iptv-org.github.io/iptv/categories/series.m3u",
                    "Free TV series & drama channels (iptv-org)", true, "Entertainment", "Multi"),
            new Source("iptv-org-classic", "Classic",
                    "https://iptv-org.github.io/iptv/categories/classic.m3u",
                    "Classic movies & retro TV (iptv-org)", true, "Movies", "Multi"),
            new Source("iptv-org-comedy", "Comedy",
                    "https://iptv-org.github.io/iptv/categories/comedy.m3u",
                    "Comedy channels (iptv-org)", true, "Entertainment", "Multi"),
            new Source("iptv-org-news", "News",
                    "https://iptv-org.github.io/iptv/categories/news.m3u",
                    "Free live news networks (iptv-org)", true, "News", "Multi"),
            new Source("iptv-org-sports", "Sports",
                    "https://iptv-org.github.io/iptv/categories/sports.m3u",
                    "Free live sports streams (iptv-org)", true, "Sports", "Multi"),
            new Source("iptv-org-entertainment", "Entertainment",
                    "https://iptv-org.github.io/iptv/categories/entertainment.m3u",
                    "Entertainment & general TV (iptv-org)", true, "Entertainment", "Multi"),
            new Source("iptv-org-music", "Music",
                    "https://iptv-org.github.io/iptv/categories/music.m3u",
                    "Music television & live concerts (iptv-org)", true, "Music", "Multi"),
            new Source("iptv-org-kids", "Kids",
                    "https://iptv-org.github.io/iptv/categories/kids.m3u",
                    "Family & kids channels (iptv-org)", true, "Kids", "Multi"),
            new Source("iptv-org-documentary", "Documentary",
                    "https://iptv-org.github.io/iptv/categories/documentary.m3u",
                    "Science, nature & documentary channels (iptv-org)", true, "Documentary", "Multi"),
            new Source("free-tv", "Free-TV (Curated FTA)",
                    "https://raw.githubusercontent.com/Free-TV/IPTV/master/playlist.m3u8",
                    "Curated free-to-air international channels", true, "General", "Multi"),
            new Source("iptv-org-in", "India",
                    "https://iptv-org.github.io/iptv/countries/in.m3u",
                    "Free-to-air channels from India (iptv-org)", true, "Regional", "Multi"),
            new Source("iptv-org-us", "United States",
                    "https://iptv-org.github.io/iptv/countries/us.m3u",
                    "Free-to-air channels from the United States (iptv-org)", true, "Regional", "English"),
            new Source("iptv-org-uk", "United Kingdom",
                    "https://iptv-org.github.io/iptv/countries/uk.m3u",
                    "Free-to-air channels from the United Kingdom (iptv-org)", true, "Regional", "English"),
            new Source("iptv-org-global", "Global Index",
                    "https://iptv-org.github.io/iptv/index.m3u",
                    "Large worldwide directory (capped at " + MAX_CHANNELS + " channels)", true, "General", "Multi")
    ));

    /** Sources enabled out of the box so Telugu, Movies, and Indian FAST TV work immediately. */
    public static final Set<String> DEFAULT_ENABLED_SOURCE_IDS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "iptv-org-tel",
            "samsung-in",
            "iptv-org-movies",
            "free-tv-movies",
            "iptv-org-news"
    )));

    public static final String DEFAULT_SOURCE_ID = "iptv-org-tel";

    private IptvPlaylist() { }

    /** True for extension-less HLS redirectors (e.g. jmp2.uk FAST relays) and explicit .m3u8 URLs. */
    public static boolean likelyHls(String raw) {
        if (raw == null) return false;
        String lower = raw.trim().toLowerCase(Locale.ROOT);
        return lower.contains(".m3u8") || lower.contains("jmp2.uk/stvp-") || lower.contains("jmp2.uk/plu-");
    }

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

    public static List<String> sourceLanguages(List<Source> sources) {
        Set<String> set = new LinkedHashSet<>();
        for (Source source : sources) {
            if (source.language != null && !source.language.trim().isEmpty()) {
                set.add(source.language.trim());
            }
        }
        return new ArrayList<>(set);
    }

    public static List<String> sourceCategories(List<Source> sources) {
        Set<String> set = new LinkedHashSet<>();
        for (Source source : sources) {
            if (source.category != null && !source.category.trim().isEmpty()) {
                set.add(source.category.trim());
            }
        }
        return new ArrayList<>(set);
    }

    public static List<Source> filterSources(List<Source> sources, String language, String category) {
        String lang = language == null ? "" : language.trim();
        String cat = category == null ? "" : category.trim();
        List<Source> out = new ArrayList<>();
        for (Source source : sources) {
            if (!lang.isEmpty() && !source.language.equalsIgnoreCase(lang)) continue;
            if (!cat.isEmpty() && !source.category.equalsIgnoreCase(cat)) continue;
            out.add(source);
        }
        return out;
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
