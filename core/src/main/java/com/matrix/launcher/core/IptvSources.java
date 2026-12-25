package com.matrix.launcher.core;

/** Public iptv-org playlists. Each entry stays inside the launcher playlist size and channel bounds. */
public final class IptvSources {
    public static final class Source {
        public final String id;
        public final String title;
        public final String detail;
        public final String url;

        Source(String id, String title, String detail, String url) {
            this.id = id;
            this.title = title;
            this.detail = detail;
            this.url = url;
        }
    }

    public static final Source[] PUBLIC = {
        new Source("in", "India", "Public channels listed for India", "https://iptv-org.github.io/iptv/countries/in.m3u"),
        new Source("uk", "United Kingdom", "Public channels listed for the United Kingdom", "https://iptv-org.github.io/iptv/countries/uk.m3u"),
        new Source("us", "United States", "Public channels listed for the United States", "https://iptv-org.github.io/iptv/countries/us.m3u"),
        new Source("news", "News", "Public news channels", "https://iptv-org.github.io/iptv/categories/news.m3u"),
        new Source("sports", "Sports", "Public sports channels", "https://iptv-org.github.io/iptv/categories/sports.m3u"),
        new Source("kids", "Kids", "Public kids channels", "https://iptv-org.github.io/iptv/categories/kids.m3u"),
        new Source("documentary", "Documentary", "Public documentary channels", "https://iptv-org.github.io/iptv/categories/documentary.m3u"),
        new Source("music", "Music", "Public music channels", "https://iptv-org.github.io/iptv/categories/music.m3u"),
    };

    private IptvSources() {}

    public static Source match(String url) {
        if (url == null) return null;
        String trimmed = url.trim();
        for (Source source : PUBLIC) if (source.url.equals(trimmed)) return source;
        return null;
    }
}
