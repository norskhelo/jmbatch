package app.jmbatch.android;

import android.app.*;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.*;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.function.Consumer;

import static app.jmbatch.android.ImageMatches.*;

/** The two choices and the review dialog share the existing Add draft. */
final class ImageSearchUi {
    static PopupWindow modes(Activity activity,View icon,Consumer<Boolean> select){
        LinearLayout content=Ui.column(activity);
        GradientDrawable surface=new GradientDrawable();
        surface.setColor(Color.WHITE);
        surface.setStroke(1,0xffe4e5e9);
        content.setBackground(surface);
        content.setPadding(1,1,1,1);
        PopupWindow popup=new PopupWindow(content,-2,-2,true);
        popup.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        popup.setOutsideTouchable(true);
        popup.setElevation(0);
        popup.setAnimationStyle(0);
        popup.setInputMethodMode(PopupWindow.INPUT_METHOD_NOT_NEEDED);
        for(boolean search:new boolean[]{false,true}){
            TextView item=Ui.text(activity,search?"以图搜本":"识别图片编号",14);
            item.setGravity(Gravity.CENTER);
            item.setMinHeight(Ui.dp(activity,44));
            item.setFocusable(true);
            item.setBackground(new RippleDrawable(ColorStateList.valueOf(Ui.LINE),new ColorDrawable(Color.WHITE),null));
            item.setOnClickListener(v->{popup.dismiss();select.accept(search);});
            content.addView(item,new LinearLayout.LayoutParams(-1,-2));
        }
        // Fit in the same horizontal inset on both sides of the icon, including on 320 dp phones.
        int width=Ui.dp(activity,100);
        if((width&1)!=(icon.getWidth()&1))width++;
        content.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.UNSPECIFIED);
        int h=content.getMeasuredHeight();
        popup.setWidth(width);
        popup.setHeight(h);
        // A dropdown can be clamped to the top edge of the small Add dialog.
        // Use its window coordinates so the menu can extend above the dialog.
        int[] anchor=new int[2];
        icon.getLocationInWindow(anchor);
        if(android.os.Build.VERSION.SDK_INT>=29)popup.setIsClippedToScreen(true);
        popup.showAtLocation(icon,Gravity.TOP|Gravity.LEFT,anchor[0]+(icon.getWidth()-width)/2,
                anchor[1]-h-Ui.dp(activity,4));
        ViewTreeObserver.OnGlobalLayoutListener follow=()->{
            if(!popup.isShowing())return;
            icon.getLocationInWindow(anchor);
            popup.update(anchor[0]+(icon.getWidth()-popup.getWidth())/2,
                    anchor[1]-h-Ui.dp(activity,4),-1,-1);
        };
        icon.getViewTreeObserver().addOnGlobalLayoutListener(follow);
        popup.setOnDismissListener(()->icon.getViewTreeObserver().removeOnGlobalLayoutListener(follow));
        return popup;
    }

    private static TextView note(Activity a,String text,int size){
        TextView label=Ui.text(a,text,size);
        label.setTextColor(Ui.EMPHASIS);
        return label;
    }

    static AlertDialog progress(Activity a,TextView status,Runnable cancel){
        LinearLayout body=Ui.column(a);
        body.addView(Ui.heading(a,"以图搜本"));
        body.addView(status);
        Ui.gap(body,12);
        ProgressBar bar=new ProgressBar(a,null,android.R.attr.progressBarStyleHorizontal);
        bar.setIndeterminate(true);
        Ui.tintProgress(bar,Ui.EMPHASIS);
        body.addView(bar);
        Ui.gap(body,16);
        AlertDialog d=Ui.modal(a,body,false,10,18);
        body.addView(Ui.pair(a,Ui.button(a,"取消",d::cancel)));
        d.setOnCancelListener(ignored->cancel.run());
        d.setCanceledOnTouchOutside(false);
        return d;
    }

    private static LinearLayout heading(Activity a,String text,boolean cached){
        LinearLayout header=new LinearLayout(a);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.addView(Ui.heading(a,text),new LinearLayout.LayoutParams(0,-2,1));
        if(cached)header.addView(note(a,"本地缓存",12));
        return header;
    }

    private static AlertDialog empty(Activity a,String titleText,String message,String original,boolean cached,Runnable pick){
        LinearLayout body=Ui.column(a);
        body.addView(heading(a,titleText,cached));
        body.addView(note(a,message,14));
        if(!original.isEmpty()){
            Ui.gap(body,8);
            TextView title=Ui.text(a,original,14);
            int pad=Ui.dp(a,8);
            title.setPadding(pad,pad,pad,pad);
            title.setBackground(Ui.shape(a,Ui.BG,6,false));
            title.setTextIsSelectable(true);
            ScrollView scroll=limited(a);
            scroll.addView(title);
            body.addView(scroll,new LinearLayout.LayoutParams(-1,-2,1));
        }
        Ui.gap(body,16);
        AlertDialog d=Ui.modal(a,body,false,10,18);
        Button again=Ui.button(a,"重新选图",()->{d.dismiss();pick.run();});
        Ui.primary(again);
        body.addView(Ui.pair(a,again,Ui.button(a,"返回",d::dismiss)));
        return d;
    }

    private static ScrollView limited(Activity a){
        return new ScrollView(a){
            @Override protected void onMeasure(int width,int height){
                // Reserve room for the heading, two notices, actions and outer margins in landscape.
                int screen=getResources().getDisplayMetrics().heightPixels;
                int cap=Math.min((int)(screen*.48),Math.max(Ui.dp(a,64),screen-Ui.dp(a,210)));
                if(MeasureSpec.getMode(height)!=MeasureSpec.UNSPECIFIED)cap=Math.min(cap,MeasureSpec.getSize(height));
                super.onMeasure(width,MeasureSpec.makeMeasureSpec(cap,MeasureSpec.AT_MOST));
            }
        };
    }
    private static String percent(double score){return String.format(Locale.ROOT,"%.2f%%",score);}
    private static Set<String> existing(EditText draft){
        try{return new HashSet<>(Core.parseIds(draft.getText().toString()));}
        catch(IllegalArgumentException incomplete){return Collections.emptySet();}
    }

    static AlertDialog review(Activity a,EditText input,Result result,Runnable pick){
        String notice=!result.warning.isEmpty()?result.warning:result.partial?"搜图服务只返回了部分结果":"";
        if("pixiv".equals(result.source)){
            String detail="图片相似度 "+percent(result.score)+"\n此结果是插图，无法导入 JM 编号。";
            if(!notice.isEmpty())detail+="\n"+notice;
            return empty(a,"Pixiv 插图",detail,result.illustration,result.cached,pick);
        }
        Map<String,Book> books=new LinkedHashMap<>();
        for(Book book:result.books)if(book.chapters>0&&valid(book.code))books.putIfAbsent(book.code,book);
        if(books.isEmpty()){
            String title=notice.isEmpty()?"未找到可靠匹配":result.pictureFailed?"搜图未完成":
                    result.fromTitle()?"反查未完成":"查询未完成";
            if(result.fromTitle()){
                if(notice.isEmpty())notice="标题反查没有找到可核对的 JM 作品。";
                notice+="\n"+result.sourceName()+"  ·  图片相似度 "+percent(result.score);
            }else if(notice.isEmpty())notice="请换一张清晰的封面或内页，也可以返回手动输入编号。";
            return empty(a,title,notice,result.fromTitle()?result.titles.get(0):"",result.cached,pick);
        }
        // Only verified first-chapter IDs absent from the draft participate in selection.
        List<String> codes=new ArrayList<>(books.keySet());
        codes.removeAll(existing(input));
        boolean multiple=codes.size()>1;
        SelectionControls choices=new SelectionControls(a,codes.size(),"本",false);
        LinearLayout body=Ui.column(a);
        LinearLayout header=heading(a,"搜索结果",result.cached);
        if(multiple){
            LinearLayout.LayoutParams count=new LinearLayout.LayoutParams(-2,-2);
            if(result.cached)count.leftMargin=Ui.dp(a,8);
            header.addView(choices.counter,count);
        }
        body.addView(header);
        String source=result.fromTitle()?"标题反查  ·  "+result.sourceName()+" 图片相似度 "+percent(result.score):
                "图片匹配  ·  请选择要导入的作品";
        body.addView(note(a,source,12));
        if(!notice.isEmpty())body.addView(note(a,notice,12));
        Ui.gap(body,6);
        ScrollView scroll=limited(a);
        scroll.setScrollBarStyle(View.SCROLLBARS_OUTSIDE_OVERLAY);
        scroll.setClipToPadding(false);
        scroll.setPadding(0,0,Ui.dp(a,4),0);
        LinearLayout rows=Ui.column(a);
        scroll.addView(rows);
        body.addView(scroll,new LinearLayout.LayoutParams(-1,-2,1));
        Ui.gap(body,14);
        AlertDialog d=Ui.modal(a,body,false,10,18);
        List<CheckBox> boxes=new ArrayList<>();
        Button accept=Ui.button(a,"导入编号",()->{
            Set<String> prior=existing(input);
            List<String> add=new ArrayList<>();
            for(int i=0;i<codes.size();i++)
                if(choices.checked(i)&&!prior.contains(codes.get(i)))add.add(codes.get(i));
            if(add.isEmpty())return;
            input.append((input.length()==0?"":" ")+String.join(" ",add));
            input.setSelection(input.length());
            d.dismiss();
        });
        accept.setEnabled(false);
        accept.setTextColor(0xff999999);
        Runnable update=()->{
            accept.setEnabled(choices.hasSelection());
            if(choices.hasSelection())Ui.primary(accept);
            else{
                accept.setBackground(Ui.actionBackground(a));
                accept.setTextColor(0xff999999);
            }
        };
        for(Book book:books.values()){
            int index=codes.indexOf(book.code);
            boolean duplicate=index<0;
            LinearLayout item=Ui.column(a);
            LinearLayout row=new LinearLayout(a);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(Ui.dp(a,38));
            CheckBox box=choices.checkBox();
            box.setMinWidth(0);
            box.setMinHeight(Ui.dp(a,36));
            box.setPadding(0,0,0,0);
            box.setText("JM"+book.code);
            box.setTextSize(13);
            box.setSingleLine();
            box.setContentDescription("JM"+book.code+" "+book.title);
            if(duplicate){
                box.setEnabled(false);
                box.setAlpha(.55f);
            }else{
                boxes.add(box);
                View.OnClickListener choose=v->{
                    choices.toggle(box,index);
                    update.run();
                };
                box.setOnClickListener(choose);
                item.setOnClickListener(choose);
                item.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            }
            row.addView(box);
            TextView name=Ui.text(a,book.title.isEmpty()?"暂无标题":book.title,13);
            name.setSingleLine(true);
            name.setEllipsize(TextUtils.TruncateAt.MARQUEE);
            name.setMarqueeRepeatLimit(-1);
            name.setSelected(true);
            name.setTag("search-title");
            LinearLayout.LayoutParams space=new LinearLayout.LayoutParams(0,-2,1);
            space.leftMargin=space.rightMargin=Ui.dp(a,6);
            row.addView(name,space);
            String badge=duplicate?"已在输入框":result.fromTitle()?"":percent(book.score);
            String count=book.chapters+" 章";
            boolean compact=a.getResources().getDisplayMetrics().widthPixels<Ui.dp(a,380)
                    ||book.code.length()>8||a.getResources().getConfiguration().fontScale>1.1f;
            if(book.chapters>1&&!compact)badge=count+(badge.isEmpty()?"":" · "+badge);
            if(!badge.isEmpty())row.addView(note(a,badge,11));
            item.addView(row);
            if(book.chapters>1){
                String hint=book.chapter>0?"原图在第 "+book.chapter+" 章（JM"+book.chapterId+"）":
                        result.fromTitle()?"仅匹配到标题，原图章节未知":"原图章节未知";
                if(compact)hint+=(book.chapter>1?"\n":" · ")+"共 "+count;
                if(book.chapter>1)hint+="，按首章编号导入";
                TextView detail=note(a,hint,11);
                detail.setPadding(Ui.dp(a,8),0,0,Ui.dp(a,6));
                item.addView(detail);
            }
            item.setMinimumHeight(Ui.dp(a,44));
            rows.addView(item);
        }
        Button back=Ui.button(a,"返回",d::dismiss);
        if(multiple){
            body.addView(choices.actions(accept,back,()->{
                for(int i=0;i<boxes.size();i++)choices.bind(boxes.get(i),i);
                update.run();
            }));
        }else body.addView(Ui.pair(a,accept,back));
        return d;
    }
}
