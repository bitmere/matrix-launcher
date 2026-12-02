package com.matrix.launcher;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;
public class SimklMappingTest {
    @org.junit.Test public void stremioLookupRetainsSimklIdentityAndAcceptsOnlyImdbDetails()throws Exception {
        org.json.JSONObject media=new org.json.JSONObject("{\"ids\":{\"simkl_id\":42,\"tmdb\":43}}");
        assertEquals("movies:42",SimklClient.media(media,"movies").simklReference);
        assertEquals("tv:42",SimklClient.media(media,"tv").simklReference);
        assertEquals("anime:42",SimklClient.media(media,"anime").simklReference);
        assertEquals("",SimklClient.media(media,"unknown").simklReference);
        assertEquals("tt42",SimklClient.imdbIdentity(new org.json.JSONObject("{\"ids\":{\"imdb\":\"tt42\"}}")));
        assertEquals("",SimklClient.imdbIdentity(new org.json.JSONObject("{\"ids\":{\"imdb\":\"tmdb:42\"}}")));
        assertEquals("",SimklClient.imdbIdentity(null));
    }
    @Test public void nullImdbFallsBackToTmdbAndKeepsPoster()throws Exception{
        JSONObject json=new JSONObject("{\"title\":\"Example\",\"year\":2025,\"poster\":\"12/abc\",\"ids\":{\"imdb\":null,\"tmdb\":42},\"ratings\":{\"imdb\":{\"rating\":8.1}}}");
        TvFeed.Item item=SimklClient.media(json,"movies");
        assertEquals("matrix-title://meta/movie/tmdb%3A42",item.intent);
        assertEquals("https://simkl.in/posters/12/abc_m.webp",item.poster);
        assertTrue(item.portrait);
    }
    @Test public void posterOnlyListPreviewUsesItsSimklId()throws Exception{
        TvFeed.Item item=SimklClient.media(new JSONObject("{\"id\":50250,\"type\":\"anime\",\"poster\":\"83/x\"}"),"anime");
        assertEquals("matrix-title://meta/series/simkl%3A50250",item.intent);
    }
    @Test public void animeMoviesStayMoviesAndMissingIdsNeverBecomeFakeLinks()throws Exception{
        assertEquals("matrix-title://meta/movie/tt123",SimklClient.media(new JSONObject("{\"anime_type\":\"movie\",\"ids\":{\"imdb\":\"tt123\"}}"),"anime").intent);
        assertEquals("",SimklClient.media(new JSONObject("{\"title\":\"No identifier\"}"),"tv").intent);
    }
    @Test public void mixedListsResolvePerEntryTypesAndSharedMetadata()throws Exception{
        org.json.JSONArray items=new org.json.JSONArray()
            .put(new JSONObject("{\"title\":\"Mixed Movie\",\"year\":2021,\"endpoint_type\":\"movies\",\"ids\":{\"imdb\":\"tt101\",\"simkl_id\":101},\"ratings\":{\"imdb\":{\"rating\":7.9,\"votes\":100}}}"))
            .put(new JSONObject("{\"title\":\"Mixed Show\",\"year\":2023,\"type\":\"show\",\"status\":\"airing\",\"ep_count\":12,\"ids\":{\"tmdb\":202}}"));
        java.util.List<TvFeed.Item> parsed=SimklClient.mediaItems(items,"mixed",24);
        assertEquals(2,parsed.size());
        assertEquals("movies:101",parsed.get(0).simklReference);
        assertEquals("Movie",parsed.get(0).mediaType);
        assertEquals("2021\nIMDb 7.9",parsed.get(0).metadata);
        assertEquals("Series",parsed.get(1).mediaType);
        assertEquals("Airing · 12 episodes",parsed.get(1).summary);
        assertEquals("matrix-title://meta/series/tmdb%3A202",parsed.get(1).intent);
    }
    @Test public void searchPageRespectsPaginationMetadata()throws Exception{
        JSONObject page1=new JSONObject("{\"items\":[{\"title\":\"A\",\"endpoint_type\":\"movies\",\"ids\":{\"imdb\":\"tt1\"}}],\"pagination\":{\"page\":1,\"total_pages\":3}}");
        assertTrue(SimklClient.searchPage(page1,1).hasMore);
        assertFalse(SimklClient.searchPage(page1,3).hasMore);
    }
}
