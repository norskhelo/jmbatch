package app.jmbatch.android;

import android.app.Activity;
import android.content.Context;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import java.io.*;
import java.lang.reflect.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import org.robolectric.shadows.ShadowPopupMenu;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(manifest=Config.NONE,sdk={29,35},shadows={CollectionRuntimeTest.WindowsAtomicRename.class})
@LooperMode(LooperMode.Mode.PAUSED)
public class LibrarySortRuntimeTest {
    Context context;LibraryStore library;List<LibraryStore.Entry> comics;
    ActivityController<Activity> controller;LibraryScreen screen;
    @Before public void setup()throws Exception {
        context=RuntimeEnvironment.getApplication();
        for(Class<?> type:new Class<?>[]{Store.class,LibraryStore.class}) {Field f=type.getDeclaredField("instance");f.setAccessible(true);f.set(null,null);}
        new android.util.AtomicFile(new File(context.getFilesDir(),"library.json")).delete();
        new android.util.AtomicFile(new File(context.getFilesDir(),"queue.json")).delete();
        library=LibraryStore.get(context);comics=new ArrayList<>();
    }
    @After public void close()throws Exception {
        if(screen!=null)screen.close();
        if(controller!=null)controller.pause().stop().destroy();
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1));
    }
    LibraryStore.Entry book(String title,boolean favorite,int chapters,String folder)throws Exception {
        File dir=new File(AlbumStorage.root(context),"JM123-"+UUID.randomUUID()+"-12345678");assertTrue(dir.mkdirs());
        for(int i=1;i<=chapters;i++) {
            File page=new File(dir,AlbumRules.imageName(i,1,chapters));
            java.nio.file.Files.createDirectories(page.getParentFile().toPath());
            java.nio.file.Files.write(page.toPath(),new byte[]{1,2,3});
        }
        assertTrue(dir.setLastModified(1_700_000_000_000L+chapters*10_000));
        LibraryStore.Entry e=new LibraryStore.Entry(title,title,ExportProvider.uri(context,dir).toString(),"","fixture","images",favorite,folder);
        comics.add(e);return e;
    }
    List<String> titles(List<LibraryStore.Entry> entries){List<String> result=new ArrayList<>();for(LibraryStore.Entry e:entries)result.add(e.title);return result;}
    @Test public void numberSortUsesNumericIdsKeepsGroupsAndDoesNotReadFiles()throws Exception {
        String[][] data={{"10","ten"},{"2","two-z"},{"0002","two-a"},{"0","zero"},
            {"999999999999999999999999","huge"},{"","missing"},{"JM2","invalid"}};
        List<LibraryStore.Entry> source=new ArrayList<>();
        for(String[] row:data)source.add(new LibraryStore.Entry(row[0],row[1],"content://unavailable/"+row[1],"","","zip",false));
        assertEquals(Arrays.asList("zero","two-a","two-z","ten","huge","invalid","missing"),titles(LibrarySort.sorted(context,source,"number")));
        assertEquals(Arrays.asList("huge","ten","two-a","two-z","zero","invalid","missing"),titles(LibrarySort.sorted(context,source,"number",true)));
        source.add(new LibraryStore.Entry("100","favorite","content://unavailable/favorite","","","zip",true));
        source.add(new LibraryStore.Entry("","fav unknown","content://unavailable/unknown","","","zip",true));
        source.add(new LibraryStore.Entry("1","Z folder","collection:z","","","collection",false));
        source.add(new LibraryStore.Entry("9","A folder","collection:a","","","collection",false));
        assertEquals(Arrays.asList("A folder","Z folder","favorite","fav unknown","zero","two-a","two-z","ten","huge","invalid","missing"),titles(LibrarySort.sorted(context,source,"number")));
        assertEquals("ten",source.get(0).title);
    }

    @Test public void numberMenuSortsImmediatelyAndRepeatedChoiceReverses()throws Exception {
        for(String id:new String[]{"10","2","0002"}) {
            LibraryStore.Entry e=book(id,false,1,"");
        }
        library.importFound(comics);
        controller=Robolectric.buildActivity(Activity.class);Activity activity=controller.get();activity.setTheme(android.R.style.Theme_Material_Light_NoActionBar);controller.setup();
        screen=new LibraryScreen(activity,Store.get(activity));screen.show();settle();
        CountDownLatch entered=new CountDownLatch(1),release=new CountDownLatch(1);
        ((ExecutorService)field(screen,"worker")).submit(()->{entered.countDown();try{release.await(10,TimeUnit.SECONDS);}catch(InterruptedException e){Thread.currentThread().interrupt();}});
        assertTrue(entered.await(5,TimeUnit.SECONDS));
        try {
            for(int repeat=0;repeat<2;repeat++) {
                ((Button)field(screen,"sortButton")).performClick();PopupMenu popup=ShadowPopupMenu.getLatestPopupMenu();
                assertEquals(5,popup.getMenu().size());assertEquals(repeat==0?"序号":"序号  ↑",popup.getMenu().getItem(4).getTitle().toString());
                shadowOf(popup).getOnMenuItemClickListener().onMenuItemClick(popup.getMenu().getItem(4));popup.dismiss();
                assertEquals("number",field(screen,"sort"));assertFalse((Boolean)field(screen,"loading"));
                @SuppressWarnings("unchecked") List<LibraryStore.Entry> entries=(List<LibraryStore.Entry>)field(screen,"entries");
                assertEquals(repeat==0?Arrays.asList("0002","2","10"):Arrays.asList("10","0002","2"),titles(entries));
            }
        }finally{release.countDown();}
    }

    @Test @Config(qualifiers="w320dp-h640dp-mdpi") @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void numberMenuFitsAndRendersAllFiveChoices()throws Exception {
        controller=Robolectric.buildActivity(Activity.class);Activity activity=controller.get();activity.setTheme(android.R.style.Theme_Material_Light_NoActionBar);controller.setup().visible();
        screen=new LibraryScreen(activity,Store.get(activity));screen.show();settle();
        ((Button)field(screen,"sortButton")).performClick();shadowOf(Looper.getMainLooper()).idle();
        PopupMenu popup=ShadowPopupMenu.getLatestPopupMenu();Object helper=field(popup,"mPopup");
        Method getPopup=helper.getClass().getMethod("getPopup");getPopup.setAccessible(true);Object nativePopup=getPopup.invoke(helper);
        Method getList=nativePopup.getClass().getMethod("getListView");getList.setAccessible(true);ListView list=(ListView)getList.invoke(nativePopup);
        View decor=list.getRootView();shadowOf(Looper.getMainLooper()).idle();
        assertEquals(5,list.getCount());assertEquals(5,list.getChildCount());
        View last=list.getChildAt(4);assertTrue(last.getBottom()<=list.getHeight());
        assertTrue(decor.getWidth()<=activity.getResources().getDisplayMetrics().widthPixels);
        assertTrue(decor.getHeight()>0);
        android.graphics.Bitmap image=android.graphics.Bitmap.createBitmap(decor.getWidth(),decor.getHeight(),android.graphics.Bitmap.Config.ARGB_8888);
        decor.draw(new android.graphics.Canvas(image));
        File directory=new File(System.getProperty("jm.test.classes"),"number-sort-preview");directory.mkdirs();
        try(FileOutputStream out=new FileOutputStream(new File(directory,"menu-"+android.os.Build.VERSION.SDK_INT+".png"))){image.compress(android.graphics.Bitmap.CompressFormat.PNG,100,out);}
        finally{image.recycle();popup.dismiss();}
    }
    @Test public void pinyinComparesEveryCharacterAndPreservesSyllableBoundaries() {
        List<String> names=new ArrayList<>(Arrays.asList("安中白","白安","安中阿","安波","安","安阿"));
        names.sort((a,b)->NameSort.compare(NameSort.key(a),NameSort.key(b)));
        assertEquals(Arrays.asList("安","安阿","安波","安中阿","安中白","白安"),names);
        names=new ArrayList<>(Arrays.asList("先安","西中","先","西安","西"));
        names.sort((a,b)->NameSort.compare(NameSort.key(a),NameSort.key(b)));
        assertEquals(Arrays.asList("西","西安","西中","先","先安"),names);
        names=new ArrayList<>(Arrays.asList("安白","鞍阿","安阿"));
        names.sort((a,b)->NameSort.compare(NameSort.key(a),NameSort.key(b)));
        assertEquals(Arrays.asList("鞍阿","安阿","安白"),names);
        assertArrayEquals(new String[]{"he","a"},NameSort.key("𠀀阿"));
        assertArrayEquals(new String[]{"𠮷","a"},NameSort.key("𠮷阿"));
        assertArrayEquals(new String[]{"nv"},NameSort.key("女"));
        assertArrayEquals(new String[]{"fan","ti"},NameSort.key("繁體"));
        assertTrue(NameSort.compare(NameSort.key("\ue000"),NameSort.key("😀"))<0);
        names=new ArrayList<>(Arrays.asList("A2","a10","A1","a","[安]","","安"));
        names.sort((a,b)->NameSort.compare(NameSort.key(a),NameSort.key(b)));
        assertEquals(Arrays.asList("","[安]","a","A1","A2","a10","安"),names);
    }
    @Test public void nameComparesEachNumberByValueBeforeContinuing() {
        List<String> names=new ArrayList<>(Arrays.asList("第10卷第1话","第2卷第20话","第02卷第3话","第2卷第３话","第2卷第2话"));
        names.sort((a,b)->NameSort.compare(NameSort.key(a),NameSort.key(b)));
        assertEquals(Arrays.asList("第2卷第2话","第02卷第3话","第2卷第３话","第2卷第20话","第10卷第1话"),names);
        assertEquals(0,NameSort.compare(NameSort.key("卷000"),NameSort.key("卷0")));
        assertTrue(NameSort.compare(NameSort.key("99999999999999999999"),NameSort.key("100000000000000000000"))<0);
    }
    @Test public void nameNumbersReverseWithinGroupsOnly()throws Exception {
        library.createCollection("夹20");library.createCollection("夹2");
        book("星21",true,1,"");book("星3",true,1,"");
        for(String title:new String[]{"20","3","2","21"})book(title,false,1,"");
        library.importFound(comics);
        controller=Robolectric.buildActivity(Activity.class);Activity activity=controller.get();activity.setTheme(android.R.style.Theme_Material_Light_NoActionBar);controller.setup();
        screen=new LibraryScreen(activity,Store.get(activity));screen.show();settle();
        List<String> ascending=Arrays.asList("夹2","夹20","星3","星21","2","3","20","21");
        List<String> descending=Arrays.asList("夹20","夹2","星21","星3","21","20","3","2");
        for(int i=0;i<3;i++){
            @SuppressWarnings("unchecked") List<LibraryStore.Entry> entries=(List<LibraryStore.Entry>)field(screen,"entries");
            assertEquals(i==1?descending:ascending,titles(entries));
            if(i==2)break;
            ((Button)field(screen,"sortButton")).performClick();PopupMenu popup=ShadowPopupMenu.getLatestPopupMenu();
            assertEquals(i==0?"名称  ↑":"名称  ↓",popup.getMenu().getItem(0).getTitle().toString());
            shadowOf(popup).getOnMenuItemClickListener().onMenuItemClick(popup.getMenu().getItem(0));popup.dismiss();settle();
        }
    }
    @Test public void otherSortModesKeepTheirExistingTitleTiebreaker()throws Exception {
        for(String title:new String[]{"卷2","卷10"})
            comics.add(new LibraryStore.Entry("1",title,"content://unavailable/"+title,"","","zip",false));
        for(String mode:new String[]{"time","pages","chapters","number"})
            assertEquals(mode,Arrays.asList("卷10","卷2"),titles(LibrarySort.sorted(context,comics,mode)));
    }
    @Test public void pinyinSortsAllGroupsAndBreaksMetadataTies()throws Exception {
        library.createCollection("白安");library.createCollection("安阿");
        book("安白",false,1,"");book("安阿",false,1,"");
        book("白安",true,1,"");book("安阿",true,1,"");library.importFound(comics);
        List<LibraryStore.Entry> source=library.browse("",false,"");
        for(String mode:new String[]{"name","pages","time","chapters"})
            assertEquals(mode,Arrays.asList("安阿","白安","安阿","白安","安阿","安白"),titles(LibrarySort.sorted(context,source,mode)));
    }
    @Test public void allModesSortEveryGroupAndAllFolderMembers()throws Exception {
        String a=library.createCollection("A folder"),z=library.createCollection("Z folder"),empty=library.createCollection("Empty");
        book("B ordinary",false,1,"");book("A ordinary",false,2,"");
        book("D favorite",true,1,"");book("C favorite",true,2,"");
        for(int i=0;i<5;i++)book("member a "+i,false,i==4?3:1,a);
        book("member z",true,2,z);
        library.importFound(comics);
        assertTrue(library.fillBookCounts(library.list("",false)));
        List<LibraryStore.Entry> source=library.browse("",false,"");
        assertEquals(Arrays.asList("A folder","Empty","Z folder","C favorite","D favorite","A ordinary","B ordinary"),titles(LibrarySort.sorted(context,source,"name")));
        for(String mode:new String[]{"pages","time","chapters"}) {
            assertEquals(mode,Arrays.asList("A folder","Z folder","Empty","C favorite","D favorite","A ordinary","B ordinary"),titles(LibrarySort.sorted(context,source,mode)));
            assertEquals(mode,Arrays.asList("Empty","Z folder","A folder","D favorite","C favorite","B ordinary","A ordinary"),titles(LibrarySort.sorted(context,source,mode,true)));
        }
        assertEquals(Arrays.asList("member z"),titles(LibrarySort.sorted(context,library.browse("",false,z),"chapters")));
        assertEquals(7,source.size());
    }
    static Object field(Object object,String name)throws Exception {Field f=object.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(object);}
    void settle()throws Exception {for(int i=0;i<2;i++){((ExecutorService)field(screen,"worker")).submit(()->{}).get(10,TimeUnit.SECONDS);shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1));}}
    static Button button(View view,String description) {
        if(view instanceof Button&&description.contentEquals(view.getContentDescription()==null?"":view.getContentDescription()))return (Button)view;
        if(view instanceof ViewGroup)for(int i=0;i<((ViewGroup)view).getChildCount();i++){Button b=button(((ViewGroup)view).getChildAt(i),description);if(b!=null)return b;}
        return null;
    }
    @Test public void toolbarKeepsIconAndRepeatedMenuChoiceReverses()throws Exception {
        library.createCollection("Z folder");book("Z favorite",true,1,"");book("A favorite",true,1,"");book("A ordinary",false,1,"");library.importFound(comics);
        controller=Robolectric.buildActivity(Activity.class);Activity activity=controller.get();activity.setTheme(android.R.style.Theme_Material_Light_NoActionBar);controller.setup();
        screen=new LibraryScreen(activity,Store.get(activity));screen.show();settle();
        Button sort=(Button)field(screen,"sortButton");assertEquals("排序方式",sort.getText().toString());
        Button create=button((View)field(screen,"page"),"新建收藏夹");assertNotNull(create);assertFalse(create.getText().toString().contains("新建收藏夹"));
        for(int repeat=0;repeat<2;repeat++) {
            sort.performClick();PopupMenu popup=ShadowPopupMenu.getLatestPopupMenu();assertNotNull(popup);
            shadowOf(popup).getOnMenuItemClickListener().onMenuItemClick(popup.getMenu().getItem(0));popup.dismiss();settle();
            @SuppressWarnings("unchecked") List<LibraryStore.Entry> entries=(List<LibraryStore.Entry>)field(screen,"entries");
            assertEquals(repeat==0?Arrays.asList("Z folder","Z favorite","A favorite","A ordinary")
                                  :Arrays.asList("Z folder","A favorite","Z favorite","A ordinary"),titles(entries));
            assertEquals(repeat==0?"名称  ↑":"名称  ↓",popup.getMenu().getItem(0).getTitle().toString());
            assertEquals("排序方式",sort.getText().toString());
        }
        create.performClick();shadowOf(Looper.getMainLooper()).idle();assertTrue(org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog().isShowing());
        org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog().dismiss();
    }

    @Test public void completionPersistsCountsAfterQueueRemovalFavoritesAndMoves()throws Exception {
        Store store=Store.get(context);List<Store.Task> tasks=new ArrayList<>();
        for(String format:new String[]{"images","zip","pdf"}){
            Store.Settings settings=new Store.Settings();settings.format=format;
            Store.Task task=new Store.Task("123",settings);task.status="done";task.title=format;task.total=28;
            task.resultUri=ExportProvider.uri(context,new File(AlbumStorage.root(context),"JM123-missing-12345678."+format)).toString();
            task.selectedChapters=Arrays.asList(new ChapterRules.Chapter("101",1,"one"),new ChapterRules.Chapter("109",9,"nine"));tasks.add(task);
        }
        library.sync(tasks);String folder=library.createCollection("saved");
        library.setFavorites(library.list("",false),true);library.moveToCollection(library.list("",false),folder);
        Field instance=LibraryStore.class.getDeclaredField("instance");instance.setAccessible(true);instance.set(null,null);
        library=LibraryStore.get(context);library.sync(Collections.emptyList());
        assertEquals(3,library.list("",false).size());
        for(LibraryStore.Entry entry:library.list("",false)){assertEquals(2,entry.chapterCount);assertEquals(28,entry.pageCount);assertTrue(entry.favorite);assertEquals(folder,entry.collection);}
        assertFalse(library.fillBookCounts(library.list("",false)));
        assertEquals(Arrays.asList("images","pdf","zip"),titles(LibrarySort.sorted(context,library.browse("",false,folder),"chapters")));
    }

    @Test public void oldMetadataIsSavedOnceAndSortingDoesNotReadFiles()throws Exception {
        LibraryStore.Entry one=book("Z one",false,1,""),many=book("A many",false,3,"");library.importFound(comics);
        assertTrue(library.fillBookCounts(library.list("",false)));
        for(LibraryStore.Entry entry:comics){File file=AlbumStorage.local(context,android.net.Uri.parse(entry.uri));assertTrue(file.renameTo(new File(file.getParentFile(),file.getName()+"-moved")));}
        Field instance=LibraryStore.class.getDeclaredField("instance");instance.setAccessible(true);instance.set(null,null);library=LibraryStore.get(context);
        assertFalse(library.fillBookCounts(library.list("",false)));
        for(int i=0;i<3;i++)assertEquals(Arrays.asList("A many","Z one"),titles(LibrarySort.sorted(context,library.list("",false),"chapters")));
    }

    @Test public void metadataMenusStartWithHighestValueAndToggleWithArrows()throws Exception {
        // A has more pages but fewer bytes and chapters than Z.
        LibraryStore.Entry one=book("A one",false,1,"");
        File dir=AlbumStorage.local(context,android.net.Uri.parse(one.uri));
        for(int i=2;i<=4;i++)java.nio.file.Files.write(new File(dir,AlbumRules.imageName(1,i,1)).toPath(),new byte[]{1});
        assertTrue(dir.setLastModified(1_700_000_010_000L));
        book("Z many",false,3,"");library.importFound(comics);
        controller=Robolectric.buildActivity(Activity.class);Activity activity=controller.get();activity.setTheme(android.R.style.Theme_Material_Light_NoActionBar);controller.setup();
        screen=new LibraryScreen(activity,Store.get(activity));screen.show();settle();
        Button sort=(Button)field(screen,"sortButton");
        String[] labels={"时间","总页数","章节数"};
        for(int i=0;i<labels.length;i++){
            sort.performClick();
            PopupMenu popup=ShadowPopupMenu.getLatestPopupMenu();
            assertEquals(labels[i],popup.getMenu().getItem(i+1).getTitle().toString());
            for(boolean reverse:new boolean[]{false,true}){
                shadowOf(popup).getOnMenuItemClickListener().onMenuItemClick(popup.getMenu().getItem(i+1));
                popup.dismiss();settle();
                @SuppressWarnings("unchecked") List<LibraryStore.Entry> entries=(List<LibraryStore.Entry>)field(screen,"entries");
                boolean oneFirst=labels[i].equals("总页数")!=reverse;
                assertEquals(labels[i],oneFirst?Arrays.asList("A one","Z many"):Arrays.asList("Z many","A one"),titles(entries));
                sort.performClick();
                popup=ShadowPopupMenu.getLatestPopupMenu();
                assertEquals(labels[i]+(reverse?"  ↓":"  ↑"),popup.getMenu().getItem(i+1).getTitle().toString());
            }
            popup.dismiss();
        }
    }

    @Test public void chapterAndPageMenusSortImmediatelyWhileMetadataWorkerIsOccupied()throws Exception {
        book("A one",false,1,"");book("Z many",false,3,"");library.importFound(comics);library.fillBookCounts(library.list("",false));
        controller=Robolectric.buildActivity(Activity.class);Activity activity=controller.get();activity.setTheme(android.R.style.Theme_Material_Light_NoActionBar);controller.setup();
        screen=new LibraryScreen(activity,Store.get(activity));screen.show();settle();
        CountDownLatch entered=new CountDownLatch(1),release=new CountDownLatch(1);
        ((ExecutorService)field(screen,"worker")).submit(()->{entered.countDown();try{release.await(10,TimeUnit.SECONDS);}catch(InterruptedException e){Thread.currentThread().interrupt();}});
        assertTrue(entered.await(5,TimeUnit.SECONDS));
        try{
            for(int choice:new int[]{2,3,2}){
                Button sort=(Button)field(screen,"sortButton");sort.performClick();PopupMenu popup=ShadowPopupMenu.getLatestPopupMenu();
                shadowOf(popup).getOnMenuItemClickListener().onMenuItemClick(popup.getMenu().getItem(choice));popup.dismiss();
                assertFalse((Boolean)field(screen,"loading"));
                @SuppressWarnings("unchecked") List<LibraryStore.Entry> entries=(List<LibraryStore.Entry>)field(screen,"entries");
                assertEquals(Arrays.asList("Z many","A one"),titles(entries));
            }
        }finally{release.countDown();}
    }

    @Test public void pageCacheSurvivesFavoriteMoveSyncAndRestartWithoutReadingFiles()throws Exception {
        book("A small",false,1,"");book("Z large",false,3,"");library.importFound(comics);
        assertTrue(library.fillBookCounts(library.list("",false)));
        String folder=library.createCollection("saved");library.moveToCollection(library.list("",false),folder);
        library.setFavorites(library.list("",false),true);library.favorite(library.list("",false).get(0));library.setFavorites(library.list("",false),true);
        Store.Task renamed=new Store.Task("A small",new Store.Settings());renamed.status="done";renamed.title="B small";renamed.resultUri=comics.get(0).uri;library.sync(Collections.singletonList(renamed));
        for(LibraryStore.Entry entry:comics){File file=AlbumStorage.local(context,android.net.Uri.parse(entry.uri));assertTrue(file.renameTo(new File(file.getParentFile(),file.getName()+"-moved")));}
        Field instance=LibraryStore.class.getDeclaredField("instance");instance.setAccessible(true);instance.set(null,null);library=LibraryStore.get(context);
        assertFalse(library.fillBookCounts(library.list("",false)));
        for(LibraryStore.Entry entry:library.list("",false)){assertTrue(entry.favorite);assertEquals(folder,entry.collection);assertEquals(entry.title.equals("Z large")?3:1,entry.pageCount);}
        for(int i=0;i<3;i++)assertEquals(Arrays.asList("Z large","B small"),titles(LibrarySort.sorted(context,library.browse("",false,folder),"pages")));
    }

    @Test public void imageScanCountsPagesAcrossAllChapters()throws Exception {
        LibraryStore.Entry book=book("scan",false,2,"");
        File dir=AlbumStorage.local(context,android.net.Uri.parse(book.uri));
        java.nio.file.Files.write(new File(dir,"0002/00002.jpg").toPath(),new byte[]{1,2});
        LibraryScanner.Result result=LibraryScanner.scan(context,"","local",new android.os.CancellationSignal());
        for(LibraryStore.Entry entry:result.entries)if(entry.uri.equals(book.uri)){
            assertEquals(2,entry.chapterCount);assertEquals(3,entry.pageCount);return;
        }
        fail("Image folder missing from scan");
    }

    private static void writeZip(File file)throws Exception {
        java.nio.file.Files.createDirectories(file.getParentFile().toPath());
        try(java.util.zip.ZipOutputStream out=new java.util.zip.ZipOutputStream(new FileOutputStream(file))){
            for(String name:new String[]{"0001/00001.jpg","0002/00001.jpg","0002/00002.jpg","notes.txt"}){
                out.putNextEntry(new java.util.zip.ZipEntry(name));out.write(1);out.closeEntry();
            }
        }
    }

    @Test public void pageCacheIgnoresLegacyBytesAndRetriesMissingFiles()throws Exception {
        File file=new File(AlbumStorage.root(context),"JM123-pages.zip");
        LibraryStore.Entry item=new LibraryStore.Entry("123","cached",ExportProvider.uri(context,file).toString(),"","","zip",false,"",2);
        org.json.JSONObject legacy=item.json();legacy.remove("pageCount");legacy.put("sizeBytes",999999);
        library.importFound(Collections.singletonList(new LibraryStore.Entry(legacy)));
        assertFalse(library.fillBookCounts(library.list("",false)));
        assertEquals(-1,library.byUri(item.uri).pageCount);
        writeZip(file);
        assertTrue(library.fillBookCounts(library.list("",false)));
        assertEquals(3,library.byUri(item.uri).pageCount);
        assertEquals(2,library.byUri(item.uri).chapterCount);
    }

    public static class PageProvider extends android.content.ContentProvider {
        volatile int queries;File file;CountDownLatch entered,release;
        @Override public boolean onCreate(){return true;}
        @Override public android.database.Cursor query(android.net.Uri uri,String[] columns,String selection,String[] args,String order){
            queries++;entered.countDown();try{release.await(5,TimeUnit.SECONDS);}catch(InterruptedException e){Thread.currentThread().interrupt();}
            android.database.MatrixCursor cursor=new android.database.MatrixCursor(columns);
            cursor.addRow(new Object[]{"book.zip","application/zip"});return cursor;
        }
        @Override public android.os.ParcelFileDescriptor openFile(android.net.Uri uri,String mode)throws FileNotFoundException {
            return android.os.ParcelFileDescriptor.open(file,android.os.ParcelFileDescriptor.MODE_READ_ONLY);
        }
        @Override public String getType(android.net.Uri uri){return "application/zip";}
        @Override public android.net.Uri insert(android.net.Uri uri,android.content.ContentValues values){throw new UnsupportedOperationException();}
        @Override public int delete(android.net.Uri uri,String s,String[] args){throw new UnsupportedOperationException();}
        @Override public int update(android.net.Uri uri,android.content.ContentValues v,String s,String[] args){throw new UnsupportedOperationException();}
    }
    @Test public void providerPagesArePrefetchedWithoutBlockingCachedSort()throws Exception {
        PageProvider provider=new PageProvider();android.content.pm.ProviderInfo info=new android.content.pm.ProviderInfo();info.authority="pages.test";provider.attachInfo(context,info);
        org.robolectric.shadows.ShadowContentResolver.registerProviderInternal(info.authority,provider);
        provider.file=new File(context.getCacheDir(),"book.zip");writeZip(provider.file);
        provider.entered=new CountDownLatch(1);provider.release=new CountDownLatch(1);
        String tree="content://pages.test/tree/root";
        library.importFound(Collections.singletonList(new LibraryStore.Entry("123","remote",tree+"/document/root%2Fbook.zip",tree,"","zip",false)));
        List<LibraryStore.Entry> pending=library.list("",false);LibrarySort.sorted(context,pending,"pages");assertEquals(0,provider.queries);
        ExecutorService io=Executors.newFixedThreadPool(2);
        try{
            Future<Boolean> fill=io.submit(()->library.fillBookCounts(pending));assertTrue(provider.entered.await(5,TimeUnit.SECONDS));
            assertEquals(1,io.submit(()->LibrarySort.sorted(context,library.list("",false),"pages")).get(2,TimeUnit.SECONDS).size());
            provider.release.countDown();assertTrue(fill.get(5,TimeUnit.SECONDS));
        }finally{provider.release.countDown();io.shutdownNow();}
        int reads=provider.queries;
        for(int i=0;i<4;i++)assertEquals(3,LibrarySort.sorted(context,library.list("",false),"pages").get(0).pageCount);
        assertFalse(library.fillBookCounts(library.list("",false)));assertEquals(reads,provider.queries);
    }
}
