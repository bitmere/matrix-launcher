package com.matrix.launcher.core;

import java.net.URI;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Android-free M3U/M3U8 parser, curated legal free-to-air source catalog, and channel filters. */
public final class IptvPlaylist {
    public static final int MAX_CHANNELS = 2500;
    public static final int MAX_PLAYLIST_BYTES = 12 * 1024 * 1024;
    public static final String ALL_ENABLED_SOURCE_ID = "__all_enabled__";
    public static final String HD_GROUP_FILTER = "__hd__";
    public static final String FAVORITES_GROUP_FILTER = "__favorites__";
    public static final String RECENT_GROUP_FILTER = "__recent__";

    private static final Pattern PAREN_RES_PATTERN = Pattern.compile("\\s*\\((\\d{3,4}[pi]|4K|UHD|FHD|QHD|HD|SD)\\)\\s*", Pattern.CASE_INSENSITIVE);
    private static final Pattern TAG_GEO_PATTERN = Pattern.compile("\\s*\\[geo[- ]?blocked]\\s*", Pattern.CASE_INSENSITIVE);
    private static final Pattern TAG_NOT_247_PATTERN = Pattern.compile("\\s*\\[not\\s+24/7]\\s*", Pattern.CASE_INSENSITIVE);
    private static final Pattern WORD_RES_PATTERN = Pattern.compile("(?i)(?:^|[\\s\\-_@/\\[(])(2160p|4k|uhd|1440p|qhd|1080[pi]|fhd|720p|576[pi]|540p|480[pi]|396p|360p|240p)(?:$|[\\s\\-_@/)\\]])");
    private static final Pattern WORD_HD_PATTERN = Pattern.compile("(?i)(?:^|[\\s\\-_@/\\[(])(hd)(?:$|[\\s\\-_@/)\\]])");
    private static final Pattern WORD_SD_PATTERN = Pattern.compile("(?i)(?:^|[\\s\\-_@/\\[(])(sd)(?:$|[\\s\\-_@/)\\]])");
    private static final Pattern MULTI_SPACE = Pattern.compile("\\s{2,}");

    public enum SortMode {
        CLARITY("clarity", "1080p+ first"),
        NAME("name", "A–Z"),
        FAVORITES("favorites", "Favorites");

        public final String prefValue;
        public final String label;

        SortMode(String prefValue, String label) {
            this.prefValue = prefValue;
            this.label = label;
        }

        public static SortMode fromPref(String raw) {
            if (raw != null) {
                for (SortMode mode : values()) {
                    if (mode.prefValue.equalsIgnoreCase(raw.trim())) return mode;
                }
            }
            return CLARITY;
        }

        public SortMode next() {
            SortMode[] all = values();
            return all[(ordinal() + 1) % all.length];
        }
    }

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
        public final String displayName;
        public final String streamUrl;
        public final String logoUrl;
        public final String group;
        public final String tvgId;
        public final String sourceId;
        public final int resolutionRank;
        public final String qualityLabel;
        public final boolean geoBlocked;
        public final boolean notAlwaysLive;
        public final String channelNumber;
        public final String userAgent;
        public final String referrer;

        public Channel(String id, String name, String streamUrl, String logoUrl,
                       String group, String tvgId, String sourceId) {
            this(id, name, streamUrl, logoUrl, group, tvgId, sourceId, "", "", "");
        }

        public Channel(String id, String name, String streamUrl, String logoUrl,
                       String group, String tvgId, String sourceId,
                       String channelNumber, String userAgent, String referrer) {
            this.id = id;
            this.name = name == null ? "" : name;
            this.streamUrl = streamUrl == null ? "" : streamUrl;
            this.logoUrl = logoUrl == null ? "" : logoUrl;
            this.group = group == null ? "General" : group;
            this.tvgId = tvgId == null ? "" : tvgId;
            this.sourceId = sourceId == null ? "" : sourceId;
            this.channelNumber = channelNumber == null ? "" : channelNumber.trim();
            this.userAgent = userAgent == null ? "" : userAgent.trim();
            this.referrer = referrer == null ? "" : referrer.trim();

            this.geoBlocked = TAG_GEO_PATTERN.matcher(this.name).find();
            this.notAlwaysLive = TAG_NOT_247_PATTERN.matcher(this.name).find();
            int rank = detectResolutionRank(this.name);
            if (rank == 0) rank = detectResolutionRank(this.tvgId);
            this.resolutionRank = rank;
            this.qualityLabel = qualityLabelForRank(rank);
            String cleaned = cleanDisplayName(this.name);
            this.displayName = cleaned.isEmpty() ? this.name : cleaned;
        }

        public boolean isCleartextHttp() {
            return streamUrl.regionMatches(true, 0, "http://", 0, 7);
        }

        public boolean isHd() {
            return resolutionRank >= 700;
        }
    }

    /** Public, community-maintained free-to-air IPTV playlists (verified HTTP 200). */
    public static final List<Source> BUILT_IN_SOURCES = Collections.unmodifiableList(Arrays.asList(
            new Source("iptv-org-tel", "Telugu",
                    "https://iptv-org.github.io/iptv/languages/tel.m3u",
                    "Free live Telugu TV channels (iptv-org)", true, "Regional", "Telugu"),
            new Source("iptv-org-pishow", "PiShow India · HD & Telugu",
                    "https://raw.githubusercontent.com/iptv-org/iptv/master/streams/in_pishow.m3u",
                    "90+ HTTPS Indian & Telugu HD news/devotional/regional streams", true, "Regional", "Multi"),
            new Source("iptv-org-doordarshan", "Doordarshan India",
                    "https://raw.githubusercontent.com/iptv-org/iptv/master/streams/in_doordarshan.m3u",
                    "DD National HD, DD News HD, DD India 1080p & regional DD", true, "Regional", "Multi"),
            new Source("samsung-in", "Samsung TV Plus · India",
                    "https://raw.githubusercontent.com/BuddyChewChew/app-m3u-generator/refs/heads/main/playlists/samsungtvplus_in.m3u",
                    "Free FAST movies, music & entertainment (India)", true, "TV & FAST", "Multi"),
            new Source("roku-all", "The Roku Channel (FAST)",
                    "https://raw.githubusercontent.com/BuddyChewChew/app-m3u-generator/refs/heads/main/playlists/roku_all.m3u",
                    "260+ free HTTPS live FAST channels from Roku", true, "TV & FAST", "English"),
            new Source("tubi-all", "Tubi Live TV (FAST)",
                    "https://raw.githubusercontent.com/BuddyChewChew/app-m3u-generator/refs/heads/main/playlists/tubi_all.m3u",
                    "175+ free HTTPS live FAST channels from Tubi", true, "TV & FAST", "English"),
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
            new Source("iptv-org-mal", "Malayalam",
                    "https://iptv-org.github.io/iptv/languages/mal.m3u",
                    "Free live Malayalam TV channels (iptv-org)", true, "Regional", "Malayalam"),
            new Source("iptv-org-kan", "Kannada",
                    "https://iptv-org.github.io/iptv/languages/kan.m3u",
                    "Free live Kannada TV channels (iptv-org)", true, "Regional", "Kannada"),
            new Source("iptv-org-ben", "Bengali",
                    "https://iptv-org.github.io/iptv/languages/ben.m3u",
                    "Free live Bengali TV channels (iptv-org)", true, "Regional", "Bengali"),
            new Source("iptv-org-mar", "Marathi",
                    "https://iptv-org.github.io/iptv/languages/mar.m3u",
                    "Free live Marathi TV channels (iptv-org)", true, "Regional", "Marathi"),
            new Source("iptv-org-series", "Series",
                    "https://iptv-org.github.io/iptv/categories/series.m3u",
                    "Free TV series & drama channels (iptv-org)", true, "Entertainment", "Multi"),
            new Source("iptv-org-classic", "Classic",
                    "https://iptv-org.github.io/iptv/categories/classic.m3u",
                    "Classic movies & retro TV (iptv-org)", true, "Movies", "Multi"),
            new Source("iptv-org-comedy", "Comedy",
                    "https://iptv-org.github.io/iptv/categories/comedy.m3u",
                    "Comedy channels (iptv-org)", true, "Entertainment", "Multi"),
            new Source("iptv-org-animation", "Animation",
                    "https://iptv-org.github.io/iptv/categories/animation.m3u",
                    "Animated series & anime channels (iptv-org)", true, "Animation", "Multi"),
            new Source("iptv-org-news", "News",
                    "https://iptv-org.github.io/iptv/categories/news.m3u",
                    "Free live news networks (iptv-org)", true, "News", "Multi"),
            new Source("iptv-org-business", "Business",
                    "https://iptv-org.github.io/iptv/categories/business.m3u",
                    "Markets, finance & business news (iptv-org)", true, "News", "Multi"),
            new Source("iptv-org-weather", "Weather",
                    "https://iptv-org.github.io/iptv/categories/weather.m3u",
                    "Live weather networks & forecasts (iptv-org)", true, "News", "Multi"),
            new Source("iptv-org-sports", "Sports",
                    "https://iptv-org.github.io/iptv/categories/sports.m3u",
                    "Free live sports streams (iptv-org)", true, "Sports", "Multi"),
            new Source("iptv-org-auto", "Auto",
                    "https://iptv-org.github.io/iptv/categories/auto.m3u",
                    "Automotive & motorsport channels (iptv-org)", true, "Sports", "Multi"),
            new Source("iptv-org-entertainment", "Entertainment",
                    "https://iptv-org.github.io/iptv/categories/entertainment.m3u",
                    "Entertainment & general TV (iptv-org)", true, "Entertainment", "Multi"),
            new Source("iptv-org-lifestyle", "Lifestyle",
                    "https://iptv-org.github.io/iptv/categories/lifestyle.m3u",
                    "Lifestyle, fashion & home channels (iptv-org)", true, "Lifestyle", "Multi"),
            new Source("iptv-org-cooking", "Cooking",
                    "https://iptv-org.github.io/iptv/categories/cooking.m3u",
                    "Food, recipe & cooking channels (iptv-org)", true, "Lifestyle", "Multi"),
            new Source("iptv-org-travel", "Travel",
                    "https://iptv-org.github.io/iptv/categories/travel.m3u",
                    "Travel & destination channels (iptv-org)", true, "Lifestyle", "Multi"),
            new Source("iptv-org-relax", "Relax",
                    "https://iptv-org.github.io/iptv/categories/relax.m3u",
                    "Ambient, nature & relaxing streams (iptv-org)", true, "Lifestyle", "Multi"),
            new Source("iptv-org-music", "Music",
                    "https://iptv-org.github.io/iptv/categories/music.m3u",
                    "Music television & live concerts (iptv-org)", true, "Music", "Multi"),
            new Source("iptv-org-kids", "Kids",
                    "https://iptv-org.github.io/iptv/categories/kids.m3u",
                    "Family & kids channels (iptv-org)", true, "Kids", "Multi"),
            new Source("iptv-org-documentary", "Documentary",
                    "https://iptv-org.github.io/iptv/categories/documentary.m3u",
                    "Science, nature & documentary channels (iptv-org)", true, "Documentary", "Multi"),
            new Source("iptv-org-science", "Science",
                    "https://iptv-org.github.io/iptv/categories/science.m3u",
                    "Space, tech & science channels (iptv-org)", true, "Documentary", "Multi"),
            new Source("iptv-org-education", "Education",
                    "https://iptv-org.github.io/iptv/categories/education.m3u",
                    "Educational & learning channels (iptv-org)", true, "Documentary", "Multi"),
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

    /** Sources enabled out of the box so Telugu, Indian HD, Movies, and FAST TV work immediately. */
    public static final Set<String> DEFAULT_ENABLED_SOURCE_IDS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "iptv-org-tel",
            "iptv-org-pishow",
            "iptv-org-doordarshan",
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
        String pendingChno = "";
        String pendingUserAgent = "";
        String pendingReferrer = "";
        boolean hasExtInf = false;

        for (String rawLine : lines) {
            String line = rawLine.trim();
            if (line.isEmpty()) continue;

            if (line.startsWith("#EXTINF:")) {
                String info = line.substring("#EXTINF:".length());
                pendingTvgId = attr(info, "tvg-id");
                pendingLogo = attr(info, "tvg-logo");
                pendingGroup = attr(info, "group-title");
                pendingChno = attr(info, "tvg-chno");
                pendingUserAgent = "";
                pendingReferrer = "";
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
            if (line.startsWith("#EXTVLCOPT:")) {
                String opt = stripDuplicateVlcOptPrefix(line);
                if (opt.regionMatches(true, 0, "http-user-agent=", 0, 16)) {
                    String ua = stripDuplicateKeyPrefix(opt.substring(16).trim(), "http-user-agent=");
                    if (!ua.isEmpty()) pendingUserAgent = ua;
                } else if (opt.regionMatches(true, 0, "http-referrer=", 0, 14)) {
                    String ref = stripDuplicateKeyPrefix(opt.substring(14).trim(), "http-referrer=");
                    if (!ref.isEmpty()) pendingReferrer = ref;
                } else if (opt.regionMatches(true, 0, "http-referer=", 0, 13)) {
                    String ref = stripDuplicateKeyPrefix(opt.substring(13).trim(), "http-referer=");
                    if (!ref.isEmpty()) pendingReferrer = ref;
                }
                continue;
            }
            if (line.startsWith("#")) continue;

            if (isDirectStreamUrl(line) && seenUrls.add(line)) {
                String name = hasExtInf && !pendingName.isEmpty() ? pendingName : fallbackName(line, channels.size() + 1);
                String id = safeSource + ":" + channels.size() + ":" + Integer.toHexString(line.hashCode());
                String group = pendingGroup.isEmpty() ? "General" : normalizeGroup(pendingGroup);
                channels.add(new Channel(id, name, line, pendingLogo, group, pendingTvgId, safeSource,
                        pendingChno, pendingUserAgent, pendingReferrer));
                if (channels.size() >= maxChannels) break;
            }
            pendingName = "";
            pendingLogo = "";
            pendingGroup = "";
            pendingTvgId = "";
            pendingChno = "";
            pendingUserAgent = "";
            pendingReferrer = "";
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

    public static List<Channel> sort(List<Channel> channels, SortMode mode, Set<String> favoriteUrls) {
        if (channels == null || channels.isEmpty()) return Collections.emptyList();
        SortMode effective = mode == null ? SortMode.CLARITY : mode;
        Set<String> favs = favoriteUrls == null ? Collections.emptySet() : favoriteUrls;
        List<Channel> out = new ArrayList<>(channels);
        Comparator<Channel> byClarity = (a, b) -> {
            int cmp = Integer.compare(b.resolutionRank, a.resolutionRank);
            if (cmp != 0) return cmp;
            cmp = a.displayName.compareToIgnoreCase(b.displayName);
            if (cmp != 0) return cmp;
            return a.name.compareToIgnoreCase(b.name);
        };
        switch (effective) {
            case NAME:
                out.sort((a, b) -> {
                    int cmp = a.displayName.compareToIgnoreCase(b.displayName);
                    if (cmp != 0) return cmp;
                    return Integer.compare(b.resolutionRank, a.resolutionRank);
                });
                break;
            case FAVORITES:
                out.sort((a, b) -> {
                    boolean af = favs.contains(a.streamUrl);
                    boolean bf = favs.contains(b.streamUrl);
                    if (af != bf) return af ? -1 : 1;
                    return byClarity.compare(a, b);
                });
                break;
            case CLARITY:
            default:
                out.sort(byClarity);
                break;
        }
        return out;
    }

    public static List<Channel> filter(List<Channel> channels, String query, String group, Set<String> favoriteUrls) {
        return filter(channels, query, group, favoriteUrls, SortMode.CLARITY, false, false);
    }

    public static List<Channel> filter(List<Channel> channels, String query, String group, Set<String> favoriteUrls,
                                       SortMode sortMode, boolean hideGeoBlocked, boolean hideCleartextHttp) {
        if (channels == null || channels.isEmpty()) return Collections.emptyList();
        String needle = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        String targetGroup = group == null ? "" : group.trim();
        boolean favoritesOnly = FAVORITES_GROUP_FILTER.equals(targetGroup);
        boolean hdOnly = HD_GROUP_FILTER.equals(targetGroup);
        Set<String> favs = favoriteUrls == null ? Collections.emptySet() : favoriteUrls;

        List<Channel> out = new ArrayList<>();
        for (Channel channel : channels) {
            if (favoritesOnly && !favs.contains(channel.streamUrl)) continue;
            if (hdOnly && !channel.isHd()) continue;
            if (!favoritesOnly && !hdOnly && !targetGroup.isEmpty() && !channel.group.equalsIgnoreCase(targetGroup)) continue;
            if (hideGeoBlocked && channel.geoBlocked) continue;
            if (hideCleartextHttp && channel.isCleartextHttp()) continue;
            if (!needle.isEmpty()) {
                String name = channel.name.toLowerCase(Locale.ROOT);
                String display = channel.displayName.toLowerCase(Locale.ROOT);
                String grp = channel.group.toLowerCase(Locale.ROOT);
                String qual = channel.qualityLabel.toLowerCase(Locale.ROOT);
                String chno = channel.channelNumber.toLowerCase(Locale.ROOT);
                if (!name.contains(needle) && !display.contains(needle) && !grp.contains(needle)
                        && !qual.contains(needle) && !chno.contains(needle)) continue;
            }
            out.add(channel);
        }
        return sort(out, sortMode, favs);
    }

    /** Returns channels matching recentUrls ordered most-recent-first (missing URLs skipped). */
    public static List<Channel> recentChannels(List<Channel> channels, List<String> recentUrls) {
        if (channels == null || channels.isEmpty() || recentUrls == null || recentUrls.isEmpty()) {
            return Collections.emptyList();
        }
        java.util.Map<String, Channel> byUrl = new java.util.HashMap<>(channels.size());
        for (Channel c : channels) {
            if (!byUrl.containsKey(c.streamUrl)) byUrl.put(c.streamUrl, c);
        }
        List<Channel> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (String url : recentUrls) {
            if (url == null || !seen.add(url)) continue;
            Channel ch = byUrl.get(url);
            if (ch != null) out.add(ch);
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

    static int detectResolutionRank(String raw) {
        if (raw == null || raw.isEmpty()) return 0;
        Matcher m = WORD_RES_PATTERN.matcher(raw);
        int best = 0;
        while (m.find()) {
            String token = m.group(1).toLowerCase(Locale.ROOT);
            int rank;
            if (token.equals("4k") || token.equals("uhd") || token.startsWith("2160")) rank = 2160;
            else if (token.equals("qhd") || token.startsWith("1440")) rank = 1440;
            else if (token.equals("fhd") || token.startsWith("1080")) rank = 1080;
            else if (token.startsWith("720")) rank = 720;
            else if (token.startsWith("576")) rank = 576;
            else if (token.startsWith("540")) rank = 540;
            else if (token.startsWith("480")) rank = 480;
            else if (token.startsWith("396")) rank = 396;
            else if (token.startsWith("360")) rank = 360;
            else if (token.startsWith("240")) rank = 240;
            else rank = 0;
            if (rank > best) best = rank;
        }
        if (best > 0) return best;
        if (WORD_HD_PATTERN.matcher(raw).find()) return 700;
        if (WORD_SD_PATTERN.matcher(raw).find()) return 300;
        return 0;
    }

    static String qualityLabelForRank(int rank) {
        if (rank >= 2160) return "4K";
        if (rank >= 1440) return "1440p";
        if (rank >= 1080) return "1080p";
        if (rank >= 720) return "720p";
        if (rank >= 700) return "HD";
        if (rank >= 576) return "576p";
        if (rank >= 540) return "540p";
        if (rank >= 480) return "480p";
        if (rank >= 396) return "396p";
        if (rank >= 360) return "360p";
        if (rank >= 300) return "SD";
        if (rank >= 240) return "240p";
        return "";
    }

    private static String cleanDisplayName(String raw) {
        if (raw == null || raw.isEmpty()) return "";
        String out = TAG_GEO_PATTERN.matcher(raw).replaceAll(" ");
        out = TAG_NOT_247_PATTERN.matcher(out).replaceAll(" ");
        out = PAREN_RES_PATTERN.matcher(out).replaceAll(" ");
        out = MULTI_SPACE.matcher(out).replaceAll(" ").trim();
        return out;
    }

    private static String stripDuplicateVlcOptPrefix(String line) {
        String opt = line;
        while (opt.regionMatches(true, 0, "#EXTVLCOPT:", 0, 11)) {
            opt = opt.substring(11).trim();
        }
        return opt;
    }

    private static String stripDuplicateKeyPrefix(String value, String keyWithEquals) {
        String out = value;
        while (out.regionMatches(true, 0, "#EXTVLCOPT:", 0, 11)) {
            out = out.substring(11).trim();
            if (out.regionMatches(true, 0, keyWithEquals, 0, keyWithEquals.length())) {
                out = out.substring(keyWithEquals.length()).trim();
            }
        }
        return out;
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
