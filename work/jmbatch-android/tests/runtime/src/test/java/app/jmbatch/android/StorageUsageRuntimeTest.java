package app.jmbatch.android;

import android.app.Activity;
import android.app.usage.StorageStats;
import android.app.usage.StorageStatsManager;
import android.content.*;
import android.content.pm.ProviderInfo;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.*;
import android.provider.DocumentsContract;
import android.view.View;
import android.widget.*;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.robolectric.shadows.ShadowContentResolver;
import org.robolectric.util.ReflectionHelpers;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(manifest=Config.NONE,sdk={29,35},qualifiers="w360dp-h800dp-mdpi",
        shadows={StorageUsageRuntimeTest.StatsService.class})
@LooperMode(LooperMode.Mode.PAUSED)
public class StorageUsageRuntimeTest {
    static final String DISK = "com.android.externalstorage.documents";
    static long appBytes;
    Context context;
    Store store;

    @Implements(StorageStatsManager.class)
    public static class StatsService {
        @Implementation protected long getTotalBytes(UUID volume) { return 100_000; }
        @Implementation protected StorageStats queryStatsForUid(UUID volume, int uid) throws IOException {
            if (appBytes < 0) throw new IOException();
            StorageStats stats = ReflectionHelpers.newInstance(StorageStats.class);
            ReflectionHelpers.setField(stats, "codeBytes", appBytes);
            ReflectionHelpers.setField(stats, "dataBytes", 300L);
            ReflectionHelpers.setField(stats, "cacheBytes", 100L);
            return stats;
        }
    }

    @Before public void setUp() throws Exception {
        context = RuntimeEnvironment.getApplication();
        appBytes = 100;
        for (Class<?> type : new Class<?>[]{Store.class, LibraryStore.class})
            ReflectionHelpers.setStaticField(type, "instance", null);
        store = Store.get(context);
    }

    private Uri document(String authority, String tree, String id) {
        return DocumentsContract.buildDocumentUriUsingTree(DocumentsContract.buildTreeDocumentUri(authority, tree), id);
    }

    private void provider(String authority) {
        MockDocuments provider = new MockDocuments();
        ProviderInfo info = new ProviderInfo();
        info.authority = authority;
        provider.attachInfo(context, info);
        ShadowContentResolver.registerProviderInternal(authority, provider);
    }

    public static class MockDocuments extends ContentProvider {
        public boolean onCreate() { return true; }
        public Cursor query(Uri uri, String[] projection, String sel, String[] args, String order) {
            String id = DocumentsContract.getDocumentId(uri);
            if (id.endsWith("revoked")) throw new SecurityException();
            MatrixCursor rows = new MatrixCursor(projection);
            if (Arrays.asList(projection).contains(DocumentsContract.Document.COLUMN_DISPLAY_NAME)) {
                for (String name : new String[]{"notes.pdf","999.zip","123.zip","JM456-sample-01234567.pdf"})
                    rows.addRow(new Object[]{id + "/" + name, name, "application/octet-stream"});
                return rows;
            }
            if (id.endsWith("gone")) return rows;
            if ("children".equals(uri.getLastPathSegment())) {
                rows.addRow(new Object[]{id + "/page.jpg", "image/jpeg", 29L});
                rows.addRow(new Object[]{id + "/manifest", "application/json", 3L});
            } else if (id.endsWith("album")) {
                rows.addRow(new Object[]{id, DocumentsContract.Document.MIME_TYPE_DIR, null});
            } else {
                rows.addRow(new Object[]{id, "application/zip", id.endsWith("unknown-size") ? null : 10L});
            }
            return rows;
        }
        public String getType(Uri uri) { return null; }
        public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
        public int update(Uri uri, ContentValues values, String where, String[] args) { throw new UnsupportedOperationException(); }
        public int delete(Uri uri, String where, String[] args) { throw new UnsupportedOperationException(); }
    }

    @Test public void internalAppDataIncludesDefaultComicsAndCacheOnce() {
        Store.Task done = new Store.Task("123", store.settings);
        done.resultUri = "content://" + context.getPackageName() + ".exports/comic.pdf";
        store.tasks.add(done);
        StorageUsage usage = StorageUsage.read(context, store, new CancellationSignal());
        assertEquals(400, usage.phoneBytes);
        assertEquals(400, usage.allBytes);
        assertEquals(100_000, usage.capacity);
        assertEquals(.4, usage.percent(), .00001);
        assertFalse(usage.partial);
    }

    @Test public void sharedAlbumsArchivesAndAliasedTreeGrantsAreCountedOnce() {
        provider(DISK);
        StorageUsage usage = new StorageUsage();
        usage.addDocuments(context, new HashSet<>(Arrays.asList(
            document(DISK, "primary:", "primary:Books/album"),
            document(DISK, "primary:Books", "primary:Books/album"),
            document(DISK, "primary:Books", "primary:Books/book.zip"),
            document(DISK, "primary:Books", "primary:Books/gone"),
            document(DISK, "primary:", "primary:Android/data/" + context.getPackageName() + "/files/own"),
            document(DISK, "ABCD-1234:", "ABCD-1234:other.zip"))), new CancellationSignal());
        assertEquals(42, usage.phoneBytes);
        assertEquals(52, usage.allBytes);
        assertFalse(usage.partial);
        assertFalse(usage.unknownVolume);
    }

    @Test public void unknownProviderUnknownSizeAndRevokedGrantPreserveKnownTotals() {
        provider("test.books");
        StorageUsage usage = new StorageUsage();
        usage.addDocuments(context, new HashSet<>(Arrays.asList(document("test.books","root","book"),
            document("test.books","root","unknown-size"), document("test.books","root","revoked"))), new CancellationSignal());
        assertEquals(10, usage.allBytes);
        assertEquals(0, usage.phoneBytes);
        assertTrue(usage.partial);
        assertTrue(usage.unknownVolume);
    }

    @Test public void findsRecognizableDownloadsEvenAfterLibraryRecordRemoval() {
        provider(DISK);
        store.settings.outputUri = DocumentsContract.buildTreeDocumentUri(DISK,"primary:Books").toString();
        Store.Task task = new Store.Task("123", store.settings);
        task.settings.numericFilename = true;
        task.settings.format = "zip";
        store.tasks.add(task);
        StorageUsage usage = StorageUsage.read(context, store, new CancellationSignal());
        assertEquals(420, usage.phoneBytes);
        assertEquals(420, usage.allBytes);
        assertFalse(usage.partial);
    }

    @Test public void breakdownSeparatesAppFilesFromCacheAndCountsFoldersOnce() throws Exception {
        File root = AlbumStorage.root(context);
        File album = new File(root, "JM100-original-01234567");
        File chapter = new File(album, "chapter");
        assertTrue(chapter.mkdirs());
        File page = new File(chapter, "01.jpg");
        Files.write(page.toPath(), new byte[48]);
        Files.write(new File(album, "index.json").toPath(), new byte[3]);
        Files.write(new File(root, "123.zip").toPath(), new byte[21]);
        Files.write(new File(root, ".partial.zip").toPath(), new byte[100]);
        Store.Task done = new Store.Task("100", store.settings);
        done.title = "下载标题";
        done.status = "done";
        done.resultUri = ExportProvider.uri(context, album).toString();
        store.tasks.add(done);
        File work = new File(context.getFilesDir(), "work/task");
        assertTrue(work.mkdirs());
        Files.write(new File(work, "cache").toPath(), new byte[13]);
        LibraryStore.Entry entry = new LibraryStore.Entry("100", "书架标题", done.resultUri, "", "", "images", false, "", 3, 120);
        LinkedHashMap<String,LibraryStore.Entry> library = new LinkedHashMap<>();
        library.put(entry.uri, entry);
        ReflectionHelpers.setField(LibraryStore.get(context), "entries", library);

        StorageUsage usage = StorageUsage.read(context, store, new CancellationSignal(), true);
        assertEquals(400, usage.allBytes);
        assertEquals(400, usage.phoneBytes);
        assertEquals(72, usage.bookBytes);
        assertEquals(13, usage.cacheBytes);
        assertEquals(2, usage.books.size());
        assertEquals("书架标题", usage.books.get(0).title);
        assertEquals("100 · " + android.text.format.Formatter.formatShortFileSize(context, 51),
                usage.books.get(0).info(context));
        assertEquals(entry.uri, usage.books.get(0).uri.toString());
        assertSame(entry, usage.books.get(0).entry);
        assertNull(usage.books.get(1).entry);
        assertEquals(51, usage.books.get(0).bytes);
        assertEquals(21, usage.books.get(1).bytes);
        assertEquals(48, page.length());
        assertSame(entry, LibraryStore.get(context).list("", false).get(0));
        assertTrue(StorageUsage.read(context, store, new CancellationSignal()).books.isEmpty());
    }

    @Test public void breakdownOrdersAllLocationsAndReportsRevokedBooksLast() throws Exception {
        provider(DISK);
        LinkedHashMap<String,LibraryStore.Entry> library = new LinkedHashMap<>();
        for (String id : new String[]{"primary:Books/album", "primary:Books/gone", "primary:Books/revoked",
                "primary:Books/unknown-size", "ABCD-1234:other.zip", "primary:Books/album"}) {
            Uri uri = document(DISK, "grant" + library.size(), id);
            LibraryStore.Entry entry = new LibraryStore.Entry("456", "记录" + library.size(), uri.toString(), "",
                    "", id.endsWith("album") ? "images" : "zip", id.endsWith("zip"), "collection:1");
            library.put(entry.uri, entry);
        }
        ReflectionHelpers.setField(LibraryStore.get(context), "entries", library);
        StorageUsage usage = StorageUsage.read(context, store, new CancellationSignal(), true);
        assertEquals(432, usage.phoneBytes);
        assertEquals(442, usage.allBytes);
        assertEquals(42, usage.bookBytes);
        assertTrue(usage.partial);
        assertEquals(4, usage.books.size());
        assertEquals(32, usage.books.get(0).bytes);
        assertEquals(10, usage.books.get(1).bytes);
        assertEquals(-1, usage.books.get(2).bytes);
        assertTrue(usage.books.get(2).info(context).endsWith("无法读取"));
        assertEquals(-1, usage.books.get(3).bytes);
    }

    @Test public void breakdownIncludesRecognizableArchivesAndHonorsCancellation() {
        provider(DISK);
        store.settings.outputUri = DocumentsContract.buildTreeDocumentUri(DISK,"primary:Books").toString();
        CancellationSignal cancel = new CancellationSignal();
        StorageUsage usage = StorageUsage.read(context, store, cancel, true);
        assertEquals(1, usage.books.size());
        assertEquals("sample", usage.books.get(0).title);
        assertEquals(10, usage.bookBytes);
        cancel.cancel();
        assertThrows(OperationCanceledException.class, () -> StorageUsage.read(context, store, cancel, true));
    }

    @Test public void fallbackReflectsRealFilesGrowingAndBeingDeleted() throws Exception {
        appBytes = -1;
        File book = new File(context.getExternalFilesDir(null), "example.zip");
        Files.write(book.toPath(), new byte[10]);
        StorageUsage first = StorageUsage.read(context, store, new CancellationSignal());
        assertTrue(first.partial);
        Files.write(book.toPath(), new byte[60]);
        assertEquals(first.phoneBytes + 50, StorageUsage.read(context, store, new CancellationSignal()).phoneBytes);
        assertTrue(book.delete());
        assertEquals(first.phoneBytes - 10, StorageUsage.read(context, store, new CancellationSignal()).phoneBytes);
    }

    @Test public void downloadSettingsShowsAndRefreshesTheMeter() throws Exception {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().visible().get();
        GithubUpdates updates = new GithubUpdates(activity, new Button(activity));
        SettingsScreen screen = new SettingsScreen(activity, store, updates, () -> {}, () -> new TextView(activity), () -> {});
        java.util.concurrent.atomic.AtomicBoolean opened = new java.util.concurrent.atomic.AtomicBoolean();
        View page = screen.build(() -> {}, () -> opened.set(true));
        activity.setContentView(page);
        StorageUsageView meter = RedesignRuntimeTest.find(page, StorageUsageView.class, null);
        assertNotNull(meter);
        Button clear = RedesignRuntimeTest.find(page, Button.class, "清除缓存");
        Button details = RedesignRuntimeTest.find(page, Button.class, "详情");
        assertSame(clear.getParent(), details.getParent());
        assertEquals(1, ((LinearLayout) clear.getParent()).indexOfChild(details));
        details.performClick();
        assertTrue(opened.get());
        ProgressBar bar = RedesignRuntimeTest.find(meter, ProgressBar.class, null);
        waitFor(bar, 40);
        appBytes = 700;
        RedesignRuntimeTest.find(meter, Button.class, "刷新").performClick();
        waitFor(bar, 100);
        assertTrue(((TextView)meter.getChildAt(1)).getText().toString().contains("1.0%"));
        activity.setContentView(new View(activity));
        screen.refreshStorage();
        assertFalse(meter.isAttachedToWindow());
    }

    private void waitFor(ProgressBar bar, int expected) throws Exception {
        long deadline = System.nanoTime() + 5_000_000_000L;
        while (bar.getProgress() != expected && System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idle();
            Thread.sleep(10);
        }
        assertEquals(expected, bar.getProgress());
    }

    @Test @Config(sdk=35) @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void narrowDownloadSettingsRendersTheMeter() throws Exception {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().visible().get();
        appBytes = 24_700;
        SettingsScreen screen = new SettingsScreen(activity, store, new GithubUpdates(activity, new Button(activity)),
                () -> {}, () -> new TextView(activity), () -> {});
        View page = screen.build(() -> {}, () -> {});
        activity.setContentView(page);
        StorageUsageView meter = RedesignRuntimeTest.find(page, StorageUsageView.class, null);
        ProgressBar bar = RedesignRuntimeTest.find(meter, ProgressBar.class, null);
        waitFor(bar, 2500);
        page.measure(View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY));
        page.layout(0, 0, 360, 800);
        assertTrue(bar.getWidth() > 140);
        TextView detail = (TextView)meter.getChildAt(1);
        assertTrue(detail.getLayout().getEllipsisCount(0) == 0 && detail.getText().toString().contains("25.0%"));
        android.graphics.Bitmap bitmap = android.graphics.Bitmap.createBitmap(360, 800, android.graphics.Bitmap.Config.ARGB_8888);
        page.draw(new android.graphics.Canvas(bitmap));
        File capture = new File(System.getProperty("jm.test.classes"), "download-storage.png");
        try (java.io.FileOutputStream output = new java.io.FileOutputStream(capture)) {
            assertTrue(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, output));
        }
        bitmap.recycle();
    }
}
