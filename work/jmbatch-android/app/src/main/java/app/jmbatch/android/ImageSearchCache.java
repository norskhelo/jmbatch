package app.jmbatch.android;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import org.json.*;

import static app.jmbatch.android.ImageMatches.*;

/** A small private cache of encrypted search results. Never store the picture, URI or session. */
final class ImageSearchCache {
    private static final long TTL=7L*24*3600*1000;
    private static final String ALIAS="app.jmbatch.android.image-search.v1";
    private final SharedPreferences entries;
    private final OcrKey.Secrets keys;

    ImageSearchCache(Context a){this(a,create->OcrKey.appKey(ALIAS,create));}
    ImageSearchCache(Context a,OcrKey.Secrets keys){
        this.keys=keys;
        entries=a.getSharedPreferences("image_search_v1",Context.MODE_PRIVATE);
    }
    static String digest(byte[] image){
        try{
            // The previous key excluded other title sources and Pixiv.
            return "sources3-"+Base64.encodeToString(MessageDigest.getInstance("SHA-256").digest(image),Base64.NO_WRAP);
        }catch(java.security.NoSuchAlgorithmException unavailable){return "";}
    }

    static final class Entry {
        final Result result;
        final boolean complete;
        Entry(Result result,boolean complete){this.result=result;this.complete=complete;}
    }
    private static long time(Object value){
        try{
            String s=(String)value;
            return Long.parseLong(s.substring(0,s.indexOf('.')));
        }catch(RuntimeException invalid){return 0;}
    }

    private static JSONObject hint(Result r)throws JSONException{
        return new JSONObject().put("source",r.source).put("score",r.score).put("titles",new JSONArray(r.titles));
    }
    private static Result readHint(JSONObject data)throws JSONException{
        Result r=new Result();
        r.source=data.getString("source");
        r.score=data.getDouble("score");
        JSONArray titles=data.getJSONArray("titles");
        for(int i=0;i<titles.length();i++)r.titles.add(titles.getString(i));
        return r;
    }

    Entry read(String id){
        if(id.isEmpty()||!entries.contains(id))return null;
        try{
            String encoded=entries.getString(id,"");
            long created=time(encoded),age=System.currentTimeMillis()-created;
            if(age>=0&&age<TTL){
                String[] parts=encoded.split("\\.",3);
                Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
                cipher.init(Cipher.DECRYPT_MODE,keys.get(false),
                        new GCMParameterSpec(128,Base64.decode(parts[1],Base64.NO_WRAP)));
                cipher.updateAAD((id+created).getBytes(StandardCharsets.US_ASCII));
                byte[] plain=cipher.doFinal(Base64.decode(parts[2],Base64.NO_WRAP));
                JSONObject data=new JSONObject(new String(plain,StandardCharsets.UTF_8));
                Result r=readHint(data);
                r.illustration=data.optString("illustration");
                JSONArray more=data.getJSONArray("alternatives"),books=data.getJSONArray("books");
                for(int i=0;i<more.length();i++)r.alternatives.add(readHint(more.getJSONObject(i)));
                for(int i=0;i<books.length();i++){
                    JSONObject row=books.getJSONObject(i);
                    Book b=new Book(row.getString("id"),row.getString("name"),row.getDouble("score"));
                    b.chapters=row.getInt("count");
                    b.chapter=row.getInt("chapter");
                    b.chapterId=row.getString("photo");
                    r.books.add(b);
                }
                r.cached=true;
                return new Entry(r,data.getBoolean("complete"));
            }
        }catch(Exception unavailable){ /* A stale key or a damaged entry is a cache miss. */ }
        entries.edit().remove(id).apply();
        return null;
    }

    void write(String id,Result r,boolean complete){
        if(id.isEmpty()||r.partial||!r.warning.isEmpty())return;
        try{
            JSONArray books=new JSONArray();
            for(Book b:r.books)books.put(new JSONObject().put("id",b.code).put("name",b.title)
                    .put("score",b.score).put("count",b.chapters).put("chapter",b.chapter).put("photo",b.chapterId));
            JSONArray more=new JSONArray();
            for(Result item:r.alternatives)more.put(hint(item));
            JSONObject data=hint(r).put("books",books).put("illustration",r.illustration)
                    .put("alternatives",more).put("complete",complete);
            long now=System.currentTimeMillis();
            Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE,keys.get(true));
            cipher.updateAAD((id+now).getBytes(StandardCharsets.US_ASCII));
            byte[] bytes=cipher.doFinal(data.toString().getBytes(StandardCharsets.UTF_8));
            String value=now+"."+Base64.encodeToString(cipher.getIV(),Base64.NO_WRAP)
                    +"."+Base64.encodeToString(bytes,Base64.NO_WRAP);
            SharedPreferences.Editor editor=entries.edit();
            List<Map.Entry<String,?>> previous=new ArrayList<>(entries.getAll().entrySet());
            previous.removeIf(e->id.equals(e.getKey()));
            previous.sort(Comparator.comparingLong(e->time(e.getValue())));
            for(int i=0;i<previous.size();i++){
                Map.Entry<String,?> e=previous.get(i);
                if(previous.size()-i>=128||now-time(e.getValue())>=TTL)editor.remove(e.getKey());
            }
            editor.putString(id,value).apply();
        }catch(Exception unavailable){ /* Devices without a working keystore can still search. */ }
    }
}
