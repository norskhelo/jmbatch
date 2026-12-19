package app.jmbatch.android;

import android.app.*;
import android.content.DialogInterface;
import android.os.Looper;
import android.view.View;
import android.widget.*;
import java.time.Duration;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(manifest=Config.NONE,sdk={29,35},qualifiers="w320dp-h640dp-mdpi")
@LooperMode(LooperMode.Mode.PAUSED)
public class DialogButtonsRuntimeTest {
    ActivityController<Activity> controller;
    Activity activity;
    @Before public void start(){
        controller=Robolectric.buildActivity(Activity.class);
        activity=controller.get();
        activity.setTheme(android.R.style.Theme_Material_Light_NoActionBar);
        controller.setup().visible();
    }
    @After public void stop(){controller.pause().stop().destroy();}
    private void settle(){shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(350));}
    private Button action(AlertDialog dialog,int id,boolean primary){
        Button b=dialog.getButton(id);
        assertNotNull(b);
        assertTrue(b.isShown());
        assertEquals(b.getText().toString(),primary?android.graphics.Color.WHITE:Ui.INK,b.getCurrentTextColor());
        assertTrue(b.getWidth()>0&&b.getHeight()>0);
        int[] point=new int[2];b.getLocationInWindow(point);
        View frame=dialog.getWindow().getDecorView();
        assertTrue(b.getText().toString(),point[0]>=0&&point[0]+b.getWidth()<=frame.getWidth());
        assertTrue(b.getText().toString(),point[1]>=0&&point[1]+b.getHeight()<=frame.getHeight());
        android.graphics.Rect visible=new android.graphics.Rect();
        assertTrue(b.getLocalVisibleRect(visible));
        assertEquals(b.getText().toString(),new android.graphics.Rect(0,0,b.getWidth(),b.getHeight()),visible);
        assertNotNull(b.getLayout());
        assertTrue(b.getText().toString(),b.getLayout().getHeight()+b.getPaddingTop()+b.getPaddingBottom()<=b.getHeight()+2);
        for(int line=0;line<b.getLineCount();line++)assertEquals(0,b.getLayout().getEllipsisCount(line));
        return b;
    }
    @Test public void closeAndDisabledActions(){
        AlertDialog d=Ui.alert(activity).setTitle("清理下载缓存").setPositiveButton("关闭",null).show();settle();
        Button b=action(d,-1,false);
        b.setEnabled(false);assertNotEquals(Ui.INK,b.getCurrentTextColor());
        b.setEnabled(true);assertEquals(Ui.INK,b.getCurrentTextColor());
        b.performClick();settle();assertFalse(d.isShowing());
    }
    @Test public void secondaryAndPrimaryKeepTheirActions(){
        int[] calls={0};
        AlertDialog d=Ui.alert(activity).setTitle("确认删除章节").setNegativeButton("取消",null)
            .setPositiveButton("删除章节",(x,i)->calls[0]++).create();
        d.show();settle();
        action(d,-1,true);action(d,-2,false).performClick();settle();
        assertFalse(d.isShowing());assertEquals(0,calls[0]);
        d.show();settle();action(d,-1,true).performClick();settle();
        assertFalse(d.isShowing());assertEquals(1,calls[0]);
    }
    @Test public void validationListenerAndMultiChoiceWork(){
        boolean[] selected={false};
        AlertDialog d=Ui.alert(activity).setMultiChoiceItems(new String[]{"第 1 章"},selected,(dialog,i,on)->selected[i]=on)
            .setPositiveButton("删除所选章节",null).setNegativeButton("取消",null).create();
        int[] accepted={0};
        d.setOnShowListener(x->d.getButton(-1).setOnClickListener(v->accepted[0]++));
        d.show();settle();
        ListView list=d.getListView();
        CheckedTextView row=(CheckedTextView)list.getChildAt(0);
        assertNotNull(row.getCheckMarkTintList());
        assertEquals(Ui.MUTED,row.getCheckMarkTintList().getDefaultColor());
        list.performItemClick(row,0,0);settle();assertTrue(selected[0]);
        action(d,-1,true).performClick();settle();assertEquals(1,accepted[0]);assertTrue(d.isShowing());
        d.dismiss();
    }
    @Test public void threeActionsFit(){three();}
    @Test public void largeThreeActionsFit(){
        android.content.res.Resources r=activity.getResources();
        android.content.res.Configuration origin=new android.content.res.Configuration(r.getConfiguration());
        android.content.res.Configuration cfg=new android.content.res.Configuration(origin);
        cfg.fontScale=1.35f;r.updateConfiguration(cfg,r.getDisplayMetrics());
        try{three();}finally{r.updateConfiguration(origin,r.getDisplayMetrics());}
    }
    private void three(){
        for(String[] labels:new String[][]{{"取消并删除文件","关闭","清理下载缓存"},{"确定","其他打开方式","复制位置"}}){
            AlertDialog d=Ui.alert(activity).setTitle("任务详情").setMessage("本地示例")
                .setPositiveButton(labels[0],null).setNegativeButton(labels[1],null).setNeutralButton(labels[2],null).show();
            settle();
            action(d,-1,true);action(d,-2,false);action(d,-3,false);
            d.dismiss();
        }
    }
    @Test public void exportStopStaysEnabledUntilPressed(){
        ProgressDialog progress=new ProgressDialog(activity);
        progress.setButton(DialogInterface.BUTTON_NEGATIVE,"停止导出",(DialogInterface.OnClickListener)null);
        Ui.styleActions(progress);progress.show();
        progress.getButton(-2).setOnClickListener(v->v.setEnabled(false));settle();
        Button stop=action(progress,-2,false);
        stop.performClick();settle();
        assertFalse(stop.isEnabled());assertTrue(progress.isShowing());progress.dismiss();
    }
}
