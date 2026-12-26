package app.jmbatch.android;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Keeps the actions and selection count visible while a long catalogue scrolls. */
final class ChapterPicker {
    final AlertDialog dialog;
    final Button download;
    private final List<ChapterRules.Chapter> options;
    private final SelectionControls choices;

    ChapterPicker(Activity activity,Store.Task task,List<ChapterRules.Chapter> options){
        this.options=options;
        choices=new SelectionControls(activity,options.size(),"章",true);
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
        detail.addView(choices.counter);
        body.addView(detail);
        separator(body);

        ListView list=new ListView(activity);
        list.setBackground(Ui.shape(activity,0xfff8f9fb,9,true));
        list.setClipToOutline(true);
        list.setPadding(Ui.dp(activity,6),Ui.dp(activity,1),Ui.dp(activity,6),Ui.dp(activity,1));
        list.setDivider(new ColorDrawable(0xffe4e7eb));
        list.setDividerHeight(Ui.dp(activity,1));
        list.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        BaseAdapter adapter=new BaseAdapter(){
            public int getCount(){return options.size();}
            public ChapterRules.Chapter getItem(int index){return options.get(index);}
            public long getItemId(int index){return index;}
            public View getView(int index,View recycled,ViewGroup parent){
                CheckBox row=(CheckBox)recycled;
                if(row==null){
                    row=choices.checkBox();
                    row.setFocusable(false);
                    row.setClickable(false);
                    row.setTextSize(15);
                    row.setPadding(Ui.dp(activity,5),Ui.dp(activity,8),Ui.dp(activity,10),Ui.dp(activity,8));
                    row.setMinHeight(Ui.dp(activity,44));
                }
                ChapterRules.Chapter chapter=getItem(index);
                row.setText("第 "+chapter.number+" 章 · "+chapter.title);
                choices.bind(row,index);
                return row;
            }
        };
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent,view,index,id)->choices.toggle((CheckBox)view,index));
        body.addView(list,new LinearLayout.LayoutParams(-1,-2,1));
        separator(body);

        Button later=Ui.button(activity,"稍后选择",dialog::cancel);
        download=new ActionButton(activity);
        download.setText("下载所选");
        download.setTextColor(Color.WHITE);
        download.setBackground(Ui.shape(activity,0xff1e293b,8,false));
        body.addView(choices.actions(later,download,adapter::notifyDataSetChanged));
    }

    private static void separator(LinearLayout body){
        View line=new View(body.getContext());
        line.setBackgroundColor(0xffe4e7eb);
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,Ui.dp(body.getContext(),1));
        p.topMargin=p.bottomMargin=Ui.dp(body.getContext(),14);
        body.addView(line,p);
    }

    Set<String> selectedIds(){
        Set<String> ids=new HashSet<>();
        for(int i=0;i<options.size();i++)if(choices.checked(i))ids.add(options.get(i).id);
        return ids;
    }
}
