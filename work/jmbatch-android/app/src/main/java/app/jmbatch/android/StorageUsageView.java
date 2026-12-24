package app.jmbatch.android;

import android.app.Activity;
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
    private StorageDetailsView details;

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
        Ui.tintProgress(bar,Ui.EMPHASIS);
        bar.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        addView(bar, new LayoutParams(-1, Ui.dp(activity, 12)));
    }

    void showDetails(StorageDetailsView view) {
        details = view;
        if (view != null || current != null) refresh();
    }

    void refresh() {
        if (!isAttachedToWindow()) return;
        if (current != null) current.cancel();
        CancellationSignal request = current = new CancellationSignal();
        boolean detailed = details != null;
        if (detailed) details.loading();
        if (!detailed) {
            detail.setText("正在统计存储占用…");
            bar.setProgress(0);
        }
        new Thread(() -> {
            StorageUsage usage;
            try {
                usage = StorageUsage.read(activity.getApplicationContext(), store, request, detailed);
            } catch (OperationCanceledException cancelled) {
                return;
            } catch (RuntimeException unavailable) {
                usage = null;
            }
            final StorageUsage result = usage;
            activity.runOnUiThread(() -> {
                if (current != request) return;
                current = null;
                detail.setText(result == null ? "暂时无法读取存储占用" : result.describe(activity));
                bar.setProgress(result == null ? 0 : (int) Math.round(result.percent() * 100));
                if (details != null) details.display(result);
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
        details = null;
        super.onDetachedFromWindow();
    }
}
