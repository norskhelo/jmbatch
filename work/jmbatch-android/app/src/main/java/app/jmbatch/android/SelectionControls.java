package app.jmbatch.android;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.view.Gravity;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.Arrays;

/** Shared checkboxes, count and bulk actions for chapter and search result lists. */
final class SelectionControls {
    private static final ColorStateList COLORS=new ColorStateList(new int[][]{
            {android.R.attr.state_checked},{}},new int[]{0xff38485c,Ui.MUTED});
    final TextView counter;
    private final Context context;
    private final String unit;
    private final boolean[] checked;
    private int selected;

    SelectionControls(Context context,int size,String unit,boolean initiallyChecked){
        this.context=context;
        this.unit=unit;
        checked=new boolean[size];
        counter=Ui.text(context,"",12);
        counter.setBackground(Ui.shape(context,0xffeff3f8,15,false));
        counter.setTextColor(Ui.EMPHASIS);
        int x=Ui.dp(context,9),y=Ui.dp(context,3);
        counter.setPadding(x,y,x,y);
        setAll(initiallyChecked);
    }

    CheckBox checkBox(){
        CheckBox box=new CheckBox(context);
        box.setButtonTintList(COLORS);
        box.setTextColor(Ui.INK);
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setBackgroundColor(Color.TRANSPARENT);
        return box;
    }

    boolean checked(int index){return checked[index];}
    boolean hasSelection(){return selected>0;}

    void bind(CheckBox box,int index){
        box.setChecked(checked[index]);
        box.jumpDrawablesToCurrentState();
    }

    void toggle(CheckBox box,int index){
        checked[index]=!checked[index];
        selected+=checked[index]?1:-1;
        bind(box,index);
        updateCount();
    }

    private void setAll(boolean value){
        Arrays.fill(checked,value);
        selected=value?checked.length:0;
        updateCount();
    }

    private void updateCount(){
        counter.setText("已选 "+selected+"/"+checked.length+" "+unit);
    }

    LinearLayout actions(Button first,Button second,Runnable refresh){
        Button all=Ui.button(context,"全选",()->{setAll(true);refresh.run();});
        Button clear=Ui.button(context,"清空",()->{setAll(false);refresh.run();});
        for(Button b:new Button[]{all,clear,first,second})b.setTextSize(14);
        LinearLayout left=pair(all,clear),right=pair(first,second);
        LinearLayout actions=new LinearLayout(context){
            @Override protected void onMeasure(int width,int height){
                int free=MeasureSpec.getSize(width);
                left.measure(0,0);
                right.measure(0,0);
                boolean wrap=left.getMeasuredWidth()+right.getMeasuredWidth()+Ui.dp(context,8)>free;
                setOrientation(wrap?VERTICAL:HORIZONTAL);
                LinearLayout.LayoutParams space=(LinearLayout.LayoutParams)left.getLayoutParams();
                space.width=wrap?-1:0;
                space.weight=wrap?0:1;
                space.bottomMargin=wrap?Ui.dp(context,6):0;
                super.onMeasure(width,height);
            }
        };
        actions.addView(left);
        actions.addView(right);
        return actions;
    }

    private LinearLayout pair(Button first,Button second){
        LinearLayout row=new LinearLayout(context);
        row.addView(first);
        LinearLayout.LayoutParams gap=new LinearLayout.LayoutParams(-2,-2);
        gap.leftMargin=Ui.dp(context,6);
        row.addView(second,gap);
        row.setGravity(Gravity.START);
        return row;
    }
}
