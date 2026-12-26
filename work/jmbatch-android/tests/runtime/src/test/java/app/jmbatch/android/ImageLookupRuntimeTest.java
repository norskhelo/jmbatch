package app.jmbatch.android;

import android.content.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import org.json.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import static org.junit.Assert.*;
import static app.jmbatch.android.ImageMatches.*;
import static app.jmbatch.android.ImageSearchRuntimeTest.*;
import static app.jmbatch.android.OcrRuntimeTest.Fake;

/** Offline fixtures shared with the Windows checks. No filesystem photo, account or network access. */
@RunWith(RobolectricTestRunner.class)
@Config(manifest=Config.NONE,sdk={29,35})
@LooperMode(LooperMode.Mode.PAUSED)
public class ImageLookupRuntimeTest {
    private static final String A="(例大祭8) [シャングリラ (コドウ)] 魔女の蒐集便Extra (東方Project) [中国翻訳] [ページ欠落]";
    private static final String B="新サクラ大戦 設定資料集";
    private static final String C="[株式会社サイバーコネクトツー] 「Solatorobo それからCODAへ」完全設定資料集 Vol.1 -BlueSky- 電子版①";
    private static final OcrImage image=new OcrImage(new byte[]{3,4,5,6},"jpeg",80,120);
    private static final AtomicLong clock=new AtomicLong();
    private final List<Fake> sent=new ArrayList<>();
    private final Queue<Object> responses=new ArrayDeque<>();
    private ImageSearchCache cache;
    private Context app;
    private SharedPreferences prefs;

    @Before public void init()throws Exception{
        app=RuntimeEnvironment.getApplication();
        prefs=app.getSharedPreferences("image_search_v1",0);
        SecretKey key=KeyGenerator.getInstance("AES").generateKey();
        cache=new ImageSearchCache(app,create->key);
    }
    private ImageSearchClient client(){
        return new ImageSearchClient(app,cache,url->{
            assertEquals("https",url.getProtocol());
            assertTrue("Unexpected request "+url,!responses.isEmpty());
            Object response=responses.remove();
            Fake connection=new Fake(url,response instanceof Integer?(Integer)response:200,response.toString()){
                @Override public String getHeaderField(String key){return "Retry-After".equals(key)?"120":null;}
                @Override public Map<String,List<String>> getHeaderFields(){
                    return Collections.singletonMap("Set-Cookie",Collections.singletonList("test=anonymous; Path=/; Secure"));
                }
            };
            sent.add(connection);return connection;
        },(data,ts)->new JSONObject(data),()->clock.addAndGet(10000));
    }
    private Result run(Object... items)throws Exception{
        responses.addAll(Arrays.asList(items));
        Result r=client().run(image,text->{});
        assertTrue(responses.isEmpty());
        for(Fake f:sent){
            assertFalse(f.getInstanceFollowRedirects());
            assertFalse(f.getUseCaches());
            assertTrue(f.closed);
            assertNull(f.getRequestProperty("Authorization"));
        }
        return r;
    }
    private static JSONObject row(String id,String name)throws Exception{
        return new JSONObject().put("id",id).put("name",name);
    }
    private static JSONObject ok(JSONObject data)throws Exception{
        return new JSONObject().put("code",200).put("data",data.toString());
    }
    private static JSONObject setting()throws Exception{return ok(new JSONObject());}
    private static JSONObject page(JSONObject... results)throws Exception{
        return ok(new JSONObject().put("content",new JSONArray(Arrays.asList(results))));
    }
    private static JSONObject segment(JSONObject hit)throws Exception{
        return hit.getJSONArray("path_segments").getJSONObject(0);
    }
    private static JSONObject clue()throws Exception{return reply(hit("ehentai","785678",B,82.39595));}

    @Test public void publicTitleFixturesIdentifyEditions()throws Exception{
        String[][] data={{A,"魔女の蒐集便Extra","70278","[漢化][シャングリラ] 東方再錄集2 - 魔女の蒐集便Extra (東方Project)(非エロ)"},
                {B,"+新サクラ大戦 +設定資料集","180183","新サクラ大戰 設定資料集"},
                {C,"+Solatorobo +完全設定資料集 +電子版①","292971",C.replace("会社","會社")}};
        for(String[] test:data){
            JSONObject source=hit("ehentai","45678","A different name",78);
            segment(source).getJSONObject("metadata").getJSONObject("title").put("japanese_or_alias",test[0]);
            Result clue=parse(reply(source));
            assertEquals(test[1],queries(clue.titles).get(0));
            assertTrue(queries(clue.titles).size()<=3);
            JSONArray returned=new JSONArray().put(row("292970",C.replace("①","②")))
                    .put(row("292973",C.replace("Vol.1","Vol.2"))).put(row(test[2],test[3]));
            List<Book> found=byTitle(clue,returned);
            assertEquals(1,found.size());assertEquals(test[2],found.get(0).code);
        }
        assertTrue(queries(Arrays.asList("JM123456","123456")).isEmpty());
    }
    @Test public void interiorTitleFixturesAndScoreFloor()throws Exception{
        String[][] cases={{"マリサギ","マリサギ","69760","(C83) [みずたたき] マリサギ (東方)"},
                {"サボタージュ紅魔館 Sabotage Scarlet Devil Mansion","サボタージュ紅魔館","70895",
                 "【CE家族社】(C84) [石切場] サボタージュ紅魔館 (東方)"},
                {"ウチの神姫の戦闘の場合","ウチの神姫の戰鬥の場合","69584","ウチの神姫の戰鬥の場合"},
                {"月花葬","月花葬","72121","【喵玉漢化】(C80) [ふすま吃茶] 月花葬 (東方)"}};
        for(String[] item:cases){
            Result result=parse(reply(hit("ehentai","45678",item[0],50)));
            assertTrue(queries(result.titles).contains(item[1]));
            assertTrue(queries(result.titles).size()<=3);
            JSONArray hits=new JSONArray().put(row("33333","別の作品")).put(row(item[2],item[3]));
            assertEquals(item[2],byTitle(result,hits).get(0).code);
        }
        assertEquals(54.33,parse(reply(hit("ehentai","45678","ふたりでいこうよ",54.33))).score,.001);
        assertFalse(parse(reply(hit("ehentai","45678","マリサギ",54.49),hit("jmcomic","69760","",45))).fromTitle());
        assertTrue(byTitle(parse(reply(hit("ehentai","45678",cases[1][0],55))),
                new JSONArray().put(row("12345","サボタージュ紅魔館 第2巻"))).isEmpty());
        assertTrue(byTitle(parse(reply(hit("ehentai","45678","月花葬",55))),
                new JSONArray().put(row("12345","【第二卷】月花葬"))).isEmpty());
    }
    @Test public void illustrationIsOnlyADisplayResultAndSurvivesCache()throws Exception{
        String key=ImageSearchCache.digest(image.data);
        assertTrue(key.startsWith("sources3-"));
        cache.write(key.replace("sources3-","titles2-"),new Result(),true);
        JSONObject pixiv=hit("pixiv","777777","雨后小路",50);
        Result r=run(reply(pixiv,hit("danbooru","44444","画师",99),hit("ehentai","12345",B,50)));
        assertEquals("pixiv",r.source);
        assertEquals("雨后小路",r.illustration);
        assertEquals(50,r.score,.001);
        assertTrue(r.books.isEmpty()&&!r.fromTitle()&&lookupPlan(r).isEmpty());
        assertEquals(1,sent.size());
        Result again=run();
        assertTrue(again.cached);
        assertEquals(r.illustration,again.illustration);
        assertEquals("pixiv",again.source);
        assertEquals(1,sent.size());
        assertEquals("",parse(reply(hit("pixiv","77777","雨后小路",49.99))).source);
        assertEquals("pixiv",parse(reply(hit("pixiv","77777","",87))).source);
        assertEquals("ehentai",parse(reply(pixiv,hit("ehentai","12345",B,50.01))).source);
        assertEquals("1452133",parse(reply(pixiv,hit("jmcomic","1452133","",45))).books.get(0).code);
        segment(pixiv).getJSONObject("metadata").put("source",new JSONObject().put("key","nhentai"));
        assertEquals("",parse(reply(pixiv)).source);
    }
    @Test public void sourceGroupingAndSharedQueryBudget()throws Exception{
        for(String source:new String[]{"ehentai","nhentai","panda","manhuacat"}){
            assertEquals(source,parse(reply(hit(source,"33333","春日小路",50))).source);
            assertEquals("",parse(reply(hit(source,"33333","春日小路",49.99))).source);
        }
        JSONObject high=hit("nhentai","586559","Spring Lane 3 | 春日小径 第3卷 [Chinese]",55.92);
        segment(high).getJSONObject("metadata").getJSONObject("title")
                .put("japanese_or_alias","[作者] 春日小路 第3卷 [汉化]");
        Result r=parse(reply(hit("ehentai","11111","春日小路 第3卷",52.97),
                hit("manhuacat","22222","秋日书房",51),high,hit("panda","33333","春日小路 第4卷",54)));
        assertEquals("nhentai",r.source);
        assertTrue(r.titles.contains("春日小径 第3卷 [Chinese]"));
        assertEquals(2,r.alternatives.size());
        assertEquals(Arrays.asList("+春日小路 +第3卷","+春日小路 +第4卷","秋日书房"),
                new ArrayList<>(lookupPlan(r).keySet()));
        assertTrue(r.books.isEmpty());
    }
    @Test public void translatedCopiesKeepBareVolumeNumbers()throws Exception{
        JSONObject nh=hit("nhentai","33333","Storm Diary 3 | 恶劣天气日记 3",55.92);
        segment(nh).getJSONObject("metadata").getJSONObject("title")
                .put("japanese_or_alias","[作者] 悪天候の日記 3 [翻译]");
        Result r=parse(reply(nh,hit("panda","22222","惡天候の日記 3",52.97)));
        assertTrue(r.alternatives.isEmpty());
        assertEquals("nhentai",r.source);
        assertEquals(Arrays.asList("+悪天候の日記 +3","+惡天候の日記 +3","+恶劣天气日记 +3"),
                new ArrayList<>(lookupPlan(r).keySet()));
        JSONArray records=new JSONArray().put(row("11111","惡天候の日記 30"))
                .put(row("22222","惡天候の日記 3")).put(row("33333","Storm Diary 30"));
        List<Book> hits=byTitle(r,records);
        assertEquals(1,hits.size());
        assertEquals("22222",hits.get(0).code);
    }
    @Test public void rejectedCatalogAllowsNextTitleWithinSharedLimit()throws Exception{
        Result r=run(reply(hit("nhentai","11111","春日书房",78),hit("manhuacat","22222","星空书房",58)),
                setting(),page(row("45678","春日书房")),ok(album("99999","其他作品")),
                page(row("45678","星空书房"),row("12345","星空书房")),ok(album("12345","星空书房")));
        assertEquals("",r.warning);
        assertEquals("漫画猫",r.sourceName());
        assertEquals(58,r.score,.001);
        assertEquals("12345",r.books.get(0).code);
        assertEquals(6,sent.size());
        assertEquals("/album?id=12345",sent.get(5).getURL().getFile());
    }
    @Test public void catalogLimitIsSharedAcrossWorks()throws Exception{
        JSONObject wrong=ok(album("99999","其他作品"));
        Result r=run(reply(hit("panda","11111","春日书房",78),hit("nhentai","22222","星空书房",58)),
                setting(),page(row("12341","春日书房"),row("12342","春日书房")),wrong,wrong,
                page(row("12343","星空书房"),row("12344","星空书房"),row("12345","星空书房"),
                        row("12346","星空书房")),wrong,wrong,wrong);
        assertTrue(r.books.isEmpty());
        assertTrue(r.warning.contains("章节归属"));
        assertEquals(9,sent.size());
        assertEquals("/album?id=12345",sent.get(8).getURL().getFile());
    }
    @Test public void nextWorkUsedAfterNoMatchAndSurvivesInterruptedLookup()throws Exception{
        Result r=run(reply(hit("nhentai","586559","春日书房",78),hit("panda","77777","星空书房",58)),setting(),403);
        assertTrue(r.warning.contains("拒绝访问"));
        assertEquals(3,sent.size());
        r=run(setting(),page(),page(row("12345","星空书房")),ok(album("12345","星空书房")));
        assertEquals("",r.warning);
        assertEquals("Panda",r.sourceName());
        assertEquals("12345",r.books.get(0).code);
        assertEquals(58,r.score,.001);
        assertEquals(7,sent.size());
        assertTrue(URLDecoder.decode(sent.get(4).getURL().getFile(),"UTF-8").contains("search_query=春日书房"));
        assertTrue(URLDecoder.decode(sent.get(5).getURL().getFile(),"UTF-8").contains("search_query=星空书房"));
        assertEquals("panda",run().source);
        assertEquals(7,sent.size());
    }
    @Test public void directFirstDedupAndThresholds()throws Exception{
        JSONObject conflict=hit("jmcomic","111111","JM55555",99);
        segment(conflict).put("source_url","https://example.org/album/222222");
        Result r=parse(reply(conflict,hit("pixiv","777777","JM888888",92),hit("ehentai","45678",B,49.99),
                hit("jmcomic","237291","JM123456",25.2),hit("jmcomic","345678","",44.99)));
        assertTrue(r.books.isEmpty()&&!r.fromTitle());
        assertTrue(parse(reply(hit("ehentai","45678",B,70))).fromTitle());
        r=parse(reply(hit("ehentai","777777",B,96),hit("jmcomic","496944","",67),
                hit("jmcomic","127099","",73.99),hit("jmcomic","496944","",90.14)));
        assertFalse(r.fromTitle());
        assertEquals(2,r.books.size());assertEquals("496944",r.books.get(0).code);
        assertEquals(90.14,r.books.get(0).score,0.001);
    }
    @Test public void pageNumberNeverBecomesChapterAndConflictsStayUnknown()throws Exception{
        JSONObject h=hit("jmcomic","127099","",73.99);
        segment(h).put("page_no",11).put("chapter_no","9").put("chapter_url","https://18comic.vip/photo/131012");
        JSONObject book=album("127099","示例","127099","127429","128000","128001","128002","128003","128004","128005","131012");
        Book raw=parse(reply(h)).books.get(0);
        Book b=resolve(raw,book,false,new HashSet<>());
        assertEquals(9,b.chapter);assertEquals("131012",b.chapterId);
        assertEquals(0,resolve(raw,book,true,new HashSet<>()).chapter);
        assertEquals(0,resolve(new Book("127099","",73.99),book,false,new HashSet<>()).chapter);
        segment(h).put("chapter_no","8");
        assertEquals(0,resolve(parse(reply(h)).books.get(0),book,false,new HashSet<>()).chapter);
        assertNull(resolve(raw,album("127099","示例","123456"),false,new HashSet<>()));
        assertNull(resolve(raw,album("127099","示例","127099","127099"),false,new HashSet<>()));
        assertNull(resolve(raw,album("555555","示例","127099"),false,new HashSet<>()));
    }
    @Test public void anonymousSearchAndCatalogOncePerWork()throws Exception{
        JSONObject h=hit("jmcomic","1452134","示例作品",91.23);
        Result result=run(reply(h,hit("jmcomic","1452133","示例作品",90)),setting(),
                ok(album("1452134","示例作品","1452133","1452134","1333333")));
        assertEquals("",result.warning);
        assertEquals(1,result.books.size());
        Book b=result.books.get(0);
        assertEquals("1452133",b.code);assertEquals(2,b.chapter);assertEquals(3,b.chapters);
        assertEquals(3,sent.size());
        Fake post=sent.get(0);
        assertEquals("POST",post.getRequestMethod());
        assertEquals("https://soutubot.moe/api/search",post.getURL().toString());
        assertTrue(post.form().contains("filename=\"image.jpeg\""));
        assertTrue(post.form().contains("name=\"factor\"\r\n\r\n1.2"));
        assertTrue(post.form().contains("name=\"metadata_mode\"\r\n\r\ndisplay"));
        assertNull(post.getRequestProperty("Cookie"));
        assertNull(post.getRequestProperty("token"));
        assertEquals("/setting",sent.get(1).getURL().getPath());
        assertEquals("GET",sent.get(1).getRequestMethod());
        assertEquals("/album?id=1452134",sent.get(2).getURL().getFile());
        assertEquals(JmApi.DEFAULT_API[0],sent.get(2).getURL().getHost());
        assertTrue(sent.get(2).getRequestProperty("Cookie").contains("test=anonymous"));
        assertEquals(0,sent.get(2).request.size());
        Result cached=run();assertTrue(cached.cached);
        assertEquals("1452134",cached.books.get(0).chapterId);
        assertEquals(3,sent.size());
        assertFalse(prefs.getAll().toString().contains("示例作品"));
    }
    @Test public void titleAndRetryOnlyFailedCatalogStage()throws Exception{
        Result r=run(clue(),setting(),403);
        assertTrue(r.warning.contains("拒绝访问"));assertTrue(r.books.isEmpty());
        assertTrue(r.fromTitle());assertEquals(3,sent.size());
        assertFalse(prefs.getAll().toString().contains(B));
        Result second=run(setting(),page(row("180183","新サクラ大戰 設定資料集")),ok(album("180183",B)));
        assertEquals("",second.warning);
        assertEquals(6,sent.size());
        assertEquals("/setting",sent.get(3).getURL().getFile());
        assertTrue(URLDecoder.decode(sent.get(4).getURL().getFile(),"UTF-8")
                .contains("search_query=+新サクラ大戦 +設定資料集"));
        assertEquals("180183",second.books.get(0).code);
        assertTrue(second.fromTitle()&&!second.cached);
        assertTrue(run().cached);
        assertEquals(6,sent.size());
    }
    @Test public void limitsPersistAndNoRequestAfterDeniedChapter()throws Exception{
        Result r=run(reply(hit("jmcomic","1452134","",88),hit("jmcomic","12345","",73)),setting(),429);
        assertTrue(r.books.isEmpty());
        assertTrue(r.warning.contains("120 秒"));assertEquals(3,sent.size());
        assertTrue(run().warning.contains("暂停访问"));
        assertEquals(3,sent.size());
        assertEquals(60,ImageSearchClient.retrySeconds(null));
        assertEquals(1,ImageSearchClient.retrySeconds("Thu, 1 Jan 1970 00:00:00 GMT"));
    }
    @Test public void stopsOnChallengeRedirectOrUnsupportedPayload()throws Exception{
        for(Object data:new Object[]{302,401,403,"<html>","{}",413}){
            Result r=run(data);assertFalse(r.warning.isEmpty());assertTrue(r.books.isEmpty());
        }
        assertEquals(6,sent.size());
        Result r=run(clue(),setting(),ok(new JSONObject().put("redirect_aid","111111")));
        assertTrue(r.warning.contains("意外跳转"));assertTrue(r.books.isEmpty());
        assertEquals(9,sent.size());
    }
    @Test public void emptyPartialAndBadCache()throws Exception{
        assertTrue(run(reply().put("partial",true)).partial);
        assertTrue(prefs.getAll().isEmpty());
        assertTrue(run(reply()).books.isEmpty());
        assertTrue(run().cached);
        String id=ImageSearchCache.digest(image.data);
        String contents=prefs.getString(id,"");
        prefs.edit().putString(id,"1000"+contents.substring(contents.indexOf('.'))).commit();
        assertNull(cache.read(id));
        prefs.edit().putString(id,"invalid").commit();
        assertNull(cache.read(id));
        assertEquals(2,sent.size());
    }
    @Test public void cancelledClientDoesNotSend()throws Exception{
        ImageSearchClient job=client();job.cancel();
        try{job.run(image,value->{});fail();}
        catch(InterruptedException expected){assertTrue(sent.isEmpty());}
    }
}
