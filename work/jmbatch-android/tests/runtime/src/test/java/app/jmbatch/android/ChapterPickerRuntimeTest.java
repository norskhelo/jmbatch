package app.jmbatch.android;

import android.app.Activity;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import java.time.Duration;
import java.util.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.robolectric.android.controller.ActivityController;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(manifest=Config.NONE,sdk={29,35},qualifiers="w320dp-h640dp-mdpi")
@LooperMode(LooperMode.Mode.PAUSED)
public class ChapterPickerRuntimeTest {
    static TextView find(View root,String label){
        if(root instanceof TextView&&label.contentEquals(((TextView)root).getText()))return (TextView)root;
        if(root instanceof ViewGroup){
            ViewGroup group=(ViewGroup)root;
            for(int i=0;i<group.getChildCount();i++){
                TextView result=find(group.getChildAt(i),label);
                if(result!=null)return result;
            }
        }
        return null;
    }
    static ListView list(View root){
        if(root instanceof ListView)return (ListView)root;
        if(root instanceof ViewGroup){
            ViewGroup group=(ViewGroup)root;
            for(int i=0;i<group.getChildCount();i++){
                ListView result=list(group.getChildAt(i));
                if(result!=null)return result;
            }
        }
        return null;
    }
    void settle(){shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400));}

    @Test public void tallCatalogue(){check();}
    @Test public void largeTextCatalogue(){
        android.content.res.Resources res=RuntimeEnvironment.getApplication().getResources();
        android.content.res.Configuration original=new android.content.res.Configuration(res.getConfiguration());
        android.content.res.Configuration big=new android.content.res.Configuration(original);
        big.fontScale=1.35f;
        res.updateConfiguration(big,res.getDisplayMetrics());
        try{check();}finally{res.updateConfiguration(original,res.getDisplayMetrics());}
    }
    @Test @Config(qualifiers="w640dp-h360dp-land-mdpi") public void landscapeCatalogue(){check();}
    private void check(){
        ActivityController<Activity> ctl=Robolectric.buildActivity(Activity.class);
        Activity activity=ctl.get();
        activity.setTheme(android.R.style.Theme_Material_Light_NoActionBar);
        ctl.setup().visible();
        Store.Task task=new Store.Task("123",new Store.Settings());
        task.title="很长的书名不会挡住右边的已选数量和关闭控件";
        List<ChapterRules.Chapter> chapters=new ArrayList<>();
        for(int i=1;i<=145;i++)chapters.add(new ChapterRules.Chapter(Integer.toString(i),i,"车站"));
        ChapterPicker picker=new ChapterPicker(activity,task,chapters);
        picker.dialog.show();settle();
        View root=picker.dialog.getWindow().getDecorView();
        ListView rows=list(root);
        assertTrue(rows.getChildCount()>0&&rows.getChildCount()<145);
        assertNotNull(find(root,"已选 145/145 章"));
        assertTrue(root.getHeight()<=activity.getResources().getDisplayMetrics().heightPixels);
        assertTrue(rows.getChildAt(0).getHeight()<=rows.getHeight());
        for(String title:new String[]{"全选","清空","稍后选择","下载所选","×"}){
            TextView button=find(root,title);
            int[] point=new int[2];button.getLocationInWindow(point);
            assertTrue(title,button.getWidth()>0&&button.getHeight()>0);
            assertTrue(title,point[0]>=0&&point[0]+button.getWidth()<=root.getWidth());
            assertTrue(title,point[1]>=0&&point[1]+button.getHeight()<=root.getHeight());
        }
        find(root,"清空").performClick();settle();
        assertTrue(picker.selectedIds().isEmpty());
        assertNotNull(find(root,"已选 0/145 章"));
        rows.setSelection(144);settle();
        int index=144-rows.getFirstVisiblePosition();
        assertNotNull(rows.getChildAt(index));
        rows.performItemClick(rows.getChildAt(index),144,144);settle();
        assertEquals(Collections.singleton("145"),picker.selectedIds());
        assertNotNull(find(root,"已选 1/145 章"));
        rows.setSelection(0);settle();
        assertFalse(((CheckBox)rows.getChildAt(0)).isChecked());
        find(root,"全选").performClick();settle();
        assertEquals(145,picker.selectedIds().size());
        assertTrue(((CheckBox)rows.getChildAt(0)).isChecked());
        find(root,"×").performClick();settle();
        assertFalse(picker.dialog.isShowing());
        ctl.pause().stop().destroy();
    }
}
