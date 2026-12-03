package app.jmbatch.android;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.os.CancellationSignal;
import android.os.OperationCanceledException;
import android.view.Gravity;
import android.widget.*;

final class StorageUsageView extends LinearLayout {
    private final Activity activity;
    private final Store store;
    private final TextView detail;
    private final ProgressBar bar;
    private CancellationSignal current;

    StorageUsageView(Activity activity, Store store, int font) {
        super(activity);
        this.activity = activity;
        this.store = store;
        setOrientation(VERTICAL);
        LinearLayout heading = new LinearLayout(activity);
        heading.setGravity(Gravity.CENTER_VERTICAL);
        heading.addView(Ui.text(activity, "JMBatch 占用（含漫画）", font), new LayoutParams(0, -2, 1));
        Button refresh = Ui.button(activity, "刷新", this::refresh);
        refresh.setTextSize(font + 2);
        heading.addView(refresh);
        addView(heading);
        detail = Ui.text(activity, "正在统计存储占用…", font);
        detail.setTextColor(Ui.MUTED);
        addView(detail);
        bar = new ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(10000);
        bar.setProgressTintList(ColorStateList.valueOf(Ui.BLUE));
        bar.setProgressBackgroundTintList(ColorStateList.valueOf(Ui.LINE));
        bar.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        addView(bar, new LayoutParams(-1, Ui.dp(activity, 12)));
    }

    void refresh() {
        if (!isAttachedToWindow()) return;
        if (current != null) current.cancel();
        CancellationSignal request = current = new CancellationSignal();
        detail.setText("正在统计存储占用…");
        bar.setProgress(0);
        new Thread(() -> {
            StorageUsage usage;
            try {
                usage = StorageUsage.read(activity.getApplicationContext(), store, request);
            } catch (OperationCanceledException cancelled) {
                return;
            } catch (RuntimeException unavailable) {
                usage = null;
            }
            final StorageUsage result = usage;
            activity.runOnUiThread(() -> {
                if (current != request) return;
                detail.setText(result == null ? "暂时无法读取存储占用" : result.describe(activity));
                if (result != null) bar.setProgress((int) Math.round(result.percent() * 100));
            });
        }, "jm-storage-usage").start();
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        refresh();
    }

    @Override protected void onDetachedFromWindow() {
        if (current != null) current.cancel();
        current = null;
        super.onDetachedFromWindow();
    }
}
