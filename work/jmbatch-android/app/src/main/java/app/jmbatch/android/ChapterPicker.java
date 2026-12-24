package app.jmbatch.android;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Keeps the actions and selection count visible while a long catalogue scrolls. */
final class ChapterPicker {
    final AlertDialog dialog;
    final Button download;
    private final List<ChapterRules.Chapter> options;
    private final boolean[] checked;
    private final TextView counter;
    private int selected;

    ChapterPicker(Activity activity,Store.Task task,List<ChapterRules.Chapter> options){
        this.options=options;
        checked=new boolean[options.size()];
        Arrays.fill(checked,true);
        selected=checked.length;
        LinearLayout body=Ui.column(activity);
        dialog=Ui.modal(activity,body,false,14,16);

        LinearLayout header=new LinearLayout(activity);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView title=Ui.text(activity,"选择下载章节",19);
        title.setTypeface(null,Typeface.BOLD);
        header.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        Button close=Ui.button(activity,"×",dialog::cancel);
        close.setTextColor(Ui.MUTED);
        close.setTextSize(19);
        close.setContentDescription("关闭，稍后选择");
        close.setBackgroundColor(Color.TRANSPARENT);
        header.addView(close);
        body.addView(header);

        LinearLayout detail=new LinearLayout(activity);
        detail.setGravity(Gravity.CENTER_VERTICAL);
        TextView name=Ui.text(activity,"JM"+task.id+" · "+task.title,14);
        name.setTextColor(Ui.SECONDARY_TEXT);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        name.setPadding(0,0,Ui.dp(activity,8),0);
        detail.addView(name,new LinearLayout.LayoutParams(0,-2,1));
        counter=Ui.text(activity,"",12);
        counter.setBackground(Ui.shape(activity,0xffeff3f8,15,false));
        counter.setTextColor(Ui.EMPHASIS);
        int x=Ui.dp(activity,9),y=Ui.dp(activity,3);
        counter.setPadding(x,y,x,y);
        detail.addView(counter);
        updateCount();
        body.addView(detail);
        separator(body);

        ListView list=new ListView(activity);
        list.setBackground(Ui.shape(activity,0xfff8f9fb,9,true));
        list.setClipToOutline(true);
        list.setPadding(Ui.dp(activity,6),Ui.dp(activity,1),Ui.dp(activity,6),Ui.dp(activity,1));
        list.setDivider(new ColorDrawable(0xffe4e7eb));
        list.setDividerHeight(Ui.dp(activity,1));
        list.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        final ColorStateList colors=new ColorStateList(new int[][]{
            {android.R.attr.state_checked},{}},new int[]{0xff38485c,Ui.MUTED});
        BaseAdapter adapter=new BaseAdapter(){
            public int getCount(){return options.size();}
            public ChapterRules.Chapter getItem(int index){return options.get(index);}
            public long getItemId(int index){return index;}
            public View getView(int index,View recycled,ViewGroup parent){
                CheckBox row=(CheckBox)recycled;
                if(row==null){
                    row=new CheckBox(activity);
                    row.setFocusable(false);
                    row.setClickable(false);
                    row.setButtonTintList(colors);
                    row.setTextColor(Ui.INK);
                    row.setTextSize(15);
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    row.setPadding(Ui.dp(activity,5),Ui.dp(activity,8),Ui.dp(activity,10),Ui.dp(activity,8));
                    row.setMinHeight(Ui.dp(activity,44));
                    row.setBackgroundColor(Color.TRANSPARENT);
                }
                ChapterRules.Chapter chapter=getItem(index);
                row.setText("第 "+chapter.number+" 章 · "+chapter.title);
                row.setChecked(checked[index]);
                row.jumpDrawablesToCurrentState();
                return row;
            }
        };
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent,view,index,id)->{
            checked[index]=!checked[index];
            ((CheckBox)view).setChecked(checked[index]);
            view.jumpDrawablesToCurrentState();
            selected+=checked[index]?1:-1;
            updateCount();
        });
        body.addView(list,new LinearLayout.LayoutParams(-1,-2,1));
        separator(body);

        Button all=Ui.button(activity,"全选",()->setAll(true,adapter));
        Button clear=Ui.button(activity,"清空",()->setAll(false,adapter));
        Button later=Ui.button(activity,"稍后选择",dialog::cancel);
        download=new ActionButton(activity);
        download.setText("下载所选");
        download.setTextColor(Color.WHITE);
        download.setBackground(Ui.shape(activity,0xff1e293b,8,false));
        for(Button b:new Button[]{all,clear,later,download})b.setTextSize(14);
        LinearLayout left=pair(activity,all,clear),right=pair(activity,later,download);
        LinearLayout actions=new LinearLayout(activity){
            @Override protected void onMeasure(int width,int height){
                int free=MeasureSpec.getSize(width);
                left.measure(0,0);
                right.measure(0,0);
                boolean wrap=left.getMeasuredWidth()+right.getMeasuredWidth()+Ui.dp(activity,8)>free;
                setOrientation(wrap?VERTICAL:HORIZONTAL);
                LinearLayout.LayoutParams space=(LinearLayout.LayoutParams)left.getLayoutParams();
                space.width=wrap?-1:0;
                space.weight=wrap?0:1;
                space.bottomMargin=wrap?Ui.dp(activity,6):0;
                super.onMeasure(width,height);
            }
        };
        actions.addView(left);
        actions.addView(right);
        body.addView(actions);
    }

    private static LinearLayout pair(Activity activity,Button first,Button second){
        LinearLayout row=new LinearLayout(activity);
        row.addView(first);
        LinearLayout.LayoutParams gap=new LinearLayout.LayoutParams(-2,-2);
        gap.leftMargin=Ui.dp(activity,6);
        row.addView(second,gap);
        row.setGravity(Gravity.START);
        return row;
    }

    private static void separator(LinearLayout body){
        View line=new View(body.getContext());
        line.setBackgroundColor(0xffe4e7eb);
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,Ui.dp(body.getContext(),1));
        p.topMargin=p.bottomMargin=Ui.dp(body.getContext(),14);
        body.addView(line,p);
    }

    private void setAll(boolean value,BaseAdapter adapter){
        Arrays.fill(checked,value);
        selected=value?checked.length:0;
        adapter.notifyDataSetChanged();
        updateCount();
    }

    private void updateCount(){
        counter.setText("已选 "+selected+"/"+checked.length+" 章");
    }

    Set<String> selectedIds(){
        Set<String> ids=new HashSet<>();
        for(int i=0;i<checked.length;i++)if(checked[i])ids.add(options.get(i).id);
        return ids;
    }
}
