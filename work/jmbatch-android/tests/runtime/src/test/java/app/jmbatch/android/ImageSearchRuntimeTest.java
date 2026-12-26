package app.jmbatch.android;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.net.Uri;
import android.os.*;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import javax.crypto.*;
import org.json.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.robolectric.shadows.ShadowAlertDialog;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;
import static app.jmbatch.android.ImageMatches.*;
import static app.jmbatch.android.ModalRuntimeTest.field;
import static app.jmbatch.android.OcrRuntimeTest.find;

@RunWith(RobolectricTestRunner.class)
@Config(manifest=Config.NONE,sdk={29,35},qualifiers="w400dp-h840dp-mdpi")
@LooperMode(LooperMode.Mode.PAUSED)
public class ImageSearchRuntimeTest {
    private ModalRuntimeTest screen;
    private MainActivity a;
    private EditText draft;
    private OcrImport job;
    private View icon;

    private static void idle(){shadowOf(Looper.getMainLooper()).idle();}
    private void open()throws Exception{
        screen=new ModalRuntimeTest();screen.setup();screen.openDownload();idle();
        a=screen.activity;
        draft=(EditText)field(a,"ids");
        job=(OcrImport)field(a,"ocr");
        ViewGroup row=(ViewGroup)draft.getParent().getParent();
        assertEquals(2,row.getChildCount());
        icon=row.getChildAt(1);
        assertTrue(icon instanceof ImageButton);
    }
    @After public void close(){
        if(job!=null)job.close();
        if(screen!=null)screen.close();
    }
    private static View decor(AlertDialog d){return d.getWindow().getDecorView();}
    private static AlertDialog current(){return ShadowAlertDialog.getLatestAlertDialog();}
    private static void save(Bitmap image,String name)throws Exception{
        File dir=new File(System.getProperty("jm.test.classes"),"image-search-preview");
        dir.mkdirs();
        try(FileOutputStream out=new FileOutputStream(new File(dir,name+"-"+Build.VERSION.SDK_INT+".png"))){
            assertTrue(image.compress(Bitmap.CompressFormat.PNG,100,out));
        }finally{image.recycle();}
    }
    private void capture(String name,AlertDialog dialog)throws Exception{
        idle();
        shadowOf(Looper.getMainLooper()).idleFor(350,TimeUnit.MILLISECONDS);
        View root=decor(dialog);
        root.jumpDrawablesToCurrentState();
        assertTrue(root.getWidth()>0&&root.getHeight()>0);
        assertTrue(root.getHeight()<a.getResources().getDisplayMetrics().heightPixels);
        Bitmap image=Bitmap.createBitmap(root.getWidth(),root.getHeight(),Bitmap.Config.ARGB_8888);
        root.draw(new Canvas(image));
        save(image,name);
    }

    private void menu(String name)throws Exception{
        open();
        assertEquals("选择识别模式",icon.getContentDescription());
        icon.performClick();idle();
        assertTrue(job.modes.isShowing());
        ViewGroup menu=(ViewGroup)job.modes.getContentView();
        assertEquals(2,menu.getChildCount());
        assertNotNull(find(menu,"识别图片编号"));
        assertNotNull(find(menu,"以图搜本"));
        assertNull(find(menu,"返回"));
        assertEquals(0,job.modes.getElevation(),0);
        assertTrue(job.modes.isOutsideTouchable());
        View root=decor(screen.dialog);
        int[] anchor=new int[2];icon.getLocationInWindow(anchor);
        int w=job.modes.getWidth(),h=job.modes.getHeight();
        int x=anchor[0]+(icon.getWidth()-w)/2,y=anchor[1]-h-Ui.dp(a,4);
        assertEquals(2*anchor[0]+icon.getWidth(),2*x+w);
        int inset=(a.getResources().getDisplayMetrics().widthPixels-root.getWidth())/2;
        assertTrue("popup outside display "+(inset+x+w),inset+x>=0&&x+w<=root.getWidth()+inset);
        WindowManager.LayoutParams p=(WindowManager.LayoutParams)menu.getRootView().getLayoutParams();
        assertEquals(x,p.x);
        assertEquals(y,p.y);
        if(menu.getWidth()!=w||menu.getHeight()!=h){
            menu.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY));
            menu.layout(0,0,w,h);
        }
        // The dialog and the popup are distinct WindowManager surfaces. Draw both Android views.
        int top=Math.max(0,-y)+12;
        Bitmap image=Bitmap.createBitmap(root.getWidth()+inset*2,top+root.getHeight()+12,Bitmap.Config.ARGB_8888);
        Canvas canvas=new Canvas(image);
        canvas.drawColor(0xffe9eaee);
        canvas.translate(inset,top);root.draw(canvas);
        canvas.translate(p.x,p.y);menu.draw(canvas);
        save(image,name);
        draft.setText("234567");
        find(menu,"以图搜本").performClick();idle();
        assertFalse(job.modes.isShowing());
        Intent picker=shadowOf(a).getNextStartedActivityForResult().intent;
        ImagePickerRuntimeTest.assertPreferred(picker,false);
        assertTrue(job.searchPick&&job.picking);
        Bundle saved=new Bundle();a.onSaveInstanceState(saved);
        assertTrue(saved.getBoolean("imageSearchPick"));
        assertEquals("234567",saved.getString("ocrDraft"));
        job.onPicked(Activity.RESULT_CANCELED,null);
        assertFalse(job.picking);
        assertEquals("234567",draft.getText().toString());
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void modePopupAndPicker()throws Exception{menu("modes");}

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(qualifiers="w390dp-h844dp-xhdpi")
    public void highDensityImageThroughTitleLookupAndImport()throws Exception{
        menu("modes-hd");
        Bitmap plain=Bitmap.createBitmap(32,24,Bitmap.Config.ARGB_8888);
        plain.eraseColor(Color.BLUE);
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        plain.compress(Bitmap.CompressFormat.PNG,100,bytes);plain.recycle();
        Uri uri=Uri.parse("content://test/one_image.png");
        shadowOf(a.getContentResolver()).registerInputStreamSupplier(uri,()->new ByteArrayInputStream(bytes.toByteArray()));
        String title="新サクラ大戦 設定資料集";
        String match="新サクラ大戰 設定資料集";
        JSONObject book=album("180183",match);
        Queue<String> replies=new ArrayDeque<>();
        replies.add(reply(hit("ehentai","11111",title,82.39595)).toString());
        for(JSONObject json:new JSONObject[]{new JSONObject(),new JSONObject().put("content",new JSONArray().put(book)),book}){
            replies.add(new JSONObject().put("code",200).put("data",json.toString()).toString());
        }
        javax.crypto.SecretKey key=javax.crypto.KeyGenerator.getInstance("AES").generateKey();
        java.util.concurrent.atomic.AtomicLong now=new java.util.concurrent.atomic.AtomicLong();
        ImageSearchClient service=new ImageSearchClient(a,new ImageSearchCache(a,create->key),
                url->new OcrRuntimeTest.Fake(url,200,replies.remove()),(data,ts)->new JSONObject(data),
                ()->now.addAndGet(10000));
        job.startSearch(uri,service);
        Thread worker=(Thread)field(job,"worker");
        worker.join(5000);assertFalse(worker.isAlive());
        idle();
        assertTrue(replies.isEmpty());
        View root=decor(current());
        assertNotNull(find(root,"搜索结果"));
        assertEquals("234567",draft.getText().toString());
        find(root,"JM180183").performClick();
        capture("title-hd",current());
        find(root,"导入编号").performClick();idle();
        assertEquals("234567 180183",draft.getText().toString());
        assertTrue(screen.dialog.isShowing());
        root=review(chapter());
        find(root,"JM1452133").performClick();
        capture("chapter-hd",current());
        back();
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(qualifiers="w640dp-h320dp-land-mdpi")
    public void landscapeKeepsActionButtonsVisible()throws Exception{
        open();
        Result r=chapter();
        for(int i=1;i<5;i++){
            Book b=new Book(String.valueOf(123456+i),"示例作品",87.5);
            b.chapters=25;
            r.books.add(b);
        }
        r.partial=true;
        View root=review(r);
        TextView back=find(root,"返回");
        int[] pos=new int[2];back.getLocationInWindow(pos);
        assertTrue("Return button should be inside the dialog",pos[1]+back.getHeight()<=root.getHeight());
        capture("landscape",current());
        back();
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(qualifiers="w320dp-h600dp-mdpi")
    public void compactMenuAndLongTitles()throws Exception{
        menu("modes-small");
        Result r=new Result();
        for(int i=0;i<5;i++){
            Book b=new Book(String.valueOf(1452133+i*1000),"示例作品 · 这是一段用于检查窄屏标题滚动的长标题",91.23-i);
            b.chapters=393;b.chapter=2;b.chapterId=String.valueOf(1452134+i*1000);
            r.books.add(b);
        }
        View root=review(r);
        TextView title=root.findViewWithTag("search-title");
        assertEquals(1,title.getLineCount());
        assertTrue(title.getWidth()>30&&title.isSelected());
        assertEquals(TextUtils.TruncateAt.MARQUEE,title.getEllipsize());
        assertTrue(title.getPaint().measureText(title.getText().toString())>title.getWidth());
        assertEquals(1,find(root,"JM1452133").getLineCount());
        assertNotNull(find(root,"91.23%"));
        assertTrue(find(root,"返回").isShown());
        find(root,"JM1452133").performClick();
        capture("small",current());
    }

    static JSONObject album(String id,String name,String... chapters)throws Exception{
        JSONArray series=new JSONArray();
        for(int i=chapters.length-1;i>=0;i--)
            series.put(new JSONObject().put("sort",i+1).put("id",chapters[i]));
        return new JSONObject().put("id",id).put("name",name).put("series",series);
    }
    static JSONObject hit(String source,String id,String title,double score)throws Exception{
        JSONObject meta=new JSONObject().put("title",new JSONObject().put("primary",title));
        JSONObject segment=new JSONObject().put("source_key",source).put("external_id",id).put("metadata",meta);
        return new JSONObject().put("score",score).put("path_segments",new JSONArray().put(segment));
    }
    static JSONObject reply(JSONObject... hits)throws Exception{
        return new JSONObject().put("status","ok").put("results",new JSONArray(Arrays.asList(hits)));
    }
    private View review(Result result){
        job.showSearchResults(result);idle();
        assertTrue(current().isShowing());
        assertFalse(screen.dialog.isShowing());
        return decor(current());
    }
    private void back(){
        find(decor(current()),"返回").performClick();idle();
        assertTrue(screen.dialog.isShowing());
    }
    private void tap(View root,View target){
        int[] start=new int[2],point=new int[2];
        root.getLocationInWindow(start);
        target.getLocationInWindow(point);
        long time=SystemClock.uptimeMillis();
        for(int action:new int[]{MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP}){
            MotionEvent event=MotionEvent.obtain(time,time+action*40,action,
                    point[0]-start[0]+target.getWidth()/2f,point[1]-start[1]+target.getHeight()/2f,0);
            try{root.dispatchTouchEvent(event);}finally{event.recycle();}
        }
        shadowOf(Looper.getMainLooper()).idleFor(150,TimeUnit.MILLISECONDS);
    }
    static Result chapter()throws Exception{
        String[] ids=new String[393];for(int i=0;i<ids.length;i++)ids[i]=String.valueOf(1452133+i);
        Result r=new Result();
        r.books.add(resolve(new Book("1452134","",91.23),
                album("1452134","示例作品 · 分章连载",ids),false,new HashSet<>()));
        return r;
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void chapterReviewKeepsDraftAndImportsFirstIdOnly()throws Exception{
        open();
        draft.setText("234567");
        Result r=chapter();
        View root=review(r);
        assertNotNull(find(root,"搜索结果"));
        assertNotNull(find(root,"原图在第 2 章（JM1452134），按首章编号导入"));
        TextView accept=find(root,"导入编号");
        assertFalse(accept.isEnabled());
        find(root,"JM1452133").performClick();
        assertTrue(accept.isEnabled());
        capture("chapter",current());
        assertEquals("234567",draft.getText().toString());
        accept.performClick();idle();
        assertTrue(screen.dialog.isShowing());
        assertEquals("234567 1452133",draft.getText().toString());
        capture("imported",screen.dialog);
        draft.setText("1452132-1452135");
        root=review(r);
        CheckBox duplicate=(CheckBox)find(root,"JM1452133");
        assertFalse(duplicate.isEnabled());
        tap(root,duplicate);
        assertFalse(duplicate.isChecked());
        assertFalse(find(root,"导入编号").isEnabled());
        back();
        assertEquals("1452132-1452135",draft.getText().toString());
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void directTitleAndFeedbackViews()throws Exception{
        open();
        Result r=new Result();
        Book early=new Book("496944","示例作品 · 全集",90.14);
        early.chapters=11;early.chapter=1;early.chapterId=early.code;
        Book late=new Book("127099","示例作品 · 分章连载",73.99);
        late.chapters=26;late.chapter=9;late.chapterId="131012";
        r.books.add(early);r.books.add(late);
        View root=review(r);
        capture("direct",current());
        CheckBox one=(CheckBox)find(root,"JM496944"),two=(CheckBox)find(root,"JM127099");
        assertNotNull(find(root,"已选 0/2 本"));
        assertFalse(find(root,"导入编号").isEnabled());
        tap(root,one);
        tap(root,find(root,late.title));
        assertTrue(one.isChecked()&&two.isChecked());
        assertNotNull(find(root,"已选 2/2 本"));
        capture("direct-selected",current());
        tap(root,find(root,"原图在第 1 章（JM496944）"));
        assertFalse(one.isChecked());assertTrue(two.isChecked());
        assertNotNull(find(root,"已选 1/2 本"));
        two.performClick();
        assertFalse(find(root,"导入编号").isEnabled());
        find(root,"全选").performClick();
        back();
        assertEquals("",draft.getText().toString());
        Result clue=parse(reply(hit("ehentai","505050","新サクラ大戦 設定資料集",82.39595)));
        clue.books.add(resolve(new Book("180183","",clue.score),
                album("180183","新サクラ大戰 設定資料集"),true,new HashSet<>()));
        root=review(clue);
        find(root,"JM180183").performClick();
        assertNotNull(find(root,"标题反查  ·  E-Hentai 图片相似度 82.40%"));
        capture("title",current());back();
        clue.books.clear();
        clue.books.add(resolve(new Book("1452134","",clue.score),
                album("1452134","示例作品 · 分章连载","1452133","1452134"),true,new HashSet<>()));
        root=review(clue);
        assertNotNull(find(root,"仅匹配到标题，原图章节未知"));
        capture("chapter-unknown",current());back();
        clue.books.clear();
        review(clue);capture("unresolved-title",current());back();
        Result empty=new Result();
        review(empty);capture("no-match",current());back();
        empty.pictureFailed=true;
        empty.warning="SoutuBot 限制了请求频率，请在 60 秒后再试";
        root=review(empty);
        capture("rate-limit",current());
        find(root,"重新选图").performClick();idle();
        assertTrue(job.searchPick&&job.picking);
        ImagePickerRuntimeTest.assertPreferred(shadowOf(a).getNextStartedActivityForResult().intent,false);
        job.onPicked(Activity.RESULT_CANCELED,null);
        assertTrue(screen.dialog.isShowing());
        assertEquals("",draft.getText().toString());
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void bulkImportSkipsDuplicatesAndKeepsResultOrder()throws Exception{
        open();
        draft.setText("123456-123458");
        Result r=chapter();
        Book exists=new Book("123457","已添加的作品",81);
        exists.chapters=1;
        Book other=new Book("456789","海边的书店",72);
        other.chapters=1;
        r.books.add(exists);
        r.books.add(other);
        r.books.add(other);
        r.books.add(new Book("112233","未核验的作品",70));
        View root=review(r);
        CheckBox one=(CheckBox)find(root,"JM1452133"),two=(CheckBox)find(root,"JM456789");
        CheckBox duplicate=(CheckBox)find(root,"JM123457");
        TextView accept=find(root,"导入编号");
        assertFalse(duplicate.isEnabled());
        assertNull(find(root,"JM112233"));
        assertFalse(accept.isEnabled());
        find(root,"全选").performClick();
        assertTrue(one.isChecked()&&two.isChecked()&&accept.isEnabled());
        assertFalse(duplicate.isChecked());
        assertNotNull(find(root,"已选 2/2 本"));
        find(root,"清空").performClick();
        assertFalse(one.isChecked()||two.isChecked()||accept.isEnabled());
        assertNotNull(find(root,"已选 0/2 本"));
        two.performClick();
        assertNotNull(find(root,"已选 1/2 本"));
        capture("batch-partial",current());
        one.performClick();
        assertEquals("123456-123458",draft.getText().toString());
        accept.performClick();idle();
        assertTrue(screen.dialog.isShowing());
        assertEquals("123456-123458 1452133 456789",draft.getText().toString());
        assertEquals(draft.length(),draft.getSelectionStart());
        capture("batch-imported",screen.dialog);
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void illustrationAndNonEhentaiLabels()throws Exception{
        open();
        draft.setText("345678");
        Result art=parse(reply(hit("pixiv","883344","雨后小路",91.25),hit("nhentai","55555","其他作品",58)));
        View root=review(art);
        assertNotNull(find(root,"Pixiv 插图"));
        assertNotNull(find(root,"雨后小路"));
        assertNull(find(root,"导入编号"));
        assertNull(find(root,"JM883344"));
        capture("pixiv",current());back();
        assertEquals("345678",draft.getText().toString());
        Result title=parse(reply(hit("nhentai","586559","春日小路 第3卷",55.92)));
        title.books.add(resolve(new Book("456789","",title.score),
                album("456789","春日小路 第3卷"),true,new HashSet<>()));
        root=review(title);
        assertNotNull(find(root,"标题反查  ·  NHentai 图片相似度 55.92%"));
        assertNotNull(find(root,"JM456789"));
        assertNull(find(root,"JM586559"));
        assertNull(find(root,"全选"));
        capture("nh-title",current());back();
        title.books.add(resolve(new Book("456790","",title.score),
                album("456790","春日小路 第3卷 修订版"),true,new HashSet<>()));
        root=review(title);
        find(root,"全选").performClick();
        assertNotNull(find(root,"已选 2/2 本"));
        capture("title-selected",current());back();
        assertEquals("345678",draft.getText().toString());
        root=review(parse(reply(hit("manhuacat","12345","星空书房",65))));
        assertNotNull(find(root,"标题反查没有找到可核对的 JM 作品。\n漫画猫  ·  图片相似度 65.00%"));
        capture("alternate-miss",current());back();
    }
    private Uri sample(String path){
        Bitmap image=Bitmap.createBitmap(600,800,Bitmap.Config.ARGB_8888);
        image.eraseColor(0xffcbd5e1);
        Paint pen=new Paint();pen.setColor(0xff426485);
        new Canvas(image).drawRect(150,200,450,600,pen);
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        assertTrue(image.compress(Bitmap.CompressFormat.PNG,100,bytes));
        image.recycle();
        Uri uri=Uri.parse("content://test/"+path);
        shadowOf(a.getContentResolver()).registerInputStreamSupplier(uri,()->new ByteArrayInputStream(bytes.toByteArray()));
        return uri;
    }
    private ImageRegionPicker.Frame ready(AlertDialog d,String action)throws Exception{
        View root=decor(d);
        View accept=find(root,action);
        assertNotNull(accept);
        for(int i=0;i<300&&!accept.isEnabled();i++){Thread.sleep(10);idle();}
        assertTrue(accept.isEnabled());
        shadowOf(Looper.getMainLooper()).idleFor(350,TimeUnit.MILLISECONDS);
        ImageRegionPicker.Frame v=root.findViewWithTag("image-region");
        assertTrue(v.bounds.width()>30&&v.bounds.height()>30);
        assertTrue(accept.getBottom()>0);
        return v;
    }
    private void gesture(ImageRegionPicker.Frame v,float x,float y,float endX,float endY){
        RectF r=v.bounds;
        for(int step:new int[]{MotionEvent.ACTION_DOWN,MotionEvent.ACTION_MOVE,MotionEvent.ACTION_UP}){
            MotionEvent event=MotionEvent.obtain(1,5,step,r.left+(step==0?x:endX)*r.width(),
                    r.top+(step==0?y:endY)*r.height(),0);
            assertTrue(v.dispatchTouchEvent(event));
            event.recycle();
        }
        idle();
    }
    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void cropReturnsOnlyTheChosenPixelsAndReviewUsesCrop()throws Exception{
        open();
        Uri uri=sample("one");
        List<Map<Uri,RectF>> replies=new ArrayList<>();
        ImageRegionPicker picker=new ImageRegionPicker(a,Collections.singletonList(uri),true,replies::add);
        picker.dialog.show();picker.load(0);
        ImageRegionPicker.Frame v=ready(picker.dialog,"开始搜图");
        capture("region-full",picker.dialog);
        gesture(v,.75f,.75f,.25f,.25f);
        capture("region-selected",picker.dialog);
        assertTrue(replies.isEmpty());
        find(decor(picker.dialog),"开始搜图").performClick();idle();
        assertEquals(1,replies.size());
        RectF area=replies.get(0).get(uri);
        OcrImage upload=OcrImage.read(a.getContentResolver(),uri,area);
        assertEquals(300,upload.width);assertEquals(400,upload.height);
        Bitmap sent=BitmapFactory.decodeByteArray(upload.data,0,upload.data.length);
        assertEquals(0xff426485,sent.getPixel(0,0));
        assertEquals(0xff426485,sent.getPixel(299,399));sent.recycle();
        Bitmap review=OcrImage.preview(a.getContentResolver(),uri,new OcrNumbers.Hit("32100","",null,0),area);
        assertEquals(300,review.getWidth());assertEquals(400,review.getHeight());review.recycle();
        try{OcrImage.read(a.getContentResolver(),uri,new RectF());fail("invalid box must not expose full image");}
        catch(IOException expected){}
    }
    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void batchWaitsForLastPageAndRestoresPreviousBox()throws Exception{
        open();
        Uri one=sample("first"),two=sample("second");
        List<Map<Uri,RectF>> replies=new ArrayList<>();
        ImageRegionPicker picker=new ImageRegionPicker(a,Arrays.asList(one,two),false,replies::add);
        AlertDialog d=picker.dialog;
        d.show();picker.load(0);
        ImageRegionPicker.Frame v=ready(d,"下一张");
        gesture(v,.25f,.25f,.75f,.75f);
        gesture(v,.5f,.5f,.6f,.6f);
        gesture(v,.35f,.35f,.25f,.25f);
        find(decor(d),"下一张").performClick();
        ready(d,"开始识别");
        capture("region-second",d);
        gesture(v,.2f,.2f,.6f,.6f);
        find(decor(d),"整图").performClick();
        find(decor(d),"上一张").performClick();
        ready(d,"下一张");
        assertTrue(replies.isEmpty());
        find(decor(d),"下一张").performClick();
        ready(d,"开始识别");
        find(decor(d),"开始识别").performClick();idle();
        assertEquals(1,replies.size());
        Map<Uri,RectF> areas=replies.get(0);
        assertEquals(Arrays.asList(one,two),new ArrayList<>(areas.keySet()));
        assertEquals(.25f,areas.get(one).left,.001f);
        assertEquals(.85f,areas.get(one).bottom,.001f);
        assertEquals(new RectF(0,0,1,1),areas.get(two));
    }
    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(qualifiers="w320dp-h568dp-mdpi")
    public void selectingThenCancellingKeepsDraftWithoutCreatingClient()throws Exception{
        open();draft.setText("345678");
        job.picking=job.searchPick=true;
        job.onPicked(Activity.RESULT_OK,new Intent().setData(sample("gallery")));
        AlertDialog d=current();
        ImageRegionPicker.Frame v=ready(d,"开始搜图");
        gesture(v,.25f,.25f,.75f,.75f);
        assertNull(field(job,"search"));assertNull(field(job,"running"));
        capture("region-small",d);
        find(decor(d),"取消").performClick();idle();
        assertTrue(screen.dialog.isShowing());
        assertEquals("345678",draft.getText().toString());
    }
    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(qualifiers="w740dp-h360dp-land-mdpi")
    public void landscapeSelectionDoesNotHideControls()throws Exception{
        open();
        job.picking=true;
        job.onPicked(Activity.RESULT_OK,new Intent().setData(sample("landscape")));
        AlertDialog d=current();
        ready(d,"开始识别");
        capture("region-landscape",d);
        View next=find(decor(d),"开始识别");
        Rect shown=new Rect();
        assertTrue(next.getGlobalVisibleRect(shown));
        assertEquals(next.getHeight(),shown.height());
        d.cancel();idle();
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void cancellingAtReadDiscardsLateCallbacks()throws Exception{
        open();
        draft.setText("345678");
        Uri uri=Uri.parse("content://test/illustration");
        CountDownLatch reading=new CountDownLatch(1),stop=new CountDownLatch(1);
        shadowOf(a.getContentResolver()).registerInputStreamSupplier(uri,()->{
            reading.countDown();
            try{stop.await(5,TimeUnit.SECONDS);}
            catch(InterruptedException cancelled){stop.countDown();Thread.currentThread().interrupt();}
            throw new SecurityException();
        });
        job.picking=job.searchPick=true;
        job.onPicked(Activity.RESULT_OK,new Intent().setData(uri));
        assertTrue(reading.await(3,TimeUnit.SECONDS));
        assertNotNull(find(decor(current()),"选择识别区域"));
        assertFalse(find(decor(current()),"开始搜图").isEnabled());
        capture("region-loading",current());
        find(decor(current()),"取消").performClick();idle();
        assertTrue(stop.await(3,TimeUnit.SECONDS));idle();
        assertTrue(screen.dialog.isShowing());
        assertEquals("345678",draft.getText().toString());
    }
}
