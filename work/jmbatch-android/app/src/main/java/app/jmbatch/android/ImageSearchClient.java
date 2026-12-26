package app.jmbatch.android;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.*;
import java.net.*;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import org.json.*;

import static app.jmbatch.android.ImageMatches.*;

/** One selected image, one anonymous session. Never follow links from the response. */
final class ImageSearchClient {
    private static final String API="https://soutubot.moe/api/search", JM="https://"+JmApi.DEFAULT_API[0];
    private static final ReentrantLock serial=new ReentrantLock();
    private static final Map<String,Long> next=new HashMap<>();
    private final CookieManager cookies=new CookieManager(null,CookiePolicy.ACCEPT_ORIGINAL_SERVER);
    private final SharedPreferences paused;
    private final ImageSearchCache cache;
    private final OcrClient.Opener opener;
    private final Decoder decoder;
    private final LongSupplier clock;
    private volatile boolean cancelled;
    private volatile HttpURLConnection active;
    private Consumer<String> progress;

    interface Decoder { JSONObject decode(String data,String timestamp)throws Exception; }
    private static final class Failure extends IOException {
        Failure(String message){super(message);}
    }
    ImageSearchClient(Context a){
        this(a,new ImageSearchCache(a),url->(HttpURLConnection)url.openConnection(),
                (data,ts)->new JSONObject(Core.decrypt(data,ts,Core.API_SECRET)),
                android.os.SystemClock::elapsedRealtime);
    }
    ImageSearchClient(Context a,ImageSearchCache cache,OcrClient.Opener opener,Decoder decoder,LongSupplier clock){
        paused=a.getSharedPreferences("image_search_paused",Context.MODE_PRIVATE);
        this.cache=cache;
        this.opener=opener;
        this.decoder=decoder;
        this.clock=clock;
    }

    void cancel(){
        cancelled=true;
        HttpURLConnection current=active;
        if(current!=null)new Thread(current::disconnect,"image-search-close").start();
    }
    private void check()throws InterruptedException{
        if(cancelled||Thread.currentThread().isInterrupted())throw new InterruptedException();
    }
    private void waitFor(String site,int interval)throws InterruptedException,Failure{
        check();
        long remaining=paused.getLong(site,0)-System.currentTimeMillis();
        if(remaining>0)throw new Failure(site+" 暂停访问，请在 "+((remaining+999)/1000)+" 秒后再试");
        long wait=next.getOrDefault(site,0L)-clock.getAsLong();
        if(wait>0){
            progress.accept("等待 "+site+" 请求间隔…");
            Thread.sleep(wait);
        }
        check();
        next.put(site,clock.getAsLong()+interval);
    }
    static long retrySeconds(String value){
        if(value!=null){
            value=value.trim();
            if(value.matches("[0-9]{1,12}"))return Math.max(1,Long.parseLong(value));
            try{
                long until=ZonedDateTime.parse(value,DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli();
                return Math.max(1,(until-System.currentTimeMillis()+999)/1000);
            }catch(RuntimeException invalid){ /* Use the same default delay as Windows. */ }
        }
        return 60;
    }
    private void status(String site,int status,HttpURLConnection c)throws Failure{
        if(status==429){
            long delay=retrySeconds(c.getHeaderField("Retry-After"));
            paused.edit().putLong(site,System.currentTimeMillis()+delay*1000).apply();
            throw new Failure(site+" 限制了请求频率，请在 "+delay+" 秒后再试");
        }
        String type=Objects.toString(c.getHeaderField("Content-Type"),"");
        if(status==401||status==403||"challenge".equalsIgnoreCase(c.getHeaderField("cf-mitigated"))
                ||type.toLowerCase(Locale.ROOT).contains("text/html"))
            throw new Failure(site+" 要求验证或拒绝访问，本次搜索已停止");
        if(status==413)throw new Failure("图片太大，请裁剪后重试");
        if(status>=300&&status<400)throw new Failure(site+" 返回了意外跳转，已停止查询");
        if(status!=200)throw new Failure(site+" 暂时不可用（HTTP "+status+"）");
    }

    private JSONObject request(OcrImage image,String path,String message)throws InterruptedException,Failure{
        boolean jm=image==null;
        String site=jm?"JM":"SoutuBot";
        waitFor(site,jm?2000:5000);
        progress.accept(message);
        check();
        try{
            URL url=new URL(jm?JM+path:API);
            HttpURLConnection c=opener.open(url);
            active=c;
            try{
                check();
                c.setInstanceFollowRedirects(false);
                c.setUseCaches(false);
                c.setConnectTimeout(jm?8000:10000);
                c.setReadTimeout(jm?18000:40000);
                c.setRequestProperty("User-Agent",jm?JmApi.UA:"JM-Batch/1.1");
                String ts=Long.toString(System.currentTimeMillis()/1000);
                if(jm){
                    c.setRequestMethod("GET");
                    for(Map.Entry<String,String> h:JmApi.apiHeaders(ts,false).entrySet())
                        c.setRequestProperty(h.getKey(),h.getValue());
                    for(Map.Entry<String,List<String>> h:cookies.get(url.toURI(),Collections.emptyMap()).entrySet())
                        if(h.getKey()!=null&&!h.getValue().isEmpty())c.setRequestProperty(h.getKey(),String.join("; ",h.getValue()));
                }else image.post(c,()->cancelled,"factor","1.2","metadata_mode","display");
                check();
                status(site,c.getResponseCode(),c);
                if(jm)cookies.put(url.toURI(),c.getHeaderFields());
                ByteArrayOutputStream data=new ByteArrayOutputStream();
                try(InputStream in=c.getInputStream()){
                    byte[] buffer=new byte[16384];
                    int size;
                    while((size=in.read(buffer))!=-1){
                        check();
                        if(data.size()+size>4*1024*1024)throw new Failure(site+" 返回的内容过大，本次搜索已停止");
                        data.write(buffer,0,size);
                    }
                }
                check();
                String body=data.toString("UTF-8").trim();
                if(body.startsWith("<"))throw new Failure(site+" 返回了网页，可能需要验证，本次搜索已停止");
                JSONObject response=new JSONObject(body);
                if(!jm)return response;
                int code=response.getInt("code");
                if(code==429||code==401||code==403)status(site,code,c);
                if(code!=200)throw new Failure("JM 查询未完成，请稍后再试");
                return path.equals("/setting")?response:decoder.decode(response.getString("data"),ts);
            }finally{
                active=null;
                c.disconnect();
            }
        }catch(Failure | InterruptedException stop){throw stop;}
        catch(JSONException invalid){throw new Failure("无法解析 "+site+" 的搜索结果，请稍后再试");}
        catch(Exception error){
            check();
            throw new Failure("无法连接 "+site+"，请检查网络或稍后再试");
        }
    }

    private void verify(Result raw,Result verified)throws Exception{
        Map<String,List<Result>> terms=lookupPlan(raw);
        if(terms.isEmpty()&&raw.books.isEmpty())return;
        request(null,"/setting","正在连接 JM…");
        Set<String> checked=new HashSet<>();
        if(!raw.books.isEmpty()){
            catalogs(raw.books,verified,checked);
            if(verified.books.isEmpty())throw new Failure("未能核对章节归属，已排除未经确认的编号");
            return;
        }
        int attempt=0;
        for(String term:terms.keySet()){
            String path="/search?main_tag=0&search_query="+URLEncoder.encode(term,"UTF-8")+"&page=1&o=mr&t=a";
            JSONObject page=request(null,path,"正在用作品标题反查 JM · 第 "+(++attempt)+" 次");
            if(!page.isNull("redirect_aid"))throw new Failure("JM 返回了意外跳转，已停止反查");
            for(Result hint:terms.get(term)){
                List<Book> hits=byTitle(hint,page.getJSONArray("content"));
                if(hits.isEmpty())continue;
                verified.useTitle(hint);
                catalogs(hits,verified,checked);
                if(!verified.books.isEmpty())return;
                verified.useTitle(raw);
            }
            if(checked.size()>=MAX_BOOKS)break;
        }
        if(!checked.isEmpty())throw new Failure("未能核对章节归属，已排除未经确认的编号");
    }

    private void catalogs(List<Book> hits,Result verified,Set<String> checked)throws Exception{
        Set<String> seen=new HashSet<>();
        for(int i=0;i<hits.size()&&checked.size()<MAX_BOOKS;i++){
            Book hit=hits.get(i);
            if(seen.contains(hit.code)||!checked.add(hit.code))continue;
            JSONObject album=request(null,"/album?id="+hit.code,"正在核对 JM 章节目录 · "+(i+1)+" / "+hits.size());
            Book book=resolve(hit,album,verified.fromTitle(),seen);
            if(book!=null)verified.books.add(book);
        }
    }

    Result run(OcrImage image,Consumer<String> progress)throws InterruptedException{
        this.progress=progress;
        if(serial.isLocked())progress.accept("正在等待上一张图片处理结束…");
        serial.lockInterruptibly();
        Result result=new Result();
        result.pictureFailed=true;
        try{
            check();
            String id=ImageSearchCache.digest(image.data);
            ImageSearchCache.Entry saved=cache.read(id);
            Result raw;
            if(saved!=null){
                if(saved.complete)return saved.result;
                raw=saved.result;
            }else{
                raw=parse(request(image,"","正在通过 SoutuBot 搜图…"));
                check();
                boolean empty=raw.books.isEmpty()&&!raw.fromTitle();
                cache.write(id,raw,empty);
                if(empty)return raw;
            }
            result=raw.clues();
            verify(raw,result);
            check();
            cache.write(id,result,true);
        }catch(InterruptedException stop){throw stop;}
        catch(Failure error){result.warning=error.getMessage();}
        catch(JSONException invalid){result.warning="无法解析搜索结果，请稍后再试";}
        catch(Exception error){result.warning="查询未完成，请检查网络或稍后再试";}
        finally{serial.unlock();}
        check();
        return result;
    }
}
