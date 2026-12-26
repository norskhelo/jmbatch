package app.jmbatch.android;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.Looper;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.json.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import org.robolectric.shadows.ShadowAlertDialog;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk={29,35},manifest=Config.NONE)
@LooperMode(LooperMode.Mode.PAUSED)
public class OcrRuntimeTest {
    private ActivityController<Activity> controller;

    private Activity openActivity() {
        controller=Robolectric.buildActivity(Activity.class).setup();
        return controller.get();
    }

    @After public void closeActivity() {
        if(controller!=null)controller.pause().stop().destroy();
    }

    private static final OcrImage FILE=new OcrImage(new byte[]{11,12,13},"jpeg",1080,2400);
    private static final String TEXT="{\"plain_text\":\"前321123\\nJM１２３４５６\"}";
    private static final String DS="\n\n{\"pages\":[{\"text\":\"<｜ref｜>标题<｜/ref｜><｜box｜>[[112,344,555,677]]<｜/box｜>\\nJM123456\\n有435个还有185个\",\"finish_reason\":\"stop\"}]}";
    static class Fake extends HttpURLConnection {
        final int status;
        final byte[] body;
        final ByteArrayOutputStream request=new ByteArrayOutputStream();
        boolean closed;
        Fake(URL url,int status,String text){super(url);this.status=status;body=text.getBytes(StandardCharsets.UTF_8);}
        public boolean usingProxy(){return false;}
        public void connect(){}
        public void disconnect(){closed=true;}
        public int getResponseCode(){return status;}
        public OutputStream getOutputStream(){return request;}
        public InputStream getInputStream(){return new ByteArrayInputStream(body);}
        public InputStream getErrorStream(){return getInputStream();}
        String form()throws Exception{return request.toString("UTF-8");}
    }
    static List<String> codes(List<OcrNumbers.Hit> hits) {
        List<String> ids=new ArrayList<>();
        for(OcrNumbers.Hit hit:hits)ids.add(hit.code);
        return ids;
    }

    @Test public void savedSecretIsEncryptedAndNeverCopiedToTaskSettings()throws Exception {
        Context app=RuntimeEnvironment.getApplication();
        javax.crypto.SecretKey fake=javax.crypto.KeyGenerator.getInstance("AES").generateKey();
        OcrKey key=new OcrKey(app,create->fake);
        String token="test-placeholder-no-real-credential";
        key.save(token,false);
        assertTrue(key.saved());assertFalse(key.enabled());
        assertFalse(app.getSharedPreferences("ocr_private",0).getAll().toString().contains(token));
        try {key.read();fail();} catch(IllegalStateException expected){}
        key.save("",true);
        assertEquals(token,new OcrKey(app,create->fake).read());
        assertFalse(Store.get(app).settings.json().toString().contains(token));
        key.save("new-placeholder",true);
        assertEquals("new-placeholder",key.read());
        key.clear();
        assertFalse(key.enabled());assertFalse(key.saved());
    }

    @Test public void anonymousFirstNeverReadsKeyOrSendsAuthorizationOnSuccess()throws Exception {
        List<Fake> requests=new ArrayList<>();
        OcrClient client=new OcrClient(()->{throw new AssertionError();},url->{
            Fake f=new Fake(url,200,TEXT);requests.add(f);return f;
        });
        OcrClient.Result r=client.recognize(FILE,name->assertEquals("UAPI",name));
        assertFalse(r.backup);
        assertEquals(Arrays.asList("321123","123456"),codes(r.hits));
        assertEquals(1,requests.size());
        Fake f=requests.get(0);
        assertEquals(OcrClient.UAPI,f.getURL().toString());
        assertNull(f.getRequestProperty("Authorization"));
        assertFalse(f.getInstanceFollowRedirects());
        assertTrue(f.closed);
        assertTrue(f.form().contains("name=\"need_location\"\r\n\r\ntrue"));
        assertTrue(f.form().contains("name=\"enable_cls\"\r\n\r\nfalse"));
        assertFalse(f.form().contains("purpose"));
    }

    @Test public void quotaSwitchesOnlyWithOptInAndNoUapiFieldsReachDeepSeek()throws Exception {
        List<Fake> requests=new ArrayList<>();
        OcrClient client=new OcrClient(()->"test-only-placeholder",url->{
            Fake f=requests.isEmpty()?new Fake(url,429,"VISITOR_MONTHLY_QUOTA_EXHAUSTED"):new Fake(url,200,DS);
            requests.add(f);return f;
        });
        List<String> services=new ArrayList<>();
        OcrClient.Result r=client.recognize(FILE,services::add);
        assertEquals(Arrays.asList("UAPI","DeepSeek"),services);
        assertTrue(r.backup);
        assertEquals(Arrays.asList("123456","435185"),codes(r.hits));
        assertEquals("435 + 185",r.hits.get(1).fragments);
        assertNull(requests.get(0).getRequestProperty("Authorization"));
        Fake ds=requests.get(1);
        assertEquals(OcrClient.DEEPSEEK,ds.getURL().toString());
        assertEquals("Bearer test-only-placeholder",ds.getRequestProperty("Authorization"));
        assertFalse(ds.getInstanceFollowRedirects());
        assertTrue(ds.form().contains("name=\"purpose\"\r\n\r\ntext_recognition"));
        assertTrue(ds.form().contains("name=\"file\"; filename=\"image.jpeg\""));
        assertFalse(ds.form().contains("need_location"));
        assertFalse(ds.form().contains("enable_cls"));
        assertFalse(ds.form().contains("test-only-placeholder"));
        client.recognize(FILE,name->assertEquals("DeepSeek",name));
        assertEquals(3,requests.size());
    }

    @Test public void blankTextInvalidFilesAndRedirectsNeverTriggerPayments()throws Exception {
        for(int status:new int[]{200,400,413,415,307}) {
            OcrClient client=new OcrClient(()->{throw new AssertionError();},url->new Fake(url,status,"{\"words_result\":[]}"));
            try {assertTrue(client.recognize(FILE,s->{}).hits.isEmpty());assertEquals(200,status);}
            catch(OcrClient.Failure e){assertNotEquals(200,status);}
        }
    }

    @Test public void disabledAndCancelledDoNotUploadToBackup()throws Exception {
        OcrClient disabled=new OcrClient(null,url->new Fake(url,429,""));
        try {disabled.recognize(FILE,s->assertEquals("UAPI",s));fail();}
        catch(OcrClient.Failure e){assertTrue(e.getMessage().contains("频繁"));}
        OcrClient cancelled=new OcrClient(()->{throw new AssertionError();},url->{throw new AssertionError();});
        cancelled.cancel();
        try {cancelled.recognize(FILE,s->fail());fail();}catch(InterruptedIOException expected){}
    }

    @Test public void failuresAndTruncationAreVisibleButNeverExposeSecrets()throws Exception {
        for(int status:new int[]{401,402,200}) {
            OcrClient client=new OcrClient(()->"dummy-only",url->url.getHost().equals("uapis.cn")?
                    new Fake(url,503,""):new Fake(url,status,"{\"error\":{\"message\":\"dummy-only\"}}"));
            try {client.recognize(FILE,s->{});fail();}
            catch(OcrClient.Failure e){assertFalse(e.getMessage().contains("dummy-only"));assertTrue(e.getMessage().contains("DeepSeek"));}
        }
        assertTrue(OcrClient.deepSeek(new JSONObject(DS.replace("stop","length"))).warning.contains("部分"));
        assertFalse(OcrKey.valid("fake\r\nheader"));
        assertFalse(OcrKey.valid("has spaces"));
    }

    @Test public void extractionAndImportDoNotDuplicateExistingRangesOrJoinedHits()throws Exception {
        List<OcrNumbers.Hit> raw=OcrNumbers.plain("5G 90% 11:11\nNO. 000123\n1. 234567\n2. 334455\n11分钟9级伤害0464\n2026年12月25日\n12345678");
        assertEquals(Arrays.asList("234567","334455","1190464"),codes(raw));
        OcrReview.Batch batch=new OcrReview.Batch();
        batch.add(1,null,new OcrClient.Result(raw,false,""));
        assertEquals(Arrays.asList("334455","1190464"),new ArrayList<>(batch.selected("JM234565-234569")));
        batch.add(2,null,new OcrClient.Result(OcrNumbers.plain("JM1190464\n234567"),false,""));
        assertEquals(3,batch.items.size());
        assertSame(raw.get(2),batch.items.get("1190464").hit);
        assertEquals(2,batch.selected("234567").size());
        batch.items.get("1190464").id="334455";
        assertEquals(1,batch.selected("234567").size());
    }

    @Test public void inlineControlsSaveEnableDisableAndRemoveWithoutOpeningADialog()throws Exception {
        Activity a=openActivity();
        javax.crypto.SecretKey secret=javax.crypto.KeyGenerator.getInstance("AES").generateKey();
        OcrKey key=new OcrKey(a,create->secret);
        LinearLayout body=Ui.column(a);
        OcrSettings.add(a,body,11,key);
        a.setContentView(body);
        AlertDialog before=ShadowAlertDialog.getLatestAlertDialog();
        assertNull(find(body,"配置"));
        EditText input=(EditText)((ViewGroup)find(body,"保存").getParent()).getChildAt(0);
        CheckBox use=(CheckBox)find(body,"启用 DeepSeek 备用");
        assertFalse(use.isChecked());
        input.setText("test-placeholder");
        find(body,"保存").performClick();
        assertTrue(key.saved());assertFalse(key.enabled());
        assertTrue(input.getText().toString().isEmpty());
        use.performClick();assertTrue(key.enabled());assertEquals("test-placeholder",key.read());
        use.performClick();assertFalse(key.enabled());
        input.setText("second-placeholder");
        find(body,"保存").performClick();
        use.performClick();assertEquals("second-placeholder",key.read());
        find(body,"移除密钥").performClick();
        find(body,"取消").performClick();
        assertTrue(key.enabled());
        find(body,"移除密钥").performClick();
        find(body,"确认移除").performClick();
        assertFalse(use.isChecked());assertFalse(key.saved());
        assertSame(before,ShadowAlertDialog.getLatestAlertDialog());
    }

    @Test public void mixedResultsKeepFirstSeenOrderAndShareOneSelection() {
        OcrReview.Batch batch=new OcrReview.Batch();
        batch.add(1,null,new OcrClient.Result(OcrNumbers.plain("有435个还有185个\nJM234567"),false,""));
        batch.add(2,null,new OcrClient.Result(OcrNumbers.plain("123456\n435185"),true,""));
        assertEquals(Arrays.asList("435185","234567","123456"),new ArrayList<>(batch.selected("")));
        batch.items.get("234567").checked=false;
        assertEquals(Arrays.asList("435185","123456"),new ArrayList<>(batch.selected("")));
    }

    @Test @Config(qualifiers="w600dp-h900dp-xhdpi")
    public void wideReviewKeepsOneNumberPerRow() {
        Activity a=openActivity();
        OcrReview.Batch batch=new OcrReview.Batch();
        batch.add(1,null,new OcrClient.Result(OcrNumbers.plain("JM234567\n123456\n1190464"),false,""));
        OcrReview review=new OcrReview(a,Ui.input(a,"",false),batch);
        review.dialog.show();
        try {
            shadowOf(Looper.getMainLooper()).idle();
            View root=review.dialog.getWindow().getDecorView();
            int x=-1, bottom=0;
            for(String id:batch.items.keySet()) {
                TextView number=find(root,id);
                assertNotNull(id,number);
                int[] position=new int[2];
                number.getLocationInWindow(position);
                if(x<0) x=position[0];
                assertEquals(x,position[0]);
                assertTrue(number.getHeight()>0 && position[1]>=bottom);
                bottom=position[1]+number.getHeight();
            }
        } finally { review.close(); }
    }

    private static void chooseNumbers(Activity a,OcrImport job){
        ViewGroup row=(ViewGroup)job.inputRow();
        a.setContentView(row);
        shadowOf(Looper.getMainLooper()).idle();
        View button=row.getChildAt(1);
        assertEquals("选择识别模式",button.getContentDescription());
        button.performClick();
        find(job.modes.getContentView(),"识别图片编号").performClick();
    }

    @Test public void cancellingPickerDoesNotOpenProgressOrChangeDraft() {
        Activity a=openActivity();
        EditText input=Ui.input(a,"",false);input.setText("123456");
        OcrImport job=new OcrImport(a,input);
        AlertDialog before=ShadowAlertDialog.getLatestAlertDialog();
        chooseNumbers(a,job);
        job.onPicked(Activity.RESULT_CANCELED,null);
        assertFalse(job.picking);
        assertSame(before,ShadowAlertDialog.getLatestAlertDialog());
        assertEquals("123456",input.getText().toString());
        job.close();
    }

    @Test public void pickingWaitsForSelectionAndCancellingPreservesDraft()throws Exception {
        Activity a=openActivity();
        EditText input=Ui.input(a,"",false);input.setText("123456");
        OcrImport job=new OcrImport(a,input);
        chooseNumbers(a,job);
        Intent intent=shadowOf(a).getNextStartedActivityForResult().intent;
        ImagePickerRuntimeTest.assertPreferred(intent,true);
        Uri uri=Uri.parse("content://photos/example");
        // Hold the first read until cancellation. No image can reach a network client.
        CountDownLatch reading=new CountDownLatch(1),interrupted=new CountDownLatch(1);
        shadowOf(a.getContentResolver()).registerInputStreamSupplier(uri,()->{
            reading.countDown();
            try { interrupted.await(5,TimeUnit.SECONDS); }
            catch(InterruptedException e) { interrupted.countDown();Thread.currentThread().interrupt(); }
            throw new SecurityException();
        });
        ClipData clip=ClipData.newRawUri("photo",uri);
        clip.addItem(new ClipData.Item(uri));
        clip.addItem(new ClipData.Item(Uri.parse("file:///ignore.jpg")));
        Intent data=new Intent();data.setClipData(clip);
        try {
            job.onPicked(Activity.RESULT_OK,data);
            AlertDialog d=ShadowAlertDialog.getLatestAlertDialog();
            View root=d.getWindow().getDecorView();
            assertTrue(d.isShowing());
            assertNotNull(find(root,"选择识别区域"));
            assertFalse(find(root,"开始识别").isEnabled());
            assertNull("Only one unique content URI",find(root,"下一张"));
            assertTrue(reading.await(3,TimeUnit.SECONDS));
            find(root,"取消").performClick();
            shadowOf(Looper.getMainLooper()).idle();
            assertTrue(interrupted.await(3,TimeUnit.SECONDS));
            assertFalse(d.isShowing());
            assertEquals("123456",input.getText().toString());
            assertFalse(new OcrKey(a).enabled());
        } finally { job.close(); }
    }

    static TextView find(View v,String label) {
        if(v instanceof TextView && ((TextView)v).getText().toString().equals(label)) return (TextView)v;
        if(v instanceof ViewGroup) {
            ViewGroup g=(ViewGroup)v;
            for(int i=0;i<g.getChildCount();i++) {
                TextView found=find(g.getChildAt(i),label);
                if(found!=null) return found;
            }
        }
        return null;
    }
}
