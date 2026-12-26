package app.jmbatch.android;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.*;
import android.net.Uri;
import android.view.*;
import android.widget.*;
import java.io.IOException;
import java.util.*;
import java.util.function.Consumer;

/** One local preview at a time. Nothing is sent until the final confirmation. */
final class ImageRegionPicker {
    final AlertDialog dialog;
    final Frame frame;
    private final Activity activity;
    private final List<Uri> sources;
    private final Map<Uri,RectF> boxes=new HashMap<>();
    private final Consumer<Map<Uri,RectF>> confirm;
    private final TextView counter,hint;
    private final Button previous,reset,next;
    private final boolean search;
    private Thread reader;
    private int index;
    private boolean finished;

    ImageRegionPicker(Activity a,List<Uri> sources,boolean search,Consumer<Map<Uri,RectF>> confirm){
        activity=a;
        this.sources=sources;
        this.search=search;
        this.confirm=confirm;
        LinearLayout body=Ui.column(a),header=new LinearLayout(a);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.addView(Ui.heading(a,"选择识别区域"),new LinearLayout.LayoutParams(0,-2,1));
        counter=Ui.text(a,"",13);
        counter.setTextColor(Ui.EMPHASIS);
        header.addView(counter);
        body.addView(header);
        frame=new Frame(a);
        frame.setTag("image-region");
        body.addView(frame,new LinearLayout.LayoutParams(-1,-2,1));
        LinearLayout info=new LinearLayout(a);
        info.setGravity(Gravity.CENTER_VERTICAL);
        hint=Ui.text(a,"",12);
        hint.setTextColor(Ui.EMPHASIS);
        info.addView(hint,new LinearLayout.LayoutParams(0,-2,1));
        reset=Ui.button(a,"整图",frame::reset);
        info.addView(reset);
        Ui.gap(body,8);
        body.addView(info);
        Ui.gap(body,12);
        dialog=Ui.modal(a,body,false,10,18);
        dialog.setCanceledOnTouchOutside(false);
        dialog.setOnCancelListener(ignored->close());
        previous=Ui.button(a,"上一张",()->load(index-1));
        next=Ui.button(a,"",this::advance);
        Ui.primary(next);
        body.addView(Ui.pair(a,next,previous,Ui.button(a,"取消",dialog::cancel)));
    }

    void close(){
        finished=true;
        if(reader!=null)reader.interrupt();
        reader=null;
        frame.show(null,null);
    }

    private boolean last(){return index==sources.size()-1;}

    void load(int position){
        if(finished||position<0||position>=sources.size())return;
        if(reader!=null)reader.interrupt();
        index=position;
        Uri uri=sources.get(index);
        frame.show(null,null);
        previous.setVisibility(index==0?View.GONE:View.VISIBLE);
        counter.setText(sources.size()>1?(index+1)+" / "+sources.size():"");
        next.setText(!last()?"下一张":search?"开始搜图":"开始识别");
        next.setEnabled(false);
        reset.setEnabled(false);
        hint.setText("正在读取图片…");
        reader=new Thread(()->{
            Thread task=Thread.currentThread();
            Bitmap decoded=null;
            try{
                decoded=OcrImage.decode(activity.getContentResolver(),uri,1500000L);
            }catch(IOException|RuntimeException|OutOfMemoryError invalid){ /* Never send an unpreviewed file. */ }
            Bitmap image=decoded;
            activity.runOnUiThread(()->{
                if(reader!=task||finished||!dialog.isShowing()||activity.isDestroyed()||activity.isFinishing()){
                    if(image!=null)image.recycle();
                    return;
                }
                reader=null;
                if(image==null){
                    boxes.remove(uri);
                    hint.setText("无法读取此图，请重新选择");
                    if(!last()||!boxes.isEmpty()){
                        next.setText(last()?"跳过并识别":"跳过");
                        next.setEnabled(true);
                    }
                    return;
                }
                RectF box=boxes.computeIfAbsent(uri,u->new RectF(0,0,1,1));
                frame.show(image,box);
                reset.setEnabled(true);
                next.setEnabled(true);
                hint.setText("拖动框选，拖动边角调整\n确认后仅上传选区至 "+(search?"SoutuBot":"识别服务"));
            });
        },"image-region-preview");
        reader.start();
    }

    private void advance(){
        if(finished||reader!=null||!next.isEnabled())return;
        if(!last()){load(index+1);return;}
        Map<Uri,RectF> selected=new LinkedHashMap<>();
        for(Uri uri:sources)if(boxes.containsKey(uri))selected.put(uri,new RectF(boxes.get(uri)));
        if(selected.isEmpty())return;
        finished=true;
        dialog.dismiss();
        confirm.accept(selected);
    }

    static final class Frame extends View {
        private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
        final RectF bounds=new RectF();
        private final RectF before=new RectF();
        private final float dp;
        private Bitmap image;
        private RectF box;
        private int horizontal,vertical;
        private float x0,y0;
        private boolean moving,dragging;

        Frame(Activity a){
            super(a);
            dp=getResources().getDisplayMetrics().density;
            setBackground(Ui.shape(a,Ui.BG,8,false));
            setClipToOutline(true);
            setContentDescription("拖动选择识别区域，拖动边角调整大小");
        }
        @Override protected void onMeasure(int w,int h){
            int screen=getResources().getDisplayMetrics().heightPixels;
            int controls=(int)(dp*(222+98*Math.max(0,getResources().getConfiguration().fontScale-1)));
            int desired=Math.min((int)Math.min(screen*.53f,480*dp),Math.max((int)(60*dp),screen-controls));
            setMeasuredDimension(MeasureSpec.getSize(w),resolveSize(desired,h));
        }
        void show(Bitmap bitmap,RectF region){
            image=bitmap;
            box=region;
            dragging=false;
            fit();
            invalidate();
        }
        void reset(){
            if(box!=null)box.set(0,0,1,1);
            dragging=false;
            invalidate();
        }
        @Override protected void onSizeChanged(int w,int h,int oldW,int oldH){fit();}
        private void fit(){
            bounds.setEmpty();
            if(image==null)return;
            float s=Math.min((getWidth()-16*dp)/image.getWidth(),(getHeight()-16*dp)/image.getHeight());
            if(s<=0)return;
            float x=(getWidth()-s*image.getWidth())/2,y=(getHeight()-s*image.getHeight())/2;
            bounds.set(x,y,getWidth()-x,getHeight()-y);
        }
        private RectF selection(){
            return new RectF(bounds.left+box.left*bounds.width(),bounds.top+box.top*bounds.height(),
                    bounds.left+box.right*bounds.width(),bounds.top+box.bottom*bounds.height());
        }
        @Override protected void onDraw(Canvas c){
            if(image==null||bounds.isEmpty())return;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Color.WHITE);
            c.drawBitmap(image,null,bounds,paint);
            RectF selected=selection();
            c.save();
            c.clipRect(bounds);
            c.clipOutRect(selected);
            c.drawColor(0x92000000);
            c.restore();
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(3*dp);paint.setColor(0x99000000);c.drawRect(selected,paint);
            paint.setStrokeWidth(1.5f*dp);paint.setColor(Color.WHITE);c.drawRect(selected,paint);
            paint.setStyle(Paint.Style.FILL);
            for(float x:new float[]{selected.left,selected.right})for(float y:new float[]{selected.top,selected.bottom}){
                paint.setColor(0xff555555);c.drawCircle(x,y,5.5f*dp,paint);
                paint.setColor(Color.WHITE);c.drawCircle(x,y,4*dp,paint);
            }
        }
        private static float clamp(float n,float low,float high){return Math.max(low,Math.min(high,n));}
        private int edge(float pos,float start,float end){
            float margin=Math.min(19*dp,(end-start)*.32f);
            return Math.abs(pos-start)<=margin?-1:Math.abs(pos-end)<=margin?1:0;
        }
        @Override public boolean onTouchEvent(MotionEvent e){
            if(image==null||bounds.isEmpty())return false;
            float px=e.getX(),py=e.getY(),w=bounds.width(),h=bounds.height();
            float x=clamp((px-bounds.left)/w,0,1),y=clamp((py-bounds.top)/h,0,1);
            switch(e.getActionMasked()){
                case MotionEvent.ACTION_DOWN:
                    if(px<bounds.left-12*dp||px>bounds.right+12*dp||py<bounds.top-12*dp||py>bounds.bottom+12*dp)return false;
                    before.set(box);x0=x;y0=y;
                    RectF s=selection(),near=new RectF(s);
                    near.inset(-19*dp,-19*dp);
                    horizontal=near.contains(px,py)?edge(px,s.left,s.right):0;
                    vertical=near.contains(px,py)?edge(py,s.top,s.bottom):0;
                    moving=horizontal==0&&vertical==0&&s.contains(px,py)&&
                            (box.width()<1||box.height()<1);
                    dragging=true;
                    getParent().requestDisallowInterceptTouchEvent(true);
                    return true;
                case MotionEvent.ACTION_CANCEL:
                case MotionEvent.ACTION_POINTER_DOWN:
                    if(dragging)box.set(before);
                    dragging=false;
                    invalidate();
                    return true;
                case MotionEvent.ACTION_MOVE:
                case MotionEvent.ACTION_UP:
                    if(!dragging)return true;
                    float dx=x-x0,dy=y-y0;
                    float minX=Math.min(1,Math.max(1f/image.getWidth(),12*dp/w));
                    float minY=Math.min(1,Math.max(1f/image.getHeight(),12*dp/h));
                    box.set(before);
                    if(moving){
                        box.offset(clamp(dx,-before.left,1-before.right),clamp(dy,-before.top,1-before.bottom));
                    }else if(horizontal!=0||vertical!=0){
                        if(horizontal<0)box.left=clamp(before.left+dx,0,before.right-minX);
                        if(horizontal>0)box.right=clamp(before.right+dx,before.left+minX,1);
                        if(vertical<0)box.top=clamp(before.top+dy,0,before.bottom-minY);
                        if(vertical>0)box.bottom=clamp(before.bottom+dy,before.top+minY,1);
                    }else if(Math.abs(dx)>=minX&&Math.abs(dy)>=minY){
                        box.set(Math.min(x0,x),Math.min(y0,y),Math.max(x0,x),Math.max(y0,y));
                    }
                    if(e.getActionMasked()==MotionEvent.ACTION_UP)dragging=false;
                    invalidate();
                    return true;
                default:return true;
            }
        }
    }
}
