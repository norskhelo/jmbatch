package app.jmbatch.android;

import android.app.*;
import android.graphics.*;
import android.net.Uri;
import android.view.*;
import android.widget.*;
import java.io.IOException;
import java.util.*;

/** A single, ordered set of editable numbers. Source images stay behind the edit action. */
final class OcrReview {
    static final class Item {
        final OcrNumbers.Hit hit;
        final Uri uri;
        RectF area;
        String id;
        boolean checked=true;
        Item(Uri uri,OcrNumbers.Hit hit) {
            this.hit=hit; this.uri=uri; id=hit.code;
        }
    }

    static final class Batch {
        final Map<String,Item> items=new LinkedHashMap<>();
        final List<String> problems=new ArrayList<>();
        void problem(int index,String message) { problems.add("图 "+index+"  ·  "+message); }
        void add(int index,Uri uri,OcrClient.Result result) {
            add(index,uri,result,null);
        }
        void add(int index,Uri uri,OcrClient.Result result,RectF area) {
            if(!result.warning.isEmpty()) problem(index,result.warning);
            else if(result.hits.isEmpty()) problem(index,"未找到编号");
            for(OcrNumbers.Hit hit:result.hits) {
                Item item=new Item(uri,hit);
                item.area=area;
                items.putIfAbsent(hit.code,item);
            }
        }
        Set<String> selected(String existing) {
            Set<String> prior=new HashSet<>();
            try { prior.addAll(Core.parseIds(existing)); }
            catch(IllegalArgumentException ignored) { /* Keep an incomplete manually entered draft intact. */ }
            Set<String> add=new LinkedHashSet<>();
            for(Item item:items.values()) {
                if(item.checked && prior.add(Long.toString(Long.parseLong(item.id)))) add.add(item.id);
            }
            return add;
        }
    }

    private final Activity a;
    private final EditText target;
    private final Batch batch;
    private final List<Item> rows;
    final AlertDialog dialog;
    private boolean closed;
    private final Button accept;
    private final TextView toggle;
    private AlertDialog editing;

    OcrReview(Activity a,EditText target,Batch batch) {
        this.a=a; this.target=target; this.batch=batch;
        rows=new ArrayList<>(batch.items.values());
        LinearLayout body=Ui.column(a);
        LinearLayout title=new LinearLayout(a);
        title.setGravity(Gravity.CENTER_VERTICAL);
        title.addView(Ui.heading(a,"核对编号"),new LinearLayout.LayoutParams(0,-2,1));
        toggle=Ui.text(a,"",13);
        toggle.setTextColor(Ui.EMPHASIS);
        toggle.setGravity(Gravity.CENTER);
        toggle.setMinHeight(Ui.dp(a,44));
        toggle.setMinWidth(Ui.dp(a,52));
        toggle.setOnClickListener(v->{
            boolean check=!allChecked();
            for(Item item:rows) item.checked=check;
            refresh();
            adapter.notifyDataSetChanged();
        });
        title.addView(toggle);
        body.addView(title);

        GridView numbers=new GridView(a) {
            @Override protected void onMeasure(int w,int h) {
                int cap=(int)(getResources().getDisplayMetrics().heightPixels*.49);
                super.onMeasure(w,MeasureSpec.makeMeasureSpec(Math.min(cap,MeasureSpec.getSize(h)),MeasureSpec.AT_MOST));
            }
        };
        numbers.setNumColumns(1);
        numbers.setAdapter(adapter);
        body.addView(numbers,new LinearLayout.LayoutParams(-1,-2,1));
        Ui.gap(body,16);
        dialog=Ui.modal(a,body,false,10,18);
        accept=Ui.button(a,"导入",this::apply);
        Ui.primary(accept);
        body.addView(Ui.pair(a,accept,Ui.button(a,"取消",dialog::dismiss)));
        refresh();
    }

    void close() { closed=true; if(editing!=null) editing.dismiss(); dialog.dismiss(); }

    private boolean allChecked() {
        for(Item item:rows) if(!item.checked) return false;
        return true;
    }

    private void refresh() {
        Set<String> count=batch.selected(target.getText().toString());
        toggle.setText(allChecked()?"取消全选":"全选");
        accept.setText("导入 "+count.size()+" 个");
        accept.setAlpha(count.isEmpty()?.45f:1f);
        accept.setEnabled(!count.isEmpty());
    }

    private void apply() {
        String original=target.getText().toString();
        Set<String> values=batch.selected(original);
        if(values.isEmpty()) return;
        target.append((original.isEmpty()?"":" ")+String.join(" ",values));
        target.setSelection(target.length());
        dialog.dismiss();
    }

    private final BaseAdapter adapter=new BaseAdapter() {
        public int getCount() { return rows.size(); }
        public Item getItem(int index) { return rows.get(index); }
        public long getItemId(int index) { return index; }
        public View getView(int i,View recycled,ViewGroup parent) {
            NumberCell cell=recycled==null?new NumberCell():(NumberCell)recycled;
            cell.bind(getItem(i));
            return cell;
        }
    };

    private final class NumberCell extends LinearLayout {
        final CheckBox check;
        final TextView number;
        NumberCell() {
            super(a);
            setGravity(Gravity.CENTER_VERTICAL);
            check=Ui.checkBox(a);
            addView(check,new LayoutParams(Ui.dp(a,42),Ui.dp(a,46)));
            number=Ui.text(a,"",16);
            number.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
            addView(number,new LayoutParams(0,-2,1));
        }
        void bind(Item item) {
            check.setContentDescription("选择 "+item.id);
            check.setOnCheckedChangeListener(null);
            check.setChecked(item.checked);
            check.setOnCheckedChangeListener((v,b)->{
                item.checked=b; refresh();
            });
            number.setText(item.id);
            setOnClickListener(v->edit(item));
        }
    }

    private void edit(Item item) {
        LinearLayout body=Ui.column(a);
        body.addView(Ui.heading(a,"修改编号"));
        ImageView image=new ImageView(a);
        image.setAdjustViewBounds(true);
        // Without line coordinates (e.g. plain text), let the containing view scroll
        // the whole picture at dialog width rather than shrinking a long screenshot.
        if(item.hit.top>0 || item.hit.bottom<1)
            image.setMaxHeight(a.getResources().getDisplayMetrics().heightPixels/3);
        image.setContentDescription("原图中的编号");
        body.addView(image,new LinearLayout.LayoutParams(-1,-2));
        TextView hint=OcrSettings.note(a,"");
        hint.setVisibility(View.GONE);
        body.addView(hint);
        Ui.gap(body,10);
        EditText id=Ui.input(a,"编号",true);
        id.setText(item.id);
        id.setSelection(id.length());
        body.addView(id);
        Ui.gap(body,16);
        ScrollView scroll=new ScrollView(a); scroll.addView(body);
        AlertDialog d=Ui.modal(a,scroll,false,10,18);
        editing=d;
        Button save=Ui.button(a,"完成",()->{
            String value=id.getText().toString().trim();
            if(!value.matches("[0-9]{3,10}") || Long.parseLong(value)==0) {
                hint.setVisibility(View.VISIBLE); hint.setText("请输入 3 至 10 位有效编号"); return;
            }
            item.id=value; item.checked=true;
            refresh(); adapter.notifyDataSetChanged(); d.dismiss();
        });
        Ui.primary(save);
        body.addView(Ui.pair(a,save,Ui.button(a,"取消",d::dismiss)));
        dialog.hide();
        d.setOnDismissListener(v->{
            image.setImageDrawable(null);
            if(editing==d) editing=null;
            if(!closed && !a.isFinishing() && !a.isDestroyed()) dialog.show();
        });
        d.show();
        new Thread(()->{
            try {
                Bitmap b=OcrImage.preview(a.getContentResolver(),item.uri,item.hit,item.area);
                a.runOnUiThread(()->{
                    if(d.isShowing() && !a.isDestroyed()) image.setImageBitmap(b);
                    else b.recycle();
                });
            } catch(IOException | RuntimeException | OutOfMemoryError e) {
                a.runOnUiThread(()->{ if(d.isShowing()) {hint.setVisibility(View.VISIBLE);hint.setText("原图不可用，仍可修改编号");} });
            }
        },"OCR-preview").start();
    }
}
