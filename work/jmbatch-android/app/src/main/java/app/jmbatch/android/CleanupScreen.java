package app.jmbatch.android;

import android.app.*;
import android.database.Cursor;
import android.net.Uri;
import android.text.format.Formatter;
import java.io.*;
import java.util.*;

public final class CleanupScreen {
    private static String summary(Activity activity,CacheCleanup.Result result){
        return result.message(false,Formatter.formatShortFileSize(activity,result.bytes));
    }
    private static boolean resultExists(Activity activity,Store.Task task){
        if(!task.status.equals("done")||task.resultUri.isEmpty())return false;
        try{
            Uri uri=Uri.parse(task.resultUri);File local=AlbumStorage.local(activity,uri);
            if(local!=null)return local.exists();
            try(Cursor c=activity.getContentResolver().query(uri,new String[]{"_display_name"},null,null,null)){
                return c!=null&&c.moveToFirst();
            }
        }catch(Exception error){return false;}
    }
    public static void show(Activity activity,Store store,Store.Task selected){
        show(activity,store,selected,null);
    }
    static void show(Activity activity,Store store,Store.Task selected,Runnable onComplete){
        final List<Store.Task> tasks;
        synchronized(store){
            if(store.running||store.libraryBusy||!store.activeKeys.isEmpty()){
                Ui.alert(activity).setTitle("清理下载缓存").setMessage("请先暂停全部下载，等待请求及文件操作结束。").setPositiveButton("确定",null).show();return;
            }
            store.libraryBusy=true;tasks=selected==null?store.snapshot():Collections.singletonList(selected);
        }
        AlertDialog dialog=Ui.alert(activity).setTitle("清理下载缓存")
            .setMessage("正在清理…\n保留已保存文件和继续下载所需的数据。")
            .setCancelable(false).setPositiveButton("关闭",null).create();
        dialog.show();dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
        new Thread(()->{
            CacheCleanup.Result total=new CacheCleanup.Result();String message;
            CacheCleanup.Progress progress=r->{
                CacheCleanup.Result current=new CacheCleanup.Result();current.add(total);current.add(r);
                String text=summary(activity,current);
                activity.runOnUiThread(()->{if(!activity.isDestroyed())dialog.setMessage(text+"\n保留已保存文件和续传所需缓存。");});
            };
            try{
                File owner=new File(store.context.getFilesDir(),"work");
                Set<String> queued=new HashSet<>();
                for(Store.Task task:tasks){
                    queued.add(task.key);
                    if(!task.key.matches("[0-9a-f-]{36}")){total.errors++;continue;}
                    total.add(CacheCleanup.clean(new File(owner,task.key),owner,resultExists(activity,task),task.settings.keepImages,progress));
                }
                // A single-task request must never sweep other tasks or historical folders.
                boolean uncertain=selected==null&&!store.canIdentifyOrphans();
                if(selected==null&&!uncertain){
                    total.add(CacheCleanup.cleanOrphans(owner,queued,progress));
                }
                message=summary(activity,total);
                if(uncertain)message+="\n旧下载记录读取失败，已保留无法确认归属的缓存。";
            }catch(Exception error){message=summary(activity,total)+"；部分清理未完成："+error.getMessage();}
            store.cleanupNotice=message;
            try{store.save();}catch(IOException error){store.note="清理结果未能保存："+error.getMessage();}
            finally{store.libraryBusy=false;}
            String text=message;activity.runOnUiThread(()->{
                if(activity.isFinishing()||activity.isDestroyed())return;
                dialog.setMessage(text+"\n已保留所有已保存文件和继续下载所需的数据。");
                dialog.setCancelable(true);dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(true);
                if(onComplete!=null)onComplete.run();
            });
        },"jm-cache-cleanup").start();
    }
    private CleanupScreen(){}
}
