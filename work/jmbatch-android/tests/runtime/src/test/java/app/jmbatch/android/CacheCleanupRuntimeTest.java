package app.jmbatch.android;

import android.app.*;
import android.os.*;
import android.text.format.Formatter;
import android.view.View;
import android.widget.*;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import org.robolectric.shadows.ShadowAlertDialog;
import org.robolectric.util.ReflectionHelpers;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

/** Use the production cache buttons and storage counter with an isolated app directory. */
@RunWith(RobolectricTestRunner.class)
@Config(manifest=Config.NONE, sdk={29,35}, qualifiers="w360dp-h800dp-mdpi",
        shadows={CollectionRuntimeTest.WindowsAtomicRename.class,StorageUsageRuntimeTest.StatsService.class})
@LooperMode(LooperMode.Mode.PAUSED)
public class CacheCleanupRuntimeTest {
    private ActivityController<Activity> controller;
    private Activity activity;
    private Store store;

    private void reload() {
        ReflectionHelpers.setStaticField(Store.class,"instance",null);
        ReflectionHelpers.setStaticField(LibraryStore.class,"instance",null);
        store=Store.get(activity);
    }
    @Before public void setup() {
        controller=Robolectric.buildActivity(Activity.class);
        activity=controller.get();
        activity.setTheme(android.R.style.Theme_Material_Light_NoActionBar);
        controller.setup();
        reload();
        assertTrue(store.tasks.isEmpty());
        assertEquals(0,usage().cacheBytes);
    }
    @After public void close() {
        AlertDialog d=ShadowAlertDialog.getLatestAlertDialog();
        if(d!=null)d.dismiss();
        controller.pause().stop().destroy();
        shadowOf(Looper.getMainLooper()).idle();
    }
    private StorageUsage usage() { return StorageUsage.read(activity,store,new CancellationSignal(),true); }
    private Store.Task task(String status) {
        Store.Task t=new Store.Task("91"+store.tasks.size(),new Store.Settings());
        t.status=status; t.title="测试 "+t.id; store.tasks.add(t);
        return t;
    }
    private Path put(File dir,String name,byte... data)throws Exception {
        Path path=dir.toPath().resolve(name);
        Files.createDirectories(path.getParent());
        return Files.write(path,data);
    }
    private File unlisted()throws Exception {
        return store.cache(new Store.Task("54321",new Store.Settings()));
    }
    private void awaitCleanup()throws Exception {
        AlertDialog dialog=ShadowAlertDialog.getLatestAlertDialog();
        assertTrue(dialog.isShowing());
        long end=System.nanoTime()+10_000_000_000L;
        while(!dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled()&&System.nanoTime()<end){
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(40));
            Thread.sleep(5);
        }
        assertTrue(dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled());
        assertFalse(store.libraryBusy);
        dialog.dismiss();
        shadowOf(Looper.getMainLooper()).idle();
    }
    private String count(StorageDetailsView view){
        return ((TextView)ReflectionHelpers.getField(view,"count")).getText().toString();
    }
    private void detailsCleanup(long before,long after)throws Exception {
        AtomicBoolean refreshed=new AtomicBoolean();
        StorageDetailsView[] page=new StorageDetailsView[1];
        page[0]=new StorageDetailsView(activity,store,null,()->{},()->{
            page[0].display(usage());refreshed.set(true);
        });
        StorageUsage first=usage();
        assertEquals(before,first.cacheBytes);
        page[0].display(first);
        String label=count(page[0]);
        Button button=ReflectionHelpers.getField(page[0],"clear");
        assertTrue(button.performClick());
        awaitCleanup();
        assertTrue(refreshed.get());
        System.out.println("CACHE sdk="+Build.VERSION.SDK_INT+" tasks="+store.snapshot().size()
                +" before="+label+" | "+store.cleanupNotice+" | after="+count(page[0]));
        assertEquals(after,usage().cacheBytes);
        assertTrue(count(page[0]).endsWith(Formatter.formatShortFileSize(activity,after)));
        assertTrue(store.cleanupNotice.contains(Formatter.formatShortFileSize(activity,before-after)));
        assertFalse(store.cleanupNotice.contains("未能清理"));
    }

    @Test public void historicalCacheOverTwoGBAndEmptyQueue()throws Exception {
        Store.Task done=task("done");
        done.settings.format="zip";
        byte[] saved={1,2,3};
        Path zip=put(AlbumStorage.root(activity),"JM910-book.zip",saved);
        done.resultUri=ExportProvider.uri(activity,zip.toFile()).toString();
        store.save();
        File old=store.cache(done);
        put(old,"images/0001/00001.jpg",saved);
        put(old,"chapters/101.bin",saved);
        put(old,"completed.json",saved);
        // Sparse logical length exercises the actual counter without writing gigabytes.
        try(FileChannel f=FileChannel.open(old.toPath().resolve("export.partial.zip"),
                StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE,StandardOpenOption.SPARSE)){
            f.write(ByteBuffer.wrap(new byte[]{42}),3_100_000_000L-10);
        }
        assertEquals(1,TaskRecordRemoval.prepare(store,null).completed);
        reload();
        assertTrue(store.snapshot().isEmpty());
        detailsCleanup(3_100_000_000L,0);
        assertTrue(store.cleanupNotice.contains("已删除 4 个文件"));
        assertFalse(old.exists());
        detailsCleanup(0,0);
        assertTrue(store.cleanupNotice.contains("已删除 0 个文件"));
        assertArrayEquals(saved,Files.readAllBytes(zip));
        assertEquals(done.resultUri,LibraryStore.get(activity).list("",false).get(0).uri);
    }

    @Test public void mixedQueueKeepsCompletePagesAndReadableChapterData()throws Exception {
        List<String> keys=new ArrayList<>();
        byte[] data={3,4,5};
        long now=System.currentTimeMillis();
        for(String state:Arrays.asList("paused","failed","queued","selecting","cancelled","cancel_failed")){
            Store.Task task=task(state);
            File dir=store.cache(task);
            keys.add(task.key);
            put(dir,"images/0001/00001.jpg",data);
            put(dir,"images/0001/00002.jpg.download",data);
            ChapterMetadata.Cache chapters=new ChapterMetadata.Cache(new File(dir,"chapters"),"test");
            chapters.write("100",new ChapterMetadata.Detail(Arrays.asList("001.jpg","002.jpg"),1),now);
        }
        store.save();
        File orphan=unlisted();
        put(orphan,"images/0001/00001.jpg",data);
        Path pdf=put(AlbumStorage.root(activity),"JM451-book.pdf",data);
        Path image=put(AlbumStorage.root(activity),"JM452-book/0001/00001.jpg",data);
        long before=usage().cacheBytes;
        detailsCleanup(before,before-7*data.length);
        assertFalse(orphan.exists());
        assertArrayEquals(data,Files.readAllBytes(pdf));
        assertArrayEquals(data,Files.readAllBytes(image));
        reload();
        assertEquals(keys.size(),store.tasks.size());
        for(Store.Task t:store.tasks){
            assertTrue(keys.contains(t.key));
            File dir=store.cache(t);
            File page=new File(dir,"images/0001/00001.jpg");
            assertArrayEquals(data,Files.readAllBytes(page.toPath()));
            File missing=new File(dir,"images/0001/00002.jpg");
            ResumeCache.Result<File> scan=ResumeCache.scan(Arrays.asList(page,missing),()->{},
                    f->f.isFile()?f.length():-1,(i,n,c)->{});
            assertEquals(1,scan.cached);
            assertEquals(Collections.singletonList(missing),scan.pending);
            ChapterMetadata.Cache chapters=new ChapterMetadata.Cache(new File(dir,"chapters"),"test");
            assertEquals(2,chapters.read("100",now).images.size());
        }
    }

    @Test public void selectedTaskNeverSweepsOthersAndSettingsDoes()throws Exception {
        byte[] data={4,5,6};
        Store.Task paused=task("paused");
        Path tmp=put(store.cache(paused),"export.partial.pdf",data);
        Path page=put(store.cache(paused),"images/0001/00001.jpg",data);
        Path other=put(store.cache(task("failed")),"export.partial.zip",data);
        Path old=put(unlisted(),"album-stage/00001.jpg",data);
        CleanupScreen.show(activity,store,paused);
        awaitCleanup();
        assertFalse(Files.exists(tmp));
        assertTrue(Files.exists(old));
        assertTrue(Files.exists(other));
        GithubUpdates updates=new GithubUpdates(activity,new Button(activity));
        SettingsScreen screen=new SettingsScreen(activity,store,updates,()->{},()->new TextView(activity),()->{});
        View settings=screen.build(()->{},()->{});
        assertTrue(RedesignRuntimeTest.find(settings,Button.class,"清除缓存").performClick());
        awaitCleanup();
        assertFalse(Files.exists(old));assertFalse(Files.exists(other));
        assertArrayEquals(data,Files.readAllBytes(page));
        assertEquals(data.length,usage().cacheBytes);
    }

    @Test public void completedRecordsKeepMarkerAndRespectSettingsAndMissingOutputs()throws Exception {
        byte[] data={3,4,5};
        Store.Task complete=task("done"),keep=task("done"),missing=task("done");
        Path zip=put(AlbumStorage.root(activity),"JM910-complete.zip",data);
        complete.resultUri=keep.resultUri=ExportProvider.uri(activity,zip.toFile()).toString();
        keep.settings.keepImages=true;
        missing.resultUri=ExportProvider.uri(activity,new File(AlbumStorage.root(activity),"missing.zip")).toString();
        for(Store.Task t:store.tasks){
            put(store.cache(t),"images/0001/00001.jpg",data);
            put(store.cache(t),"completed.json",data);
        }
        detailsCleanup(18,15);
        assertFalse(new File(store.cache(complete),"images").exists());
        for(Store.Task t:store.tasks){
            assertTrue(new File(store.cache(t),"completed.json").isFile());
            if(t!=complete)assertTrue(new File(store.cache(t),"images/0001/00001.jpg").isFile());
        }
        assertArrayEquals(data,Files.readAllBytes(zip));
    }

    @Test public void busyOrUnreadableQueueBlocksOrphanSweep()throws Exception {
        Path file=put(unlisted(),"images/0001/00001.jpg",new byte[]{1,2,3});
        store.activeKeys.add("busy");
        CleanupScreen.show(activity,store,null);
        assertFalse(store.libraryBusy);
        assertTrue(Files.exists(file));
        ShadowAlertDialog.getLatestAlertDialog().dismiss();
        store.activeKeys.clear();
        put(activity.getFilesDir(),"queue.json",new byte[]{123});
        reload();
        assertFalse(store.canIdentifyOrphans());
        detailsCleanup(3,3);
        assertTrue(store.cleanupNotice.contains("记录读取失败"));
        assertTrue(Files.exists(file));
    }

    @Test public void interruptedQueueWriteRestoresPausedKey()throws Exception {
        Store.Task paused=task("paused");
        Path page=put(store.cache(paused),"images/0001/00001.jpg",new byte[]{3,4});
        store.save();
        Path queue=activity.getFileStreamPath("queue.json").toPath();
        Files.move(queue,queue.resolveSibling("queue.json.bak"));
        reload();
        assertEquals(paused.key,store.tasks.get(0).key);
        put(unlisted(),"completed.json",new byte[]{3,4});
        detailsCleanup(4,2);
        assertTrue(Files.exists(page));
    }
}
