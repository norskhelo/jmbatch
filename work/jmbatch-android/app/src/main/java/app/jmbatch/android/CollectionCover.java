package app.jmbatch.android;

import android.content.Context;
import android.graphics.*;
import java.io.ByteArrayOutputStream;
import java.util.*;
import org.json.JSONArray;
import org.json.JSONObject;

/** Bounded local preview using the same 3:4 aspect ratio as a single cover. */
final class CollectionCover {
    private static final int WIDTH=144, HEIGHT=192;

    static void forget(Context context,String folder){
        LibraryCover.cache(context).forget("collection\n"+folder);
    }

    static Bitmap load(Context context,String folder,List<LibraryStore.Entry> entries){
        if(entries.isEmpty())return compose(Collections.emptyList());
        CoverDiskCache disk=LibraryCover.cache(context);
        String key="collection\n"+folder;
        List<LibraryStore.Entry> members=entries.subList(0,Math.min(4,entries.size()));
        JSONArray sources=new JSONArray();
        for(LibraryStore.Entry entry:members)sources.put(entry.format+"\n"+entry.uri);
        Bitmap cached=restore(context,disk,key,sources);
        if(cached!=null)return cached;

        // Resolve members outside the cache lock. Never save a partial mosaic
        // when a document provider is temporarily unavailable.
        Map<String,String> verified=new LinkedHashMap<>();
        List<Bitmap> images=new ArrayList<>(4);
        for(LibraryStore.Entry entry:members){
            Bitmap image=LibraryCover.load(context,entry,verified);
            if(image!=null)images.add(image);
        }
        Bitmap preview=compose(images);
        if(images.size()!=members.size())return preview;
        for(LibraryStore.Entry entry:members)if(!verified.containsKey(entry.uri))return preview;
        try{
            JSONObject version=new JSONObject().put("members",sources).put("files",new JSONObject(verified));
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();
            if(preview.compress(Bitmap.CompressFormat.PNG,100,bytes))disk.remember(key,version.toString(),bytes.toByteArray());
        }catch(Exception|OutOfMemoryError ignored){ /* The in-memory preview is still usable. */ }
        return preview;
    }

    private static Bitmap restore(Context context,CoverDiskCache disk,String key,JSONArray sources){
        try{
            CoverDiskCache.Snapshot saved=disk.peek(key);
            if(saved==null)return null;
            JSONObject version=new JSONObject(saved.source);
            if(!sources.toString().equals(version.getJSONArray("members").toString()))return null;
            JSONObject files=version.getJSONObject("files");
            for(Iterator<String> it=files.keys();it.hasNext();){
                String uri=it.next();
                if(!files.getString(uri).equals(LibraryCover.stamp(context,uri)))return null;
            }
            BitmapFactory.Options bounds=new BitmapFactory.Options();
            bounds.inJustDecodeBounds=true;
            BitmapFactory.decodeByteArray(saved.image,0,saved.image.length,bounds);
            if(bounds.outWidth!=WIDTH||bounds.outHeight!=HEIGHT)return null;
            Bitmap image=BitmapFactory.decodeByteArray(saved.image,0,saved.image.length);
            if(image!=null)disk.file(key).setLastModified(System.currentTimeMillis());
            return image;
        }catch(Exception|OutOfMemoryError ignored){return null;}
    }

    static Bitmap compose(List<Bitmap> images){
        Bitmap result=Bitmap.createBitmap(WIDTH,HEIGHT,Bitmap.Config.ARGB_8888);
        Canvas canvas=new Canvas(result);
        Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
        canvas.drawColor(0xffe8edf1);
        if(images.isEmpty()){
            paint.setColor(0xff8da4b5);
            canvas.drawRoundRect(40,72,70,90,4,4,paint);
            canvas.drawRoundRect(40,78,104,120,4,4,paint);
            paint.setColor(0xffa6bac9);
            canvas.drawRoundRect(40,84,104,120,4,4,paint);
            return result;
        }
        for(int i=0;i<images.size();i++){
            Rect cell=slot(images.size(),i);
            Bitmap image=images.get(i);
            float scale=Math.max((float)cell.width()/image.getWidth(),(float)cell.height()/image.getHeight());
            float w=image.getWidth()*scale/2,h=image.getHeight()*scale/2;
            float cx=cell.exactCenterX(),cy=cell.exactCenterY();
            int saved=canvas.save();
            canvas.clipRect(cell);
            canvas.drawBitmap(image,null,new RectF(cx-w,cy-h,cx+w,cy+h),paint);
            canvas.restoreToCount(saved);
        }
        return result;
    }

    private static Rect slot(int count,int i){
        if(count==1)return new Rect(0,0,WIDTH,HEIGHT);
        if(count==2)return new Rect(i*WIDTH/2,0,(i+1)*WIDTH/2,HEIGHT);
        if(count==3){
            if(i==0)return new Rect(0,0,WIDTH/2,HEIGHT);
            return new Rect(WIDTH/2,(i-1)*HEIGHT/2,WIDTH,i*HEIGHT/2);
        }
        int x=(i%2)*WIDTH/2,y=(i/2)*HEIGHT/2;
        return new Rect(x,y,x+WIDTH/2,y+HEIGHT/2);
    }
}
