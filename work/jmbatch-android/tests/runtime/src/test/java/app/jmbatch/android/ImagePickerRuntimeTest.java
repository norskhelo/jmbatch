package app.jmbatch.android;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.*;
import android.content.pm.*;
import android.net.Uri;
import android.os.Build;
import android.os.Looper;
import android.provider.MediaStore;
import android.view.ViewGroup;
import android.widget.EditText;
import java.util.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import org.robolectric.shadows.ShadowAlertDialog;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

/** Capture system requests without launching any external picker or reading real media. */
@RunWith(RobolectricTestRunner.class)
@Config(manifest=Config.NONE,sdk={29,35})
@LooperMode(LooperMode.Mode.PAUSED)
public class ImagePickerRuntimeTest {
    static final String OEM="androidx.activity.result.contract.action.PICK_IMAGES";
    static final String MAX="androidx.activity.result.contract.extra.PICK_IMAGES_MAX";
    static final boolean MODERN=Build.VERSION.SDK_INT>=33;

    static void assertPreferred(Intent pick,boolean multiple){
        assertEquals("image/*",pick.getType());
        assertEquals(MODERN?MediaStore.ACTION_PICK_IMAGES:Intent.ACTION_PICK,pick.getAction());
        if(MODERN){
            assertEquals(multiple,pick.hasExtra(MediaStore.EXTRA_PICK_IMAGES_MAX));
            if(multiple){
                int limit=pick.getIntExtra(MediaStore.EXTRA_PICK_IMAGES_MAX,0);
                assertTrue(limit>=2);
                assertEquals(MediaStore.getPickImagesMaxLimit(),limit);
            }
        }else{
            assertEquals(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,pick.getData());
            assertEquals(multiple,pick.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE,!multiple));
        }
    }

    public static class Probe extends Activity {
        final List<Intent> calls=new ArrayList<>();
        final Set<String> missing=new HashSet<>(),denied=new HashSet<>();
        @Override public void startActivityForResult(Intent i,int request){
            assertEquals(OcrImport.PICK,request);
            assertEquals("image/*",i.getType());
            calls.add(i);
            if(missing.contains(i.getAction()))throw new ActivityNotFoundException();
            if(denied.contains(i.getAction()))throw new SecurityException();
        }
    }

    private ActivityController<Probe> controller;
    private Probe a;
    private OcrImport job;
    private EditText draft;
    private ViewGroup row;
    private static void idle(){shadowOf(Looper.getMainLooper()).idle();}
    @Before public void setup(){
        controller=Robolectric.buildActivity(Probe.class).setup().visible();
        a=controller.get();
        draft=Ui.input(a,"",false);
        draft.setText("345678");
        job=new OcrImport(a,draft);
        row=(ViewGroup)job.inputRow();
        a.setContentView(row);idle();
    }
    @After public void close(){
        job.close();idle();
        controller.pause().stop().destroy();idle();
    }
    private void choose(boolean search){
        row.getChildAt(1).performClick();idle();
        OcrRuntimeTest.find(job.modes.getContentView(),search?"以图搜本":"识别图片编号").performClick();
        idle();
        assertEquals(search,job.searchPick);
    }
    private void cancel(){
        assertTrue(job.picking);
        int count=a.calls.size();
        job.onPicked(Activity.RESULT_CANCELED,null);idle();
        assertFalse(job.picking);
        assertEquals(count,a.calls.size());
        assertEquals("345678",draft.getText().toString());
        a.calls.clear();
    }
    private void install(Intent filter,String pkg){
        ResolveInfo record=new ResolveInfo();
        record.activityInfo=new ActivityInfo();
        record.activityInfo.name=pkg+".Picker";
        record.activityInfo.packageName=pkg;
        record.activityInfo.enabled=record.activityInfo.exported=true;
        record.activityInfo.applicationInfo=new ApplicationInfo();
        record.activityInfo.applicationInfo.packageName=pkg;
        record.activityInfo.applicationInfo.flags=ApplicationInfo.FLAG_SYSTEM;
        record.isDefault=true;
        shadowOf(a.getPackageManager()).addResolveInfoForIntent(filter,record);
    }

    @Test public void bothModesOpenOnePickerAndCancelDoesNotFallThrough(){
        for(boolean search:new boolean[]{true,false}){
            choose(search);
            assertEquals(1,a.calls.size());
            assertPreferred(a.calls.get(0),!search);
            cancel();
        }
    }

    @Test public void manufacturerPhotoPickerPrecedesOrdinaryGallery(){
        install(new Intent(OEM),"example.oem");
        a.missing.add(MediaStore.ACTION_PICK_IMAGES);
        for(boolean search:new boolean[]{true,false}){
            choose(search);
            assertEquals(MODERN?2:1,a.calls.size());
            Intent i=a.calls.get(a.calls.size()-1);
            assertEquals(OEM,i.getAction());
            assertEquals("example.oem",i.getComponent().getPackageName());
            assertEquals(!search,i.hasExtra(MAX));
            if(!search)assertTrue(i.getIntExtra(MAX,0)>1);
            cancel();
        }
    }

    @Test public void brokenPickerFallsBackToInstalledGallery(){
        a.denied.add(MediaStore.ACTION_PICK_IMAGES);
        install(new Intent(OEM),"example.oem");
        a.missing.add(OEM);
        install(new Intent(Intent.ACTION_PICK).setDataAndType(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,"image/*"),"example.gallery");
        for(boolean search:new boolean[]{false,true}){
            choose(search);
            assertEquals(MODERN?3:2,a.calls.size());
            Intent i=a.calls.get(a.calls.size()-1);
            assertEquals(Intent.ACTION_PICK,i.getAction());
            assertEquals("example.gallery",i.getComponent().getPackageName());
            assertEquals(!search,i.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE,search));
            cancel();
        }
    }

    @Test public void filesAreLastAndPreserveBothModes(){
        a.missing.add(MediaStore.ACTION_PICK_IMAGES);
        a.denied.add(Intent.ACTION_PICK);
        for(boolean search:new boolean[]{false,true}){
            choose(search);
            assertEquals(MODERN?3:2,a.calls.size());
            assertEquals(Intent.ACTION_PICK,a.calls.get(a.calls.size()-2).getAction());
            Intent i=a.calls.get(a.calls.size()-1);
            assertEquals(Intent.ACTION_OPEN_DOCUMENT,i.getAction());
            assertTrue(i.hasCategory(Intent.CATEGORY_OPENABLE));
            assertEquals(!search,i.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE,search));
            cancel();
        }
    }

    @Test public void noPickerRestoresDraftAndAllowsRetry(){
        a.missing.addAll(Arrays.asList(MediaStore.ACTION_PICK_IMAGES,Intent.ACTION_PICK,Intent.ACTION_OPEN_DOCUMENT));
        choose(false);
        assertFalse(job.picking);
        AlertDialog error=ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull(OcrRuntimeTest.find(error.getWindow().getDecorView(),"无法打开图片选择器"));
        error.dismiss();idle();
        a.missing.clear();a.calls.clear();
        choose(true);
        assertPreferred(a.calls.get(0),false);cancel();
    }

    @Test public void searchRejectsMultipleImagesEvenWhenGalleryIgnoresSingleSelection(){
        choose(true);
        ClipData images=ClipData.newRawUri("one",Uri.parse("content://test/one"));
        images.addItem(new ClipData.Item(Uri.parse("content://test/two")));
        Intent response=new Intent();response.setClipData(images);
        job.onPicked(Activity.RESULT_OK,response);idle();
        assertFalse(job.picking);
        AlertDialog error=ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull(OcrRuntimeTest.find(error.getWindow().getDecorView(),"以图搜本每次请选择一张图片"));
        assertEquals("345678",draft.getText().toString());
        assertEquals(1,a.calls.size());
    }
}
