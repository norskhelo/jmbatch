package app.jmbatch.android;

import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.*;
import android.graphics.drawable.ColorDrawable;
import android.text.TextUtils;
import android.text.format.Formatter;
import android.util.LruCache;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.concurrent.*;

/** Storage totals and per-comic sizes, with the library's cover and selection controls. */
final class StorageDetailsView extends LinearLayout {
    private final Activity activity;
    private final LibraryScreen library;
    private final boolean compact;
    private final Runnable refresh;
    private final Button reload, clear, order, remove;
    private final TextView used, count, note, total, message, selection;
    private final Meter bar;
    private final LinearLayout sheet;
    private final ListView list;
    private final Books adapter = new Books();
    private final Map<String,StorageUsage.Book> selected = new LinkedHashMap<>();
    private final LruCache<String,Optional<Bitmap>> covers = new LruCache<>(48);
    private final Set<String> pending = new HashSet<>();
    private final ThreadPoolExecutor worker = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(24), task -> new Thread(task, "jm-storage-covers"));
    private int generation;
    private boolean selecting, descending = true, loading, retryCovers;
    private long totalBytes;

    StorageDetailsView(Activity context, Store store, LibraryScreen library, Runnable close, Runnable refresh) {
        super(context);
        this.activity = context;
        this.library = library;
        this.refresh = refresh;
        setOrientation(VERTICAL);
        setBackgroundColor(Ui.BG);
        setPadding(dp(14), dp(12), dp(14), dp(12));
        Configuration config = getResources().getConfiguration();
        compact = config.screenWidthDp < 350 * config.fontScale;

        LinearLayout heading = row();
        Button back = Ui.button(context, "←", close);
        back.setContentDescription("返回设置");
        back.setTextSize(19);
        Ui.smallIconGlyph(back);
        heading.addView(back);
        TextView title = bold("空间详情", 19);
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, 0, Ui.controlHeight(back), 0);
        title.setSingleLine(true);
        title.setAutoSizeTextTypeUniformWithConfiguration(14, 19, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        heading.addView(title, weight());
        addView(heading);
        Ui.gap(this, 12);

        LinearLayout summary = Ui.column(context);
        LinearLayout panel = card();
        panel.setPadding(dp(14), dp(12), dp(14), dp(13));
        LinearLayout amounts = row();
        used = bold("—", 25);
        used.setSingleLine(true);
        used.setAutoSizeTextTypeUniformWithConfiguration(15, 25, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        amounts.addView(used, weight());
        reload = button("刷新", refresh);
        android.graphics.drawable.Drawable refreshIcon = Ui.icon(context, "refresh");
        refreshIcon.setBounds(0, 0, dp(14), dp(14));
        reload.setCompoundDrawables(refreshIcon, null, null, null);
        reload.setCompoundDrawablePadding(dp(5));
        amounts.addView(reload, spaced(6));
        panel.addView(amounts);
        count = text("", 13, Ui.EMPHASIS);
        count.setPadding(0, dp(5), 0, dp(12));
        panel.addView(count);
        bar = new Meter(context);
        panel.addView(bar, new LayoutParams(-1, dp(8)));
        LinearLayout footer = row();
        footer.setPadding(0, dp(9), 0, 0);
        note = text("", 12, Ui.EMPHASIS);
        footer.addView(note, weight());
        clear = Ui.iconButton(context, "trash", "清除缓存", 13,
                () -> CleanupScreen.show(activity, store, null, refresh));
        footer.addView(clear, spaced(6));
        panel.addView(footer);
        summary.addView(panel);
        Ui.gap(summary, 12);

        LinearLayout content = card();
        LinearLayout controls = row();
        controls.setPadding(dp(12), dp(10), dp(12), dp(10));
        total = text("漫画占用", 13, Ui.EMPHASIS);
        controls.addView(total, weight());
        order = button("从大到小 ↓", this::sort);
        controls.addView(order, spaced(4));
        content.addView(controls);
        divider(content);
        message = text("正在统计存储占用…", 14, Ui.MUTED);
        message.setGravity(Gravity.CENTER);
        message.setPadding(0, dp(26), 0, dp(26));
        content.addView(message);

        // Android 8 and 9 lack the public scrollbar drawable setter.
        list = new ListView(context) {
            final Paint thumb = new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override public void onDrawForeground(Canvas canvas) {
                super.onDrawForeground(canvas);
                int range = computeVerticalScrollRange(), extent = computeVerticalScrollExtent();
                if (range <= extent || extent <= 0) return;
                float h = Math.max(dp(22), getHeight() * (float)extent / range);
                float y = (getHeight() - h) * computeVerticalScrollOffset() / (range - extent);
                thumb.setColor(0x28565c66);
                canvas.drawRoundRect(getWidth()-dp(3), y, getWidth(), y+h, dp(2), dp(2), thumb);
            }
        };
        list.setDivider(null);
        list.setSelector(new ColorDrawable(Color.TRANSPARENT));
        list.setVerticalScrollBarEnabled(false);
        list.setOnItemLongClickListener((parent, view, position, id) -> {
            Object item = parent.getItemAtPosition(position);
            if (item instanceof StorageUsage.Book) {
                choose((StorageUsage.Book)item, true);
                if (selecting) list.post(() -> list.smoothScrollToPosition(position));
            }
            return true;
        });
        list.setOnItemClickListener((parent, view, position, id) -> {
            Object item = parent.getItemAtPosition(position);
            if (selecting && item instanceof StorageUsage.Book) choose((StorageUsage.Book)item, false);
        });
        // On short or landscape screens the summary and sorting controls scroll with the list.
        if (config.screenHeightDp < 455 * config.fontScale) {
            summary.addView(content);
            list.addHeaderView(summary, null, false);
            list.setHeaderDividersEnabled(false);
            list.setBackground(Ui.shape(context, Color.WHITE, 12, true));
            list.setClipToOutline(true);
            addView(list, new LayoutParams(-1, 0, 1));
        } else {
            addView(summary);
            content.addView(list, new LayoutParams(-1, 0, 1));
            addView(content, new LayoutParams(-1, 0, 1));
        }
        list.setAdapter(adapter);
        sheet = Ui.column(context);
        sheet.setBackground(Ui.shape(context, Color.WHITE, 18, true));
        sheet.setPadding(dp(16), dp(16), dp(16), dp(18));
        sheet.setElevation(dp(8));
        selection = bold("", 16);
        selection.setGravity(Gravity.CENTER);
        sheet.addView(selection);
        Ui.gap(sheet, 14);
        remove = Ui.button(context, "删除", this::requestDelete);
        sheet.addView(Ui.pair(context, remove, Ui.button(context, "取消", () -> setSelecting(false))));
        sheet.setVisibility(GONE);
        LayoutParams placement = new LayoutParams(-1, -2);
        placement.topMargin = dp(8);
        addView(sheet, placement);
    }

    private int dp(int n) { return Ui.dp(getContext(), n); }
    private LayoutParams weight() { return new LayoutParams(0, -2, 1); }
    private LayoutParams spaced(int left) {
        LayoutParams params = new LayoutParams(-2, -2);
        params.leftMargin = dp(left);
        return params;
    }

    private LinearLayout card() {
        LinearLayout card = Ui.column(activity);
        card.setBackground(Ui.shape(activity, Color.WHITE, 12, true));
        card.setClipToOutline(true);
        card.setPadding(dp(1), dp(1), dp(1), dp(1));
        return card;
    }

    private void divider(LinearLayout parent) {
        View rule = new View(activity);
        rule.setBackgroundColor(0xffe7e8ec);
        parent.addView(rule, new LayoutParams(-1, dp(1)));
    }

    private LinearLayout row() {
        LinearLayout row = new LinearLayout(activity);
        row.setGravity(Gravity.CENTER_VERTICAL);
        return row;
    }

    private Button button(String label, Runnable action) {
        Button button = Ui.button(activity, label, action);
        button.setTextSize(13);
        return button;
    }

    private TextView text(String value, int size, int color) {
        TextView label = Ui.text(activity, value, size);
        label.setTextColor(color);
        return label;
    }

    private TextView bold(String value, int size) {
        TextView label = text(value, size, Ui.INK);
        label.setTypeface(null, Typeface.BOLD);
        return label;
    }

    private String size(long bytes) { return Formatter.formatShortFileSize(activity, bytes); }

    void loading() {
        loading = true;
        reload.setEnabled(false);
        reload.setText("统计中");
        order.setEnabled(false);
        remove.setEnabled(false);
    }

    void display(StorageUsage usage) {
        loading = false;
        reload.setText("刷新");
        reload.setEnabled(!selecting);
        totalBytes = usage == null ? 0 : usage.bookBytes;
        generation++;
        worker.getQueue().clear();
        pending.clear();
        retryCovers = false;
        covers.evictAll();
        adapter.books = usage == null ? new ArrayList<>() : new ArrayList<>(usage.books);
        order.setEnabled(!adapter.books.isEmpty());
        message.setVisibility(adapter.books.isEmpty() ? VISIBLE : GONE);
        if (usage == null) {
            used.setText("—");
            bar.set(0);
            count.setText("");
            note.setText("");
            total.setText("漫画占用");
            message.setText("暂时无法读取存储占用");
        } else {
            used.setText(usage.capacity > 0 ? size(usage.phoneBytes) : "—");
            bar.set(usage.percent()/100);
            String cache = usage.cacheBytes < 0 ? "暂不可用" : size(usage.cacheBytes);
            count.setText("共 " + usage.books.size() + " 本漫画  ·  下载缓存 " + cache);
            String extra = usage.notes(activity);
            String storage = usage.available >= 0 ? (compact ? "剩余 " : "内置存储剩余 ") + size(usage.available) : "";
            note.setText(storage + (extra.isEmpty() || storage.isEmpty() ? "" : "\n") + extra);
            note.setContentDescription(note.getText() + (usage.capacity > 0 ? "，总容量 " + size(usage.capacity) : ""));
            total.setText((usage.partial ? "已统计 " : "漫画占用 ") + size(totalBytes));
            message.setText(usage.partial ? "暂无可统计的漫画" : "暂无漫画");
        }
        if (!descending) reverseOrder();
        if (selecting) {
            Map<String,StorageUsage.Book> before = new HashMap<>(selected);
            selected.clear();
            for (StorageUsage.Book book : adapter.books)
                if (selectable(book) && before.containsKey(book.entry.uri)) selected.put(book.entry.uri,book);
            if (selected.isEmpty()) setSelecting(false);
            else updateSelection();
        }
        adapter.notifyDataSetChanged();
    }

    private void reverseOrder() {
        // Unknown sizes stay at the end in either direction.
        adapter.books.sort(Comparator.comparingLong(book -> book.bytes < 0 ? Long.MAX_VALUE :
                descending ? -book.bytes : book.bytes));
    }

    private void sort() {
        descending = !descending;
        order.setText(descending ? "从大到小 ↓" : "从小到大 ↑");
        reverseOrder();
        adapter.notifyDataSetChanged();
        list.setSelection(0);
    }

    boolean handleBack() {
        if (!selecting) return false;
        if (library.fileOperationBusy()) return true;
        setSelecting(false);
        return true;
    }

    private boolean selectable(StorageUsage.Book book) { return book.entry != null && book.bytes >= 0; }

    private void choose(StorageUsage.Book book, boolean start) {
        if (loading || library.fileOperationBusy()) return;
        if (!selectable(book)) {
            Ui.notice(activity,book.entry == null ? "请先将漫画扫描入库" : "请先恢复文件访问权限");
            return;
        }
        if (!selecting) setSelecting(true);
        String key = book.entry.uri;
        if (start || !selected.containsKey(key)) selected.put(key,book);
        else selected.remove(key);
        updateSelection();
    }

    private void setSelecting(boolean value) {
        if (library.fileOperationBusy()) return;
        selecting = value;
        selected.clear();
        reload.setEnabled(!value && !loading);
        clear.setEnabled(!value);
        if (value) Ui.sheet(sheet);
        else {
            sheet.animate().cancel();
            sheet.setVisibility(GONE);
        }
        updateSelection();
    }

    private void updateSelection() {
        long bytes = 0;
        for (StorageUsage.Book book : selected.values()) bytes += book.bytes;
        selection.setText("已选中 " + selected.size() + " 本，共 " + size(bytes));
        remove.setEnabled(!loading && !selected.isEmpty());
        for (int i=0; i<list.getChildCount(); i++) {
            View row = list.getChildAt(i);
            if (row instanceof BookRow) ((BookRow)row).bindChoice(true);
        }
    }

    private void requestDelete() {
        if (selected.isEmpty() || loading) return;
        List<LibraryStore.Entry> items = new ArrayList<>();
        for (StorageUsage.Book book : selected.values()) items.add(book.entry);
        library.confirmFileRemoval(items, () -> {
            if (!isAttachedToWindow()) return;
            setSelecting(false);
            refresh.run();
        });
    }

    private Bitmap cover(StorageUsage.Book book) {
        String key = book.uri.toString();
        Optional<Bitmap> cached = covers.get(key);
        if (cached != null) return cached.orElse(null);
        if (worker.isShutdown() || !pending.add(key)) return null;
        int ticket = generation;
        LibraryStore.Entry entry = book.entry != null ? book.entry :
                new LibraryStore.Entry(book.id, book.title, key, "", "", book.format, false);
        try {
            worker.execute(() -> {
                Bitmap result = LibraryCover.load(activity.getApplicationContext(), entry);
                activity.runOnUiThread(() -> {
                    if (ticket != generation || !isAttachedToWindow()) return;
                    pending.remove(key);
                    covers.put(key, Optional.ofNullable(result));
                    if (retryCovers && pending.size() < 12) {
                        retryCovers = false;
                        adapter.notifyDataSetChanged();
                    }
                    for (int i=0; i<list.getChildCount(); i++) {
                        View row = list.getChildAt(i);
                        if (row instanceof BookRow && ((BookRow)row).book == book)
                            ((BookRow)row).setCover(result);
                    }
                });
            });
        } catch (RejectedExecutionException full) {
            pending.remove(key);
            retryCovers = true;
        }
        return null;
    }

    @Override protected void onDetachedFromWindow() {
        generation++;
        worker.shutdownNow();
        covers.evictAll();
        super.onDetachedFromWindow();
    }

    private final class Books extends BaseAdapter {
        List<StorageUsage.Book> books = new ArrayList<>();
        public int getCount() { return books.size(); }
        public StorageUsage.Book getItem(int position) { return books.get(position); }
        public long getItemId(int position) { return position; }
        public View getView(int position, View convertView, ViewGroup parent) {
            BookRow view = convertView == null ? new BookRow(activity) : (BookRow) convertView;
            view.bind(getItem(position));
            return view;
        }
    }

    private final class BookRow extends LinearLayout {
        private final TextView title = bold("", 15);
        private final TextView info = text("", 12, Ui.EMPHASIS);
        private final LinearLayout data = Ui.column(activity);
        private final TextView placeholder = text("暂无\n封面", 11, Ui.MUTED);
        private final ImageView image = new ImageView(activity);
        private final TaskSelectionBox choice = new TaskSelectionBox(activity);
        private final Meter meter = new Meter(activity);
        private StorageUsage.Book book;

        BookRow(Context context) {
            super(context);
            setOrientation(VERTICAL);
            LinearLayout line = row();
            line.setPadding(dp(12), dp(12), 0, dp(12));
            FrameLayout frame = new FrameLayout(context);
            frame.setBackground(Ui.shape(activity, Ui.BG, 4, false));
            frame.setClipToOutline(true);
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            frame.addView(image, new FrameLayout.LayoutParams(-1,-1));
            placeholder.setGravity(Gravity.CENTER);
            frame.addView(placeholder, new FrameLayout.LayoutParams(-1,-1));
            line.addView(frame, new LayoutParams(dp(51),dp(68)));
            title.setSingleLine(true);
            title.setEllipsize(TextUtils.TruncateAt.MARQUEE);
            title.setMarqueeRepeatLimit(-1);
            title.setSelected(true);
            data.addView(title, new LayoutParams(-1,-2));
            Ui.gap(data, 4);
            info.setMaxLines(2);
            info.setEllipsize(TextUtils.TruncateAt.END);
            data.addView(info);
            Ui.gap(data, 9);
            data.addView(meter, new LayoutParams(-1,dp(5)));
            line.addView(data, weight());
            // Let the whole row handle taps, including the download-style selection box.
            choice.setFocusable(false);
            choice.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            line.addView(choice, new LayoutParams(dp(48),dp(48)));
            addView(line);
            divider(this);
        }

        void bind(StorageUsage.Book item) {
            boolean same = book == item;
            book = item;
            if (!same) title.setText(book.title);
            info.setText(book.info(activity));
            double fraction = totalBytes > 0 ? Math.max(0,book.bytes)/(double)totalBytes : 0;
            meter.set(fraction);
            setCover(cover(book));
            bindChoice(same);
        }

        void setCover(Bitmap bitmap) {
            image.setImageBitmap(bitmap);
            placeholder.setVisibility(bitmap == null ? VISIBLE : GONE);
        }

        void bindChoice(boolean same) {
            boolean available = selecting && selectable(book);
            boolean checked = available && selected.containsKey(book.entry.uri);
            data.setPadding(dp(12), 0, available ? 0 : dp(13), 0);
            choice.bind(available, checked, same);
            setContentDescription(book.title + "，" + info.getText() +
                    (available ? checked ? "，已选中" : "，未选中" : ""));
        }
    }

    private static final class Meter extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float fraction;

        Meter(Context context) {
            super(context);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        void set(double value) {
            fraction = (float)Math.max(0, Math.min(1, value));
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            float h = getHeight(), r = h/2;
            paint.setColor(0xffe7e8ec);
            canvas.drawRoundRect(0,0,getWidth(),h,r,r,paint);
            if (fraction > 0) {
                paint.setColor(0xff60656d);
                canvas.drawRoundRect(0,0,Math.max(r,getWidth()*fraction),h,r,r,paint);
            }
        }
    }
}
