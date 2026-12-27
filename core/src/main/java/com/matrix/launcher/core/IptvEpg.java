package com.matrix.launcher.core;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;

/** Android-free XMLTV EPG model, channel-ID normalizer, timestamp parser, and feed catalog. */
public final class IptvEpg {
    public static final int MAX_PROGRAMS_PER_CHANNEL = 4;
    public static final long LOOKBACK_MS = 2L * 60L * 60L * 1000L;
    public static final long LOOKAHEAD_MS = 12L * 60L * 60L * 1000L;

    public static final String SAMSUNG_IN_EPG_URL =
            "https://raw.githubusercontent.com/matthuisman/i.mjh.nz/master/SamsungTVPlus/in.xml.gz";
    public static final String PLUTO_US_EPG_URL =
            "https://raw.githubusercontent.com/matthuisman/i.mjh.nz/master/PlutoTV/us.xml.gz";
    public static final String INDIA_IN4_EPG_URL =
            "https://epgshare01.online/epgshare01/epg_ripper_IN4.xml.gz";
    public static final String INDIA_IN1_EPG_URL =
            "https://epgshare01.online/epgshare01/epg_ripper_IN1.xml.gz";
    public static final String PLEX_US_EPG_URL =
            "https://epgshare01.online/epgshare01/epg_ripper_PLEX1.xml.gz";
    public static final String TUBI_EPG_URL =
            "https://raw.githubusercontent.com/BuddyChewChew/app-m3u-generator/refs/heads/main/playlists/tubi_epg.xml";

    public static final class Program {
        public final String title;
        public final String description;
        public final long startMs;
        public final long stopMs;

        public Program(String title, String description, long startMs, long stopMs) {
            this.title = title == null ? "" : title.trim();
            this.description = description == null ? "" : description.trim();
            this.startMs = startMs;
            this.stopMs = stopMs;
        }

        public boolean isLiveAt(long nowMs) {
            return startMs > 0 && nowMs >= startMs && (stopMs <= startMs || nowMs < stopMs);
        }

        public float progressAt(long nowMs) {
            if (startMs <= 0 || stopMs <= startMs) return 0f;
            float ratio = (float) (nowMs - startMs) / (float) (stopMs - startMs);
            if (ratio < 0f) return 0f;
            return Math.min(1f, ratio);
        }

        public String timeRange(TimeZone zone) {
            if (startMs <= 0) return "";
            SimpleDateFormat fmt = new SimpleDateFormat("HH:mm", Locale.getDefault());
            fmt.setTimeZone(zone == null ? TimeZone.getDefault() : zone);
            if (stopMs > startMs) {
                return fmt.format(new Date(startMs)) + "–" + fmt.format(new Date(stopMs));
            }
            return fmt.format(new Date(startMs));
        }
    }

    public static final class NowNext {
        public final Program now;
        public final Program next;

        public NowNext(Program now, Program next) {
            this.now = now;
            this.next = next;
        }

        public boolean isEmpty() {
            return now == null && next == null;
        }
    }

    private IptvEpg() { }

    /** Lowercases and strips optional quality suffix like "@SD" / "@HD". */
    public static String normalizeId(String raw) {
        if (raw == null) return "";
        String s = raw.trim().toLowerCase(Locale.ROOT);
        int at = s.indexOf('@');
        if (at > 0) s = s.substring(0, at);
        return s.trim();
    }

    /** Strips dots, spaces, punctuation, and "@SD/@HD" suffixes for fuzzy cross-provider matching. */
    public static String alnumKey(String raw) {
        String base = normalizeId(raw);
        if (base.isEmpty()) return "";
        StringBuilder out = new StringBuilder(base.length());
        for (int i = 0; i < base.length(); i++) {
            char c = base.charAt(i);
            if ((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')) out.append(c);
        }
        return out.toString();
    }

    /** All lookup keys (ordered from most specific to fallback) for a channel. */
    public static List<String> keysForChannel(IptvPlaylist.Channel channel) {
        if (channel == null) return Collections.emptyList();
        Set<String> keys = new LinkedHashSet<>(4);
        String exact = channel.tvgId == null ? "" : channel.tvgId.trim().toLowerCase(Locale.ROOT);
        if (!exact.isEmpty()) keys.add(exact);
        String norm = normalizeId(channel.tvgId);
        if (!norm.isEmpty()) keys.add(norm);
        String tvgAlnum = alnumKey(channel.tvgId);
        if (!tvgAlnum.isEmpty()) keys.add(tvgAlnum);
        String nameAlnum = alnumKey(channel.displayName);
        if (!nameAlnum.isEmpty()) keys.add(nameAlnum);
        return new ArrayList<>(keys);
    }

    /** Finds the currently airing and next upcoming programme for a channel. */
    public static NowNext lookup(Map<String, List<Program>> guide, IptvPlaylist.Channel channel, long nowMs) {
        if (guide == null || guide.isEmpty() || channel == null) return null;
        for (String key : keysForChannel(channel)) {
            List<Program> list = guide.get(key);
            if (list == null || list.isEmpty()) continue;
            Program live = null;
            Program upcoming = null;
            for (Program p : list) {
                if (p.title.isEmpty()) continue;
                if (p.isLiveAt(nowMs)) {
                    live = p;
                } else if (p.startMs > nowMs && upcoming == null) {
                    upcoming = p;
                }
            }
            if (live != null || upcoming != null) {
                return new NowNext(live, upcoming);
            }
        }
        return null;
    }

    /** Parses XMLTV timestamp like "20261226145142 +0000" or "202612262030 +0530" into UTC millis. */
    public static long parseXmltvTime(String raw) {
        if (raw == null) return 0L;
        String s = raw.trim();
        if (s.length() < 12) return 0L;
        try {
            int year = Integer.parseInt(s.substring(0, 4));
            int month = Integer.parseInt(s.substring(4, 6)) - 1;
            int day = Integer.parseInt(s.substring(6, 8));
            int hour = Integer.parseInt(s.substring(8, 10));
            int minute = Integer.parseInt(s.substring(10, 12));
            int second = (s.length() >= 14 && Character.isDigit(s.charAt(12)) && Character.isDigit(s.charAt(13)))
                    ? Integer.parseInt(s.substring(12, 14))
                    : 0;
            int offsetMs = 0;
            int tailIdx = s.length() >= 14 && Character.isDigit(s.charAt(12)) ? 14 : 12;
            if (s.length() > tailIdx) {
                String tail = s.substring(tailIdx).trim();
                if (tail.length() >= 5 && (tail.charAt(0) == '+' || tail.charAt(0) == '-')) {
                    int sign = tail.charAt(0) == '-' ? -1 : 1;
                    int tzH = Integer.parseInt(tail.substring(1, 3));
                    int tzM = Integer.parseInt(tail.substring(3, 5));
                    offsetMs = sign * (tzH * 60 + tzM) * 60 * 1000;
                }
            }
            Calendar cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
            cal.clear();
            cal.set(year, month, day, hour, minute, second);
            return cal.getTimeInMillis() - offsetMs;
        } catch (NumberFormatException | StringIndexOutOfBoundsException ignored) {
            return 0L;
        }
    }

    /** Extracts url-tvg or x-tvg-url from the #EXTM3U header line if present. */
    public static String extractEpgUrl(String m3uFirstLine) {
        if (m3uFirstLine == null) return "";
        String line = m3uFirstLine.trim();
        if (!line.startsWith("#EXTM3U")) return "";
        for (String key : new String[]{"url-tvg=\"", "x-tvg-url=\""}) {
            int start = line.indexOf(key);
            if (start < 0) continue;
            int valStart = start + key.length();
            int end = line.indexOf('"', valStart);
            if (end <= valStart) continue;
            String candidate = line.substring(valStart, end).trim();
            int comma = candidate.indexOf(',');
            if (comma > 0) candidate = candidate.substring(0, comma).trim();
            if (IptvPlaylist.isValidSourceUrl(candidate)) return candidate;
        }
        return "";
    }

    /** Curated verified HTTP-200 XMLTV EPG feeds for built-in sources. */
    public static List<String> defaultEpgUrlsForSource(String sourceId) {
        if (sourceId == null) return Collections.emptyList();
        switch (sourceId) {
            case "samsung-in":
                return Collections.singletonList(SAMSUNG_IN_EPG_URL);
            case "pluto-us":
                return Collections.singletonList(PLUTO_US_EPG_URL);
            case "plex-us":
                return Collections.singletonList(PLEX_US_EPG_URL);
            case "tubi-all":
                return Collections.singletonList(TUBI_EPG_URL);
            case "iptv-org-tel":
            case "iptv-org-pishow":
            case "iptv-org-doordarshan":
            case "iptv-org-hin":
            case "iptv-org-tam":
            case "iptv-org-mal":
            case "iptv-org-kan":
            case "iptv-org-ben":
            case "iptv-org-mar":
            case "iptv-org-in": {
                List<String> list = new ArrayList<>(2);
                list.add(INDIA_IN4_EPG_URL);
                list.add(INDIA_IN1_EPG_URL);
                return list;
            }
            default:
                return Collections.emptyList();
        }
    }
}
