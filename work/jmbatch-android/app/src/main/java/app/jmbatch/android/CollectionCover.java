package app.jmbatch.android;

import android.content.Context;
import android.graphics.*;
import java.util.ArrayList;
import java.util.List;

/** Bounded local preview using the same 3:4 aspect ratio as a single cover. */
final class CollectionCover {
    private static final int WIDTH=144, HEIGHT=192;

    static Bitmap load(Context context,List<LibraryStore.Entry> entries){
        List<Bitmap> images=new ArrayList<>(4);
        for(int i=0;i<Math.min(4,entries.size());i++){
            Bitmap image=LibraryCover.load(context,entries.get(i));
            if(image!=null)images.add(image);
        }
        return compose(images);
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
