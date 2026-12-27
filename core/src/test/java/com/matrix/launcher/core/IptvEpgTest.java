package com.matrix.launcher.core;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class IptvEpgTest {
    @Test
    public void parsesXmltvTimestampsAndTimezones() {
        long utc = IptvEpg.parseXmltvTime("20261226145142 +0000");
        long ist = IptvEpg.parseXmltvTime("20261226202142 +0530");
        assertTrue(utc > 0L);
        assertEquals(utc, ist);
        assertEquals(0L, IptvEpg.parseXmltvTime("invalid"));
    }

    @Test
    public void extractsUrlTvgHeaderAndNormalizesIds() {
        String header = "#EXTM3U url-tvg=\"https://raw.githubusercontent.com/matthuisman/i.mjh.nz/master/SamsungTVPlus/in.xml.gz\"";
        assertEquals(
                "https://raw.githubusercontent.com/matthuisman/i.mjh.nz/master/SamsungTVPlus/in.xml.gz",
                IptvEpg.extractEpgUrl(header));
        assertEquals("abnandhrajyotiin", IptvEpg.alnumKey("ABNAndhraJyoti.in@SD"));
        assertEquals("abnandhrajyotiin", IptvEpg.alnumKey("ABN.Andhra.Jyoti.in"));
        assertEquals("abnandhrajyoti.in", IptvEpg.normalizeId("ABNAndhraJyoti.in@SD"));
    }

    @Test
    public void looksUpNowNextViaExactAndAlnumFallback() {
        long start = IptvEpg.parseXmltvTime("20261226140000 +0000");
        long mid = IptvEpg.parseXmltvTime("20261226150000 +0000");
        long end = IptvEpg.parseXmltvTime("20261226160000 +0000");
        long now = IptvEpg.parseXmltvTime("20261226143000 +0000");

        IptvEpg.Program live = new IptvEpg.Program("Rangeela", "Classic movie", start, mid);
        IptvEpg.Program next = new IptvEpg.Program("Prime News", "Evening bulletin", mid, end);
        assertTrue(live.isLiveAt(now));
        assertFalse(next.isLiveAt(now));
        assertEquals(0.5f, live.progressAt(now), 0.01f);
        assertEquals("14:00–15:00", live.timeRange(TimeZone.getTimeZone("UTC")));

        Map<String, List<IptvEpg.Program>> guide = new HashMap<>();
        guide.put("abnandhrajyotiin", Arrays.asList(live, next));

        IptvPlaylist.Channel ch = new IptvPlaylist.Channel(
                "1", "ABN Andhra Jyoti", "https://example.com/abn.m3u8", "", "News",
                "ABN.Andhra.Jyoti.in@HD", "iptv-org-tel");
        IptvEpg.NowNext result = IptvEpg.lookup(guide, ch, now);
        assertNotNull(result);
        assertEquals("Rangeela", result.now.title);
        assertEquals("Prime News", result.next.title);

        assertFalse(IptvEpg.defaultEpgUrlsForSource("samsung-in").isEmpty());
        assertFalse(IptvEpg.defaultEpgUrlsForSource("iptv-org-tel").isEmpty());
        assertFalse(IptvEpg.defaultEpgUrlsForSource("iptv-org-pishow").isEmpty());
        assertFalse(IptvEpg.defaultEpgUrlsForSource("iptv-org-doordarshan").isEmpty());
        assertFalse(IptvEpg.defaultEpgUrlsForSource("tubi-all").isEmpty());
        assertEquals(Collections.emptyList(), IptvEpg.defaultEpgUrlsForSource("unknown-source"));
    }
}
