package app.jmbatch.android;

import android.app.usage.StorageStats;
import android.app.usage.StorageStatsManager;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.database.Cursor;
import android.net.Uri;
import android.os.CancellationSignal;
import android.os.Environment;
import android.os.StatFs;
import android.os.storage.StorageManager;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;
import android.text.format.Formatter;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** A snapshot of internal storage and the app's managed files on each storage location. */
final class StorageUsage {
    long capacity, phoneBytes, allBytes;
    boolean partial, unknownVolume;
    long bookBytes;
    long available = -1, cacheBytes;
    final List<Book> books = new ArrayList<>();
    private final Map<Uri, Book> bookIndex = new HashMap<>();
    private static final Pattern ALBUM_NAME = Pattern.compile("JM[0-9]{1,10}-.+-[0-9a-f]{8}");
    private static final Pattern ARCHIVE_NAME = Pattern.compile("JM[0-9]{1,10}-.+-[0-9a-f]{8}\\.(?:pdf|zip)", Pattern.CASE_INSENSITIVE);

    static final class Book {
        final String title, id, format;
        long bytes = -1;
        LibraryStore.Entry entry;
        Uri uri;

        Book(String title, String id, String format) {
            this.title = title.trim().isEmpty() ? "JM" + id : title.trim();
            this.id = id;
            this.format = format;
        }

        static Book fromName(String name, boolean folder) {
            String stem = folder ? name : name.substring(0, name.length() - 4);
            String title = ALBUM_NAME.matcher(stem).matches()
                    ? stem.substring(stem.indexOf('-') + 1, stem.lastIndexOf('-')) : stem;
            return new Book(title, LibraryRules.idFromName(name),
                    folder ? "images" : name.substring(name.length() - 3).toLowerCase(Locale.ROOT));
        }

        String info(Context context) {
            String size = bytes < 0 ? "无法读取" : Formatter.formatShortFileSize(context, bytes);
            return id.isEmpty() ? size : id + " · " + size;
        }
    }

    static StorageUsage read(Context context, Store store, CancellationSignal cancel) {
        return read(context, store, cancel, false);
    }

    static StorageUsage read(Context context, Store store, CancellationSignal cancel, boolean detailed) {
        cancel.throwIfCanceled();
        StorageUsage usage = new StorageUsage();
        StorageStatsManager stats = context.getSystemService(StorageStatsManager.class);
        try {
            if (stats != null) usage.capacity = stats.getTotalBytes(StorageManager.UUID_DEFAULT);
        } catch (IOException | RuntimeException ignored) { }
        if (usage.capacity <= 0) {
            try {
                usage.capacity = new StatFs(Environment.getDataDirectory().getPath()).getTotalBytes();
            } catch (RuntimeException unavailable) { usage.capacity = 0; }
        }
        try {
            if (stats == null) throw new IOException();
            StorageStats own = stats.queryStatsForUid(StorageManager.UUID_DEFAULT, android.os.Process.myUid());
            // Data already includes cache and the app-specific external files (default comics).
            usage.phoneBytes = own.getAppBytes() + own.getDataBytes();
            if (usage.phoneBytes == 0) throw new IOException();
        } catch (IOException | RuntimeException unavailable) {
            usage.phoneBytes = usage.readAppFiles(context, cancel);
            usage.partial = true;
        }
        usage.allBytes = usage.phoneBytes;
        if (detailed) {
            try {
                usage.available = new StatFs(Environment.getDataDirectory().getPath()).getAvailableBytes();
            } catch (RuntimeException ignored) { }
            File work = new File(context.getFilesDir(), "work");
            usage.cacheBytes = fileBytes(Collections.singleton(work), cancel, true);
        }
        // Prefer catalogue names when multiple tree grants refer to one document.
        Set<Uri> exports = new LinkedHashSet<>();
        Map<String, Set<String>> folders = new HashMap<>();
        folders.put(store.settings.outputUri, new HashSet<>());
        try {
            for (LibraryStore.Entry book : LibraryStore.get(context).list("", false)) {
                cancel.throwIfCanceled();
                Uri uri = Uri.parse(book.uri);
                exports.add(uri);
                if (detailed) {
                    Book item = new Book(book.title, book.id, book.format);
                    item.entry = book;
                    usage.bookIndex.put(uri, item);
                }
                folders.computeIfAbsent(book.tree, key -> new HashSet<>());
            }
        } catch (IOException unavailable) {
            usage.partial = true;
        }
        for (Store.Task task : store.snapshot()) {
            cancel.throwIfCanceled();
            if (!task.resultUri.isEmpty()) {
                Uri uri = Uri.parse(task.resultUri);
                exports.add(uri);
                if (detailed && "done".equals(task.status))
                    usage.bookIndex.putIfAbsent(uri, new Book(task.title, task.id, task.settings.format));
            }
            if (!task.cleanupUri.isEmpty()) exports.add(Uri.parse(task.cleanupUri));
            Set<String> numeric = folders.computeIfAbsent(task.settings.outputUri, key -> new HashSet<>());
            if (task.settings.numericFilename) numeric.add(task.id + "." + task.settings.format);
        }
        folders.remove("");
        if (detailed) usage.findLocalBooks(context, exports, cancel);
        for (Map.Entry<String, Set<String>> folder : folders.entrySet())
            usage.findOutputs(context, Uri.parse(folder.getKey()), folder.getValue(), exports, cancel, detailed);
        usage.addDocuments(context, exports, cancel);
        usage.books.sort(Comparator.comparingLong((Book b) -> b.bytes).reversed()
                .thenComparing(b -> b.title, String.CASE_INSENSITIVE_ORDER).thenComparing(b -> b.id));
        return usage;
    }

    private void findLocalBooks(Context context, Set<Uri> exports, CancellationSignal cancel) {
        File root = AlbumStorage.root(context);
        if (!root.exists()) return;
        File[] files = root.listFiles();
        if (files == null) { partial = true; return; }
        for (File file : files) {
            cancel.throwIfCanceled();
            String name = file.getName();
            if (name.startsWith(".") || name.contains(".partial") || Files.isSymbolicLink(file.toPath())) continue;
            boolean folder = file.isDirectory();
            if (folder ? ALBUM_NAME.matcher(name).matches() || name.matches("[0-9]{1,10}") : LibraryRules.supported(name)) {
                Uri uri = ExportProvider.uri(context, file);
                exports.add(uri);
                if (!bookIndex.containsKey(uri)) bookIndex.put(uri, Book.fromName(name, folder));
            }
        }
    }

    private long readAppFiles(Context context, CancellationSignal cancel) {
        ApplicationInfo app = context.getApplicationInfo();
        Set<File> roots = new HashSet<>();
        roots.add(context.getDataDir());
        roots.add(context.getExternalFilesDir(null));
        roots.add(context.getExternalCacheDir());
        if (app.sourceDir != null) roots.add(new File(app.sourceDir));
        if (app.splitSourceDirs != null)
            for (String split : app.splitSourceDirs) roots.add(new File(split));
        if (app.nativeLibraryDir != null) roots.add(new File(app.nativeLibraryDir));
        roots.remove(null);
        return fileBytes(roots, cancel, false);
    }

    private static long fileBytes(Set<File> roots, CancellationSignal cancel, boolean requireComplete) {
        ArrayDeque<File> pending = new ArrayDeque<>(roots);
        Set<File> visited = new HashSet<>();
        long sum = 0;
        while (!pending.isEmpty()) {
            cancel.throwIfCanceled();
            File file = pending.pop();
            if (Files.isSymbolicLink(file.toPath()) || !visited.add(file)) continue;
            if (file.isDirectory()) {
                File[] children = file.listFiles();
                if (children != null) Collections.addAll(pending, children);
                else if (requireComplete) return -1;
            } else if (file.isFile()) {
                sum += file.length();
            }
        }
        return sum;
    }

    private enum Location { APP, PHONE, OTHER, UNKNOWN }

    private static Location location(Context context, Uri uri, String id) {
        String pkg = context.getPackageName();
        String authority = uri.getAuthority();
        if ((pkg + ".exports").equals(authority) || (pkg + ".documents").equals(authority))
            return Location.APP;
        String relative;
        if ("com.android.externalstorage.documents".equals(authority)) {
            if (id.startsWith("home:")) return Location.PHONE;
            if (!id.startsWith("primary:")) return id.contains(":") ? Location.OTHER : Location.UNKNOWN;
            relative = id.substring("primary:".length());
        } else if ("com.android.providers.downloads.documents".equals(authority) && id.startsWith("raw:")) {
            String root = Environment.getExternalStorageDirectory().getAbsolutePath() + "/";
            if (!id.substring(4).startsWith(root)) return Location.UNKNOWN;
            relative = id.substring(4 + root.length());
        } else {
            return Location.UNKNOWN;
        }
        for (String parent : new String[]{"Android/data/", "Android/media/", "Android/obb/"})
            if ((relative + "/").startsWith(parent + pkg + "/")) return Location.APP;
        return Location.PHONE;
    }

    private static final String[] COLUMNS = {Document.COLUMN_DOCUMENT_ID, Document.COLUMN_MIME_TYPE,
            Document.COLUMN_SIZE};

    private void findOutputs(Context context, Uri tree, Set<String> numeric, Set<Uri> exports, CancellationSignal cancel, boolean detailed) {
        try {
            String root = DocumentsContract.getTreeDocumentId(tree);
            Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, root);
            String[] columns = {Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE};
            try (Cursor rows = context.getContentResolver().query(children, columns, null, null, null, cancel)) {
                if (rows == null) { partial = true; return; }
                while (rows.moveToNext()) {
                    cancel.throwIfCanceled();
                    String name = rows.getString(1);
                    if (name == null || rows.isNull(0)) continue;
                    boolean folder = Document.MIME_TYPE_DIR.equals(rows.getString(2));
                    if (folder ? ALBUM_NAME.matcher(name).matches() : ARCHIVE_NAME.matcher(name).matches() || numeric.contains(name)) {
                        Uri uri = DocumentsContract.buildDocumentUriUsingTree(tree, rows.getString(0));
                        exports.add(uri);
                        if (detailed && !bookIndex.containsKey(uri)) bookIndex.put(uri, Book.fromName(name, folder));
                    }
                }
            }
        } catch (RuntimeException unavailable) {
            cancel.throwIfCanceled();
            partial = true;
        }
    }

    void addDocuments(Context context, Set<Uri> exports, CancellationSignal cancel) {
        Set<Uri> seen = new HashSet<>();
        Set<File> localBooks = new HashSet<>();
        for (Uri uri : exports) {
            cancel.throwIfCanceled();
            Book book = bookIndex.remove(uri);
            if (book != null) book.uri = uri;
            long bytes = 0;
            boolean found = false, incomplete = false;
            try {
                if ((context.getPackageName() + ".exports").equals(uri.getAuthority())) {
                    // StorageStats already includes the app's default directory.
                    // Its files contribute to the breakdown only, never to the total again.
                    if (book != null) {
                        File file = AlbumStorage.local(context, uri);
                        if (file != null && file.exists() && localBooks.add(file))
                            record(book, fileBytes(Collections.singleton(file), cancel, true));
                    }
                    continue;
                }
                String id = DocumentsContract.getDocumentId(uri);
                Location place = location(context, uri, id);
                if ((place == Location.APP && book == null) || seen.contains(DocumentsContract.buildDocumentUri(uri.getAuthority(), id)))
                    continue;
                ArrayDeque<Uri> queries = new ArrayDeque<>();
                queries.add(uri);
                while (!queries.isEmpty()) {
                    cancel.throwIfCanceled();
                    try (Cursor rows = context.getContentResolver().query(queries.pop(), COLUMNS,
                            null, null, null, cancel)) {
                        if (rows == null) { partial = incomplete = true; continue; }
                        while (rows.moveToNext()) {
                            cancel.throwIfCanceled();
                            String child = rows.getString(0);
                            // Different SAF grants can refer to the very same document.
                            if (!seen.add(DocumentsContract.buildDocumentUri(uri.getAuthority(), child))) continue;
                            found = true;
                            if (Document.MIME_TYPE_DIR.equals(rows.getString(1))) {
                                queries.push(DocumentsContract.buildChildDocumentsUriUsingTree(uri, child));
                            } else if (!rows.isNull(2) && rows.getLong(2) >= 0) {
                                long size = rows.getLong(2);
                                bytes += size;
                                if (place != Location.APP) allBytes += size;
                                if (place == Location.PHONE) phoneBytes += size;
                                if (place == Location.UNKNOWN) unknownVolume = true;
                            } else {
                                partial = incomplete = true;
                            }
                        }
                    }
                }
            } catch (IOException | RuntimeException unavailable) {
                cancel.throwIfCanceled();
                partial = incomplete = true;
            }
            if (book != null && (found || incomplete)) record(book, incomplete ? -1 : bytes);
        }
    }

    private void record(Book book, long bytes) {
        book.bytes = bytes;
        if (bytes < 0) partial = true;
        else bookBytes += bytes;
        books.add(book);
    }

    double percent() {
        return capacity > 0 ? Math.min(100.0, 100.0 * phoneBytes / capacity) : 0;
    }

    String percentText() {
        double value = percent();
        return value > 0 && value < 0.1 ? "<0.1%" : String.format(Locale.ROOT, "%.1f%%", value);
    }

    String notes(Context context) {
        String text = capacity > 0 ? "" : "手机总容量暂时无法读取";
        if (allBytes != phoneBytes || capacity <= 0)
            text += "\n各位置合计 " + Formatter.formatShortFileSize(context, allBytes);
        if (unknownVolume) text += "\n无法识别存储卷的漫画仅计入合计";
        if (partial) text += "\n部分数据无法读取，仅显示已统计的占用";
        return text.trim();
    }

    String describe(Context context) {
        String notes = notes(context);
        if (capacity <= 0) return notes;
        return "手机内置存储 " + Formatter.formatShortFileSize(context, phoneBytes) +
                " / " + Formatter.formatShortFileSize(context, capacity) + " · " + percentText()
                + (notes.isEmpty() ? "" : "\n" + notes);
    }
}
