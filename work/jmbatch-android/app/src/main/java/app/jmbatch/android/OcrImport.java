package app.jmbatch.android;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.graphics.RectF;
import android.view.*;
import android.widget.*;
import java.io.IOException;
import java.util.*;

/** A short-lived import session owned by one Add dialog. */
final class OcrImport {
    static final int PICK=7142;
    private final Activity a;
    private final EditText input;
    AlertDialog owner;
    private AlertDialog overlay;
    private OcrReview review;
    private OcrClient running;
    private ImageSearchClient search;
    PopupWindow modes;
    private Thread worker;
    private boolean closed;
    boolean picking,searchPick;

    OcrImport(Activity a,EditText input) { this.a=a; this.input=input; }

    View inputRow() {
        LinearLayout row=new LinearLayout(a);
        row.setGravity(Gravity.CENTER_VERTICAL);
        // Let small edits grow as before, but keep the actions visible after large imports.
        ScrollView box=new ScrollView(a) {
            @Override protected void onMeasure(int w,int h) {
                int cap=getResources().getDisplayMetrics().heightPixels/4;
                if(MeasureSpec.getMode(h)!=MeasureSpec.UNSPECIFIED) cap=Math.min(cap,MeasureSpec.getSize(h));
                super.onMeasure(w,MeasureSpec.makeMeasureSpec(cap,MeasureSpec.AT_MOST));
            }
        };
        // Keep the outline stationary when the user scrolls a long list of IDs.
        box.setBackground(Ui.shape(a,Ui.BG,8,true));
        box.setClipToOutline(true);
        input.setBackground(null);
        box.addView(input);
        row.addView(box,new LinearLayout.LayoutParams(0,-2,1));
        ImageButton pick=new ImageButton(a);
        pick.setImageDrawable(Ui.icon(a,"image"));
        pick.setScaleType(ImageView.ScaleType.CENTER);
        pick.setBackground(Ui.actionBackground(a));
        pick.setOnClickListener(v->{
            if(picking || closed || running!=null || search!=null || modes!=null && modes.isShowing())return;
            modes=ImageSearchUi.modes(a,v,this::select);
        });
        pick.setContentDescription("选择识别模式");
        pick.setTooltipText("选择识别模式");
        int size=Ui.controlHeight(input);
        int inset=Math.max(0,(size-Ui.dp(a,20))/2);
        pick.setPadding(inset,inset,inset,inset);
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(size,size);
        p.leftMargin=Ui.dp(a,8);
        row.addView(pick,p);
        row.setMinimumHeight(Ui.dp(a,44));
        row.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
            android.graphics.Rect hit=new android.graphics.Rect();
            pick.getHitRect(hit);
            int extra=Math.max(0,(Ui.dp(a,44)-hit.height())/2);
            hit.inset(-Math.min(extra,Ui.dp(a,8)),-extra);
            row.setTouchDelegate(new TouchDelegate(hit,pick));
        });
        return row;
    }

    private void select(boolean imageSearch) {
        if(picking || closed || running!=null || search!=null) return;
        searchPick=imageSearch;
        picking=true;
        if(!ImagePicker.open(a,PICK,!imageSearch)) {
            picking=false;
            message("无法打开图片选择器");
        }
    }

    void onPicked(int result, Intent data) {
        if(!picking || closed) return;
        picking=false;
        if(result!=Activity.RESULT_OK || data==null) return;
        Set<Uri> selected=new LinkedHashSet<>();
        ClipData clip=data.getClipData();
        if(clip!=null) for(int i=0;i<clip.getItemCount();i++) selected.add(clip.getItemAt(i).getUri());
        if(data.getData()!=null) selected.add(data.getData());
        selected.removeIf(u->u==null || !"content".equals(u.getScheme()));
        if(selected.isEmpty()) { message("未读取到图片，请重新选择"); return; }
        if(searchPick&&selected.size()!=1){message("以图搜本每次请选择一张图片");return;}
        boolean lookup=searchPick;
        ImageRegionPicker picker=new ImageRegionPicker(a,new ArrayList<>(selected),lookup,areas->{
            if(closed||a.isFinishing()||a.isDestroyed())return;
            if(lookup){
                Uri uri=areas.keySet().iterator().next();
                startSearch(uri,new ImageSearchClient(a),areas.get(uri));
            }else{
                OcrKey key=new OcrKey(a);
                start(new ArrayList<>(areas.keySet()),new OcrClient(key.enabled()?key::read:null),areas);
            }
        });
        present(picker.dialog,picker::close);
        picker.load(0);
    }

    private void present(AlertDialog d) {
        present(d,null);
    }

    private void present(AlertDialog d,Runnable cleanup) {
        if(owner!=null) owner.hide();
        overlay=d;
        d.setOnDismissListener(ignored->{
            if(cleanup!=null)cleanup.run();
            if(overlay!=d) return;
            overlay=null;
            if(review!=null && review.dialog==d) review=null;
            if(!closed && owner!=null && !a.isFinishing() && !a.isDestroyed()) owner.show();
        });
        d.show();
    }

    void startSearch(Uri uri,ImageSearchClient client){
        startSearch(uri,client,null);
    }

    private void startSearch(Uri uri,ImageSearchClient client,RectF area){
        if(closed || running!=null || search!=null)return;
        search=client;
        TextView status=OcrSettings.note(a,"正在读取图片…");
        AlertDialog d=ImageSearchUi.progress(a,status,this::cancel);
        present(d);
        worker=new Thread(()->{
            ImageMatches.Result result;
            try{
                OcrImage image=OcrImage.read(a.getContentResolver(),uri,area);
                result=client.run(image,s->a.runOnUiThread(()->{
                    if(search==client)status.setText(s);
                }));
            }catch(InterruptedException cancelled){return;}
            catch(IOException | RuntimeException | OutOfMemoryError invalid){
                result=new ImageMatches.Result();
                result.pictureFailed=true;
                result.warning="无法处理图片，请裁剪或更换图片";
            }
            final ImageMatches.Result reply=result;
            a.runOnUiThread(()->{
                if(search!=client || closed || a.isFinishing() || a.isDestroyed())return;
                search=null;
                worker=null;
                d.dismiss();
                showSearchResults(reply);
            });
        },"image-search");
        worker.start();
    }

    void showSearchResults(ImageMatches.Result result){
        present(ImageSearchUi.review(a,input,result,()->select(true)));
    }

    void start(List<Uri> images,OcrClient client) {
        start(images,client,Collections.emptyMap());
    }

    private void start(List<Uri> images,OcrClient client,Map<Uri,RectF> areas) {
        if(closed || running!=null || search!=null) return;
        running=client;
        LinearLayout body=Ui.column(a);
        body.addView(Ui.heading(a,"正在识别编号"));
        TextView status=OcrSettings.note(a,"正在读取图片…");
        body.addView(status);
        Ui.gap(body,12);
        ProgressBar progress=new ProgressBar(a,null,android.R.attr.progressBarStyleHorizontal);
        progress.setMax(images.size());
        progress.setIndeterminate(images.size()==1);
        Ui.tintProgress(progress,Ui.EMPHASIS);
        body.addView(progress);
        Ui.gap(body,16);
        AlertDialog d=Ui.modal(a,body,false,10,18);
        body.addView(Ui.pair(a,Ui.button(a,"取消",d::cancel)));
        d.setOnCancelListener(ignored->cancel());
        d.setCanceledOnTouchOutside(false);
        present(d);
        worker=new Thread(()->{
            OcrReview.Batch batch=new OcrReview.Batch();
            for(int i=0;i<images.size();i++) {
                if(Thread.currentThread().isInterrupted()) return;
                final int index=i+1;
                Uri uri=images.get(i);
                try {
                    if(i>0) Thread.sleep(1500);
                    RectF area=areas.get(uri);
                    OcrImage image=OcrImage.read(a.getContentResolver(),uri,area);
                    OcrClient.Result result=client.recognize(image,provider->a.runOnUiThread(()->{
                        if(running==client) status.setText(provider+"  ·  第 "+index+" / "+images.size()+" 张");
                    }));
                    batch.add(index,uri,result,area);
                } catch(InterruptedException e) { return; }
                catch(OcrClient.Failure e) { batch.problem(index,e.getMessage()); }
                catch(IOException | RuntimeException | OutOfMemoryError e) {
                    batch.problem(index,"无法处理图片，请裁剪或更换图片");
                }
                a.runOnUiThread(()->{if(running==client) progress.setProgress(index);});
            }
            a.runOnUiThread(()->{
                if(running!=client || closed || a.isFinishing() || a.isDestroyed()) return;
                running=null; worker=null;
                d.dismiss();
                if(batch.items.isEmpty()) {
                    String problem=batch.problems.isEmpty()?"没有找到编号，请裁剪图片或手动输入":batch.problems.get(0);
                    if(batch.problems.size()>1) problem+="\n共 "+batch.problems.size()+" 张未提取到编号";
                    if(!new OcrKey(a).enabled() && problem.contains("UAPI"))
                        problem+="\n可在「设置 → 下载 → 图片识别」配置 DeepSeek 备用。";
                    message(problem);
                } else {
                    review=new OcrReview(a,input,batch);
                    present(review.dialog);
                    if(!batch.problems.isEmpty()) {
                        String notice=batch.problems.size()==1 ? batch.problems.get(0)
                                : batch.problems.size()+" 张图片未完整识别，已保留其余结果";
                        Ui.notice(a,notice);
                    }
                }
            });
        },"OCR-import");
        worker.start();
    }

    private void message(String value) {
        LinearLayout body=Ui.column(a);
        body.addView(Ui.text(a,value,15));
        Ui.gap(body,16);
        AlertDialog dialog=Ui.modal(a,body,false);
        body.addView(Ui.pair(a,Ui.button(a,"返回",dialog::dismiss)));
        present(dialog);
    }

    private void cancel() {
        if(worker!=null) worker.interrupt();
        if(running!=null) running.cancel();
        if(search!=null) search.cancel();
        worker=null; running=null; search=null;
    }

    void close() {
        closed=true;
        cancel();
        if(modes!=null) modes.dismiss();
        if(overlay!=null) overlay.dismiss();
        if(review!=null) review.close();
    }
}
