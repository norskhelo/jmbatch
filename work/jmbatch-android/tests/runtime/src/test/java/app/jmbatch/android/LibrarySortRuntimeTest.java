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
                assertEquals(6,popup.getMenu().size());assertEquals(repeat==0?"序号":"序号  ↑",popup.getMenu().getItem(4).getTitle().toString());
                shadowOf(popup).getOnMenuItemClickListener().onMenuItemClick(popup.getMenu().getItem(4));popup.dismiss();
                assertEquals("number",field(screen,"sort"));assertFalse((Boolean)field(screen,"loading"));
                @SuppressWarnings("unchecked") List<LibraryStore.Entry> entries=(List<LibraryStore.Entry>)field(screen,"entries");
                assertEquals(repeat==0?Arrays.asList("0002","2","10"):Arrays.asList("10","0002","2"),titles(entries));
            }
        }finally{release.countDown();}
    }

    @Test @Config(qualifiers="w320dp-h640dp-mdpi") @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void sortMenuFitsAndRendersAllSixChoices()throws Exception {
        controller=Robolectric.buildActivity(Activity.class);Activity activity=controller.get();activity.setTheme(android.R.style.Theme_Material_Light_NoActionBar);controller.setup().visible();
        screen=new LibraryScreen(activity,Store.get(activity));screen.show();settle();
        ((Button)field(screen,"sortButton")).performClick();shadowOf(Looper.getMainLooper()).idle();
        PopupMenu popup=ShadowPopupMenu.getLatestPopupMenu();Object helper=field(popup,"mPopup");
        Method getPopup=helper.getClass().getMethod("getPopup");getPopup.setAccessible(true);Object nativePopup=getPopup.invoke(helper);
        Method getList=nativePopup.getClass().getMethod("getListView");getList.setAccessible(true);ListView list=(ListView)getList.invoke(nativePopup);
        View decor=list.getRootView();shadowOf(Looper.getMainLooper()).idle();
        assertEquals(6,list.getCount());assertEquals(6,list.getChildCount());
        View last=list.getChildAt(5);assertTrue(last.getBottom()<=list.getHeight());
        assertTrue(decor.getWidth()<=activity.getResources().getDisplayMetrics().widthPixels);
        assertTrue(decor.getHeight()>0);
        android.graphics.Bitmap image=android.graphics.Bitmap.createBitmap(decor.getWidth(),decor.getHeight(),android.graphics.Bitmap.Config.ARGB_8888);
        decor.draw(new android.graphics.Canvas(image));
        File directory=new File(System.getProperty("jm.test.classes"),"number-sort-preview");directory.mkdirs();
        try(FileOutputStream out=new FileOutputStream(new File(directory,"menu-"+android.os.Build.VERSION.SDK_INT+".png"))){image.compress(android.graphics.Bitmap.CompressFormat.PNG,100,out);}
        finally{image.recycle();popup.dismiss();}
    }
    @Test public void readingR84SortsVerifiedVolumesAndKeepsCatalogWorksSeparate()throws Exception {
        checkReading("[月光] 奇妙之旅 vol. Ⅱ", "[月光] 奇妙之旅 vol. Ⅳ");
        checkReading("[山峰] Night Walk 2", "[山峰] Night Walk 3.5 | 夜晚步行 3.5 (Sky)",
                     "[山峰] Night Walk 4 (Sky)", "[山峰] Night Walk 6 (Sky)");
        checkReading("[旅途] 云端漫步 第2夜", "[旅途] 云端漫步 第5夜");
        String one="发布社——3號《水色天空①》", two="发布社——《水色天空③》", other="发布社——20號《春日音符①》";
        Map<String,ReadingOrder.Key> keys=new ReadingR84().rank(Arrays.asList(two,other,one),null);
        assertNotNull(keys.get(one).series);
        assertEquals(keys.get(one).base,keys.get(two).base);
        assertNull(keys.get(other).series);
        assertTrue(keys.get(one).compareTo(keys.get(two))<0);
        List<LibraryStore.Entry> books=new ArrayList<>();
        for(String t:new String[]{two,one,other})
            books.add(new LibraryStore.Entry(t,t,"local:"+t,"","","images",t.equals(other)));
        assertEquals(Arrays.asList(other,one,two),titles(LibrarySort.sorted(context,books,"reading",false)));
        assertEquals(Arrays.asList(other,two,one),titles(LibrarySort.sorted(context,books,"reading",true)));
    }

    private void checkReading(String... expected) {
        List<String> reversed=new ArrayList<>(Arrays.asList(expected));Collections.reverse(reversed);
        List<String> source=new ArrayList<>(reversed);
        Comparator<String> byTitle=ReadingOrder.comparator(source);
        source.sort(byTitle);
        assertEquals(Arrays.asList(expected),source);
        source.sort(byTitle.reversed());
        assertEquals(reversed,source);
    }
    @Test public void readingOrderContinuationsAndCredits() {
        checkReading("[林] 港口。", "异译 [林] 港口。续");
        checkReading("[A个人无修] [画社 (林)] 晨光。", "再临 [画社 (林)] 晨光（再来）。");
        checkReading("[林(pixiv:12345)] 湖畔", "译名 [画社 (林)] 湖畔2～远行编～", "[画社 (林)] 湖畔～独立故事～【漫画版】");
        checkReading("[林] 雨天 前戏编", "[林] 雨天 闲话 -春-", "译名[附注] [制作组] [社团 (林)] 雨天 闲话集");
        checkReading("[林] 白昼", "[林] 白昼 第1季", "[林] 白昼 第2季");
    }
    @Test public void readingOrderNumberedEpiloguesAndRanges() {
        checkReading("旅途第4话", "【大更新】旅途第5话：路上", "旅途第6话", "旅途后日谈：清晨", "旅途第后日谈2：雪",
            "新年——旅途第完结后日谈第三话（原作）", "旅途第完结后日谈第四话-冬日", "旅途番外");
        checkReading("[林] 星海第1话", "[林] 星海第1-4话", "[林] 星海。1-10 (原作)", "[林] 星海第2话",
            "[林] 星海 file05-06", "[林] 星海 第7话");
        checkReading("[林] 星海 第1卷", "[林] 星海 第1卷 第2话", "[林] 星海 第1卷 第3话", "[林] 星海 第2卷");
    }
    @Test public void readingOrderNestedArcsAndEditions() {
        checkReading("[林] 北方小镇的生活", "[林] 北方小镇的生活 第1-10话", "[林] 北方小镇的生活 ―小夏 前编― [カラー化]",
            "[林] 北方小镇的生活 ―小夏 后编―", "[林] 北方小镇的生话 -小夏 终编-", "[林] 北方小镇的生活 后日谈",
            "[林] 北方小镇的生活 Side Story -学园-", "[林] 北方小镇的生话 (整合版本)");
        checkReading("[林] 星海", "[林] 星海 -东港 2 前编-", "[林] 星海 -东港 2 后编-", "[林] 星海 -西港 1-",
            "[林] 星海合集");
        checkReading("[林] 星海", "[林] 星海 游记 ―山间编―", "[林] 其他 & 星海 画集：游记2",
            "[林] 星海 游记 3 sidestory 岛上", "[林] 星海总集篇");
        checkReading("[林] 初雪 ～春天编～", "[林] 初雪～冬日编～");
    }
    @Test public void readingOrderSeasonsWithBilingualAlias() {
        checkReading("[林] JK旅途 Season1", "[林] JK旅途 Season2", "JK旅途 Season2 追加更新(9P)+S2发布预告",
            "JK旅途 Season3 山村4 [林] 旅途S3：小镇编④", "[林] 旅途S3：小镇编⑤");
        checkReading("[林] 星海 S1", "[林] 星海 S1E2", "[林] 星海 S1 追加", "[林] 星海 Season 2",
            "[林] 星海 Season 2 预告");
    }
    @Test public void readingOrderLeavesAmbiguousSeriesAlone() {
        for (List<String> pair:Arrays.asList(
                Arrays.asList("[甲] 旅途 Season2","[乙] 旅途 Season2","旅途 Season2 追加"),
                Arrays.asList("[林] 北方小镇的生活 -小夏 前编-","[张] 北方小镇的生话 -小夏 后编-"),
                Arrays.asList("[林] 北方小镇的生活 -小夏 前编-","[林] 北方小镇的生话 -小雪 后编-"),
                Arrays.asList("[林] 北方小镇的生活 -小夏 前编-","[林] 北方小镇的生话 -小夏 前编-"),
                Arrays.asList("星海1","星海 2020-2021","星海1～3","星海 继续","星海 长久持续"))) {
            List<String> natural=new ArrayList<>(pair);
            natural.sort((a,b)->NameSort.compare(NameSort.key(a),NameSort.key(b)));
            pair.sort(ReadingOrder.comparator(pair));
            assertEquals(natural,pair);
        }
    }
    @Test public void readingOrderUsesOriginalTitlesAndInlineSubtitles() {
        checkReading("[CE家族社](例大祭14) [画社 (林)] 月夜 (东方Project)",
            "译名2 [画社 (林)] 月夜2 春天 (东方Project) [中国翻译]",
            "别名3[画社(林)] 月夜3 夏天 (东方Project)", "[画社 (林)] 月夜4 秋天 (东方Project)");
        checkReading("译名甲 [汉化组] [林] 小路", "另一个译名 ―后篇― [林] 小路2");
        checkReading("[画社 (林)] 星海～回家～", "[汉化组][画社 (林)] 星海～回家～2 [禁漫去码]",
            "别名3[甲汉化组] [画社 (林)] 星海～回家～3", "[画社 (林)] 星海～回家～3 后编");
        checkReading("[汉化组] [林] 雨天...", "[汉化组]  [林] 雨天…2 [DL版]");
        checkReading("[林] 远方～东海～", "[林] 远方2～东海～");
        checkReading("第一版[林] 星海 VOL.1", "别名[林] 星海 VOL. 2｜", "[林] 星海第3卷");
        checkReading("[林] 白昼", "[林] 白昼［第二章］～春～", "又名 [林] 白昼#3 (COMIC A 2025年8月号)");
        checkReading("旅程第2话：甲【注释】(原作)", "旅程第10话：乙【补记】(原作)", "旅程最终话");
    }
    @Test public void readingOrderIgnoresMagazineIssuesAndIncludedChapters() {
        checkReading("[林] 天空 -sky- Ch.1 (COMIC TEST #09)", "[林] 天空 -sky- Ch.2 (COMIC TEST #14)",
            "[林][天空 -sky- 第4话]", "[林][天空 -sky- 第5话(附第6话生肉)]",
            "[林][天空 -sky- 第6话]", "[林][天空 -sky- 第7话]", "[林][天空 4Pリーフレット]");
    }
    @Test public void readingOrderRecognizesChangingSignatureAndClippedDuplicate() {
        checkReading("[画社 (Z小林)] 远航", "(C82) [画社 (Z小林)] 远航2[CE家族社]",
            "[画社(Z小林)][远航3]", "小林)] 远航3", "[画社 (A)] 远航4",
            "[画社 (A)] 远航5", "[画社 (Z小林)] 远航6", "[画社 (Z小林)] 花-远航6番外编-");
        checkReading("[画社 (Z小林)] 远航2", "[画社 (Z小林)] 远航3", "小林)] 远航3",
            "[画社 (Z小林)] 远航4", "小林)] 远航9");
    }
    @Test public void readingOrderRequiresContinuityAndCommonCircle() {
        checkReading("[乙社 (A)] 星海3", "[乙社 (A)] 星海4", "[甲社 (Z)] 星海1", "[甲社 (Z)] 星海2");
        checkReading("[甲社 (A)] 星海2", "[甲社 (A)] 星海3", "[甲社 (Z)] 星海1", "[甲社 (Z)] 星海2");
        checkReading("[甲社 (A)] 星海5", "[甲社 (A)] 星海6", "[甲社 (Z)] 星海1", "[甲社 (Z)] 星海2");
    }
    @Test public void readingOrderGroupsUnnumberedBooksAndChapters() {
        checkReading("abc","abc第2话","abc 3");
        checkReading("[松] 星海13 (オリジナル)","[松] 归途-星海13番外编- [中国翻译]","[松] 星海14 (オリジナル)");
        checkReading("星海 第1卷","星海 第2卷","星海 番外","星海 总集篇 第1卷","星海 总集篇 第2卷");
        checkReading("[甲漢化組] 天空序章〜起点〜","天空2～前編～","[乙汉化] 天空2～後編～","天空第3话～远方～ [DL版]");
        checkReading("abc 序章","abc","abc第1话","abc第2话 前编","abc第2话 后编","abc 3","abc 第四话","abc 5","abc10","abc 最终话","abc 后日谈","abc 番外");
        checkReading("前編","中篇","后编");
        checkReading("甲 前编","甲 后编","乙（上）","乙（中）","乙（下）");
        checkReading("序章","第1卷 序章","第1卷 第2话","第1卷 终章","第2卷 序章","第2卷 第3话","第2卷 第3话 番外","第2卷 第4话","终章");
        checkReading("ABC prologue","abc１","abc 2.5","abc 第十一话","abc Epilogue","abc 番外 第2话","abc 番外10");
        checkReading("序章：启程","第1话：初见","[汉化] 第２話 前編","第2話（中篇）","第2话：後編","第3话 [中文]","最終回","後記","特別篇");
        checkReading("[A] 星海序章","[A] 星海2前编","[A] 星海2后编","[A] 星海3","[A] 星海终章","[B] 星海序章","[B] 星海终章");
    }
    @Test public void readingOrderInfersOnlyDistinctSubtitleAfterThreeDifferentChapters() {
        String first="[小林] 星海",second="[画室 (小林)] 星海2～归 航～",
            copy="[甲汉化组] [画室 (小林)] 星海2～归航～ (原作)",third="[小林] 星海3〜归航！〜",
            fourth="[小林] 星海４～归航～ [DL版]",extra="[小林] 星海 岛上的一天 [中国翻译]";
        checkReading(first,second,copy,third,fourth,"[小林] 星海终章","[小林] 星海后日谈",extra,
            "[小林] 星海特典","[小林] 星海总集篇");
        checkReading(first,extra,second,copy,third);
        checkReading(first,extra,second,copy,third,"[小林] 星海4～春日～");
        checkReading(first,extra,second,copy,third,"[小林] 星海4");
        checkReading(first,"[小林] 星海 归航！",second,copy,third,fourth);
    }
    @Test public void readingOrderCompilationsAreLastWithinTheirOwnSeries() {
        for(String suffix:new String[]{"总集篇","总集编 [买动漫] [全彩]","總集篇 (オリジナル)",
                "総集編（フルカラー）","合集","合订本","合本版"}) {
            checkReading("a第2话","a第2话番外","a第3话","a终章","a后日谈","[AI Generated] a番外：旅途",
                "a特典","a"+suffix,"b第1话","b合集");
        }
        checkReading("星海1","星海3","星海外传","星海总集篇2","星海总集篇10");
    }
    @Test public void readingOrderDefaultLibraryFindsSeriesBeforeAuthorFallback() {
        checkReading("[A] 星海1","[A] 星海2","[A] 星海特典","[A] 星海系列总集篇","[A] 月光1","[A] 月光2");
        checkReading("[A] 星海1","[A] 星海2","[A] 星海归航总集篇","[A] 月光1","[A] 月光2");
        checkReading("[A] 星海东京1","[A] 星海东京2","[A] 星海京都1","[A] 星海京都2","[A] 月光1","[A] 月光2",
            "[A] 星海总集篇","[B] 出发1","[B] 出发2");
        checkReading("[A] a1","[A] a2","[A] b1","[A] b2","[A] 0作品总集篇","[B] a1","[B] a2");
        checkReading("[A] 星海1","[A] 星海2","星海总集篇","[B] 星空1","[B] 星空2");
        checkReading("[A] 星海1","[A] 星海2","[B] 星海1","[B] 星海2","星海总集篇");
        checkReading("[A] 星海总集篇","[B] 星海1","[B] 星海2","无关作品","Z");
    }
    @Test public void readingOrderCompilationUsesWholeNamedCollection()throws Exception {
        String total="[画社 (林)] A作品总集編";
        String folder=library.createCollection("作品");
        for(String t:new String[]{total,"[林] 月光1","[林] 月光2","[林] 月光番外"})book(t,false,1,folder);
        library.importFound(comics);
        List<LibraryStore.Entry> visible=library.browse("",false,folder);
        assertEquals(Arrays.asList("[林] 月光1","[林] 月光2","[林] 月光番外",total),
            titles(LibrarySort.sorted(context,visible,"reading")));
        assertEquals(total,LibrarySort.sorted(context,visible,"reading",true).get(0).title);
        for(String t:new String[]{"[张] 其他","未署名"}) {
            List<LibraryStore.Entry> all=new ArrayList<>(visible);
            all.add(book(t,false,1,folder));
            assertEquals(total,LibrarySort.sorted(context,visible,"reading",false,all).get(0).title);
        }
        List<String> expected=Arrays.asList("[林] a1","[林] a2","[林] a总集篇","[林] b1","[林] b2",total);
        List<String> source=new ArrayList<>(expected);
        Collections.reverse(source);
        source.sort(ReadingOrder.comparator(source,source));
        assertEquals(expected,source);
    }
    @Test public void readingOrderKeepsUnrelatedNames() {
        List<String> names=new ArrayList<>(Arrays.asList("海上","海","序章的秘密","雨中","在路上","雨","weekend","夏","夏99999999999999999999","夏100000000000000000000","安阿","鞍阿",""));
        names.addAll(Arrays.asList("[甲] 星海2～春～","[乙] 星海3～夏～","[甲] 星海传4～秋～",
            "[甲] 星海 其他作品","[甲] 星海1～3","[甲] 星海2～春～ [DL版]"));
        List<String> natural=new ArrayList<>(names);
        natural.sort((a,b)->NameSort.compare(NameSort.key(a),NameSort.key(b)));
        names.sort(ReadingOrder.comparator(names));
        assertEquals(natural,names);
    }
    @Test public void readingOrderInCollectionHandlesCreditsSubtitlesAndTwoEditions()throws Exception {
        String folder=library.createCollection("测试集");
        String[] sample={
            "[甲汉化组] [画室 (小林)] 星海4～夏日～",
            "[A个人汉化] [画室 (小林)] 星海2 ～春天～",
            "[A个人汉化](同人志) [画室 (小林)] 星海３〜初夏！〜",
            "[丙汉化] [画室 (小林)] 星海5～秋天～ [中国翻译] [DL版]",
            "[画室 (小林)] 星海6～冬天～ [DL版]",
            "[画室 (小林)] 星海2～春天～ (原作)",
            "[小林] 星海 另一个故事 [中国翻译]"
        };
        for(String t:sample)book(t,false,1,folder);
        assertEquals(7,library.importFound(comics));
        List<String> natural=titles(LibrarySort.sorted(context,comics,"name"));
        List<String> up=Arrays.asList(sample[6],sample[1],sample[5],sample[2],sample[0],sample[3],sample[4]);
        List<String> down=new ArrayList<>(up);Collections.reverse(down);
        assertNotEquals(natural,up);
        controller=Robolectric.buildActivity(Activity.class);Activity activity=controller.get();
        activity.setTheme(android.R.style.Theme_Material_Light_NoActionBar);controller.setup();
        screen=new LibraryScreen(activity,Store.get(activity));screen.show();settle();
        AdapterView<?> list=(AdapterView<?>)field(screen,"list");
        assertTrue(list.performItemClick(new View(activity),0,0));settle();
        assertEquals(folder,field(screen,"collection"));
        for(int i=0;i<3;i++) {
            ((Button)field(screen,"sortButton")).performClick();
            PopupMenu popup=ShadowPopupMenu.getLatestPopupMenu();
            shadowOf(popup).getOnMenuItemClickListener().onMenuItemClick(popup.getMenu().getItem(i==2?0:5));
            popup.dismiss();settle();
            @SuppressWarnings("unchecked") List<LibraryStore.Entry> entries=(List<LibraryStore.Entry>)field(screen,"entries");
            assertEquals(i==0?up:i==1?down:natural,titles(entries));
        }
    }
    @Test public void readingOrderMenuReversesOnlyWithinGroupsAndSwitchesBack()throws Exception {
        library.createCollection("夹10");library.createCollection("夹2");
        book("星 后编",true,1,"");book("星 前编",true,1,"");
        for(String t:new String[]{"abc 3","abc第2话","abc"})book(t,false,1,"");
        library.importFound(comics);
        controller=Robolectric.buildActivity(Activity.class);Activity activity=controller.get();
        activity.setTheme(android.R.style.Theme_Material_Light_NoActionBar);controller.setup();
        screen=new LibraryScreen(activity,Store.get(activity));screen.show();settle();
        List<String> up=Arrays.asList("夹2","夹10","星 前编","星 后编","abc","abc第2话","abc 3");
        List<String> down=Arrays.asList("夹10","夹2","星 后编","星 前编","abc 3","abc第2话","abc");
        List<String> natural=Arrays.asList("夹2","夹10","星 后编","星 前编","abc","abc 3","abc第2话");
        int i=0;
        for(String text:new String[]{"阅读顺序","阅读顺序  ↑","阅读顺序  ↓","名称"}) {
            ((Button)field(screen,"sortButton")).performClick();
            PopupMenu popup=ShadowPopupMenu.getLatestPopupMenu();
            android.view.MenuItem choice=popup.getMenu().getItem(i==3?0:5);
            assertEquals(text,choice.getTitle().toString());
            shadowOf(popup).getOnMenuItemClickListener().onMenuItemClick(choice);popup.dismiss();settle();
            @SuppressWarnings("unchecked") List<LibraryStore.Entry> entries=(List<LibraryStore.Entry>)field(screen,"entries");
            assertEquals(i==3?natural:i==1?down:up,titles(entries));i++;
        }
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
        for(String mode:new String[]{"name","reading","pages","time","chapters"})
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
