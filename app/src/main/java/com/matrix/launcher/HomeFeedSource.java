package com.matrix.launcher;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

/** Account-gated feed assembly. Selected list IDs remain usable outside the current index page. */
final class HomeFeedSource {
    /** Fetch seam for tests: production uses the real SimklClient. */
    interface FeedFetcher {
        Map<String,TvFeed.Row> libraryPreviews(String type, List<String> statuses) throws Exception;
        JSONObject list(String id, int page) throws Exception;
    }

    /** Bounded pool for the feed fetches (D-13). Daemon threads, so a
     * stalled feed can never hold the process open; four workers bound
     * the fan-out (sections + pins are a handful of calls). The pool is
     * shared across Home loads; tasks from one load never wait on
     * simklGate, which only the calling thread holds. */
    private static final ExecutorService FEED_POOL = Executors.newFixedThreadPool(4, r -> {
        Thread thread = new Thread(r, "simkl-feed");
        thread.setDaemon(true);
        return thread;
    });

    static void append(TvFeed.Result result,android.content.SharedPreferences prefs,SimklClient simkl)throws Exception{
        append(result, prefs, new FeedFetcher() {
            @Override public Map<String,TvFeed.Row> libraryPreviews(String type, List<String> statuses) throws Exception {
                return simkl.libraryPreviews(type, statuses);
            }
            @Override public JSONObject list(String id, int page) throws Exception { return simkl.list(id, page); }
        });
    }

    /** One fetch per library type, plus one per pin, on the shared pool.
     * Assemble results in section order followed by sorted pins, regardless of
     * which requests complete first. One failure leaves other results usable. */
    static void append(TvFeed.Result result,android.content.SharedPreferences prefs,FeedFetcher fetcher)throws Exception{
        Map<String,List<String>> statusesByType=new LinkedHashMap<>();
        Map<String,String> sectionTitles=new LinkedHashMap<>();
        Set<String> enabled=new HashSet<>(prefs.getStringSet(MatrixPrefs.SIMKL_SECTIONS,new HashSet<>(SimklClient.DEFAULT_SECTIONS)));
        for(String[] section:HomeSections.LIBRARY){
            if(!enabled.contains(section[0]))continue;
            String[] parts=section[0].split(":");
            statusesByType.computeIfAbsent(parts[0], ignored -> new ArrayList<>()).add(parts[1]);
            sectionTitles.put(section[0],section[1]);
        }
        List<Callable<Map<String,TvFeed.Row>>> jobs=new ArrayList<>();
        for(Map.Entry<String,List<String>> entry:statusesByType.entrySet()){
            String type=entry.getKey();
            List<String> statuses=entry.getValue();
            jobs.add(() -> {
                Map<String,TvFeed.Row> rows=new HashMap<>();
                for(Map.Entry<String,TvFeed.Row> preview:fetcher.libraryPreviews(type,statuses).entrySet()){
                    String key=type+":"+preview.getKey();
                    String title=sectionTitles.get(key);
                    if(title!=null)rows.put(key,HomeSections.preview("SIMKL · "+title,preview.getValue(),"simkl-library:"+key));
                }
                return rows;
            });
        }
        Set<String> pins=new TreeSet<>(prefs.getStringSet(MatrixPrefs.SIMKL_PINS,Collections.emptySet()));
        for(String id:pins){
            jobs.add(() -> {
                JSONObject opened=fetcher.list(id,1);
                TvFeed.Row full=new TvFeed.Row("SIMKL · "+opened.optString("name","Custom list"));JSONArray items=opened.optJSONArray("items");
                full.items.addAll(SimklClient.mediaItems(items,opened.optString("media_type"),HomeSections.PREVIEW_ITEMS));
                String key="simkl-list:"+id;
                return Collections.singletonMap(key,HomeSections.preview(full.title,full,key));
            });
        }
        List<Future<Map<String,TvFeed.Row>>> futures=new ArrayList<>();
        for(Callable<Map<String,TvFeed.Row>> job:jobs)futures.add(FEED_POOL.submit(job));
        Map<String,TvFeed.Row> completed=new HashMap<>();
        for(Future<Map<String,TvFeed.Row>> future:futures){
            try {
                completed.putAll(future.get(15, TimeUnit.SECONDS));
            } catch(ExecutionException | CancellationException | TimeoutException failed) {
                future.cancel(true);
                simklStatus(result, MatrixAccountsRepositoryKt.friendlySimklHomeStatus(failed));
            } catch(InterruptedException interrupted) {
                for (Future<?> pending : futures) pending.cancel(true);
                Thread.currentThread().interrupt();
                throw interrupted;
            }
        }
        List<TvFeed.Row> added=new ArrayList<>();
        for(String key:sectionTitles.keySet())if(completed.containsKey(key))added.add(completed.get(key));
        for(String id:pins){
            TvFeed.Row row=completed.get("simkl-list:"+id);
            if(row!=null)added.add(row);
        }
        int at=0;while(at<result.rows.size() && result.rows.get(at).title.startsWith("Nuvio"))at++;
        result.rows.addAll(at,added);
    }
    private static void simklStatus(TvFeed.Result result,String message){if(!result.status.contains(message))result.status+=" · SIMKL: "+message;}
}
