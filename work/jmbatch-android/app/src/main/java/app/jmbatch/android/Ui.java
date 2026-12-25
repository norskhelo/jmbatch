package app.jmbatch.android;

import android.app.*;
import android.content.*;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.*;
import android.os.*;
import android.view.*;
import android.widget.*;

/** Shared visual vocabulary for the October 2026 redesign. */
public final class Ui {
    private static final class CompactInput extends EditText {
        CompactInput(Context context){super(context);}
        @Override protected void onTextChanged(CharSequence text,int start,int before,int count){
            super.onTextChanged(text,start,before,count);
            // TextView can skip measurement while the empty hint is capped to one
            // line. Always remeasure edits so both wrapping and deletion resize us.
            requestLayout();
        }
        @Override protected void onMeasure(int width,int height){
            // A long hint must not expand an empty field; entered text can wrap freely.
            int lines=length()==0?1:Integer.MAX_VALUE;
            if(getMaxLines()!=lines)setMaxLines(lines);
            android.text.TextUtils.TruncateAt ellipsis=length()==0?android.text.TextUtils.TruncateAt.END:null;
            if(getEllipsize()!=ellipsis)setEllipsize(ellipsis);
            compact(this);
            super.onMeasure(width,height);
            if(compact(this))super.onMeasure(width,height);
            // Older Android releases include the full hint in the desired height,
            // even after text is entered. Size from the actual text layout instead.
            int content=getLayout().getHeight()+getPaddingTop()+getPaddingBottom();
            setMeasuredDimension(getMeasuredWidth(),resolveSize(Math.max(controlHeight(this),content),height));
        }
    }
    private static final class Modal extends AlertDialog {
        Runnable cleanup;
        Modal(Activity activity){super(activity);}
        @Override protected void onStart(){
            super.onStart();
            // Dialog.show calls onStart before attaching the window. An OnShowListener
            // runs later and can resize/recenter an already visible first frame.
            Window window=getWindow();
            window.setBackgroundDrawableResource(android.R.color.transparent);window.setDimAmount(.22f);
            int width=Math.min(dp(getContext(),480),getContext().getResources().getDisplayMetrics().widthPixels-dp(getContext(),36));
            window.setLayout(width,WindowManager.LayoutParams.WRAP_CONTENT);
        }
        @Override protected void onStop(){try{super.onStop();}finally{if(cleanup!=null){Runnable action=cleanup;cleanup=null;action.run();}}}
    }
    private static final java.util.WeakHashMap<Activity,Dialog> surfaces=new java.util.WeakHashMap<>();
    static void surface(Activity activity,Dialog dialog){surfaces.put(activity,dialog);dialog.setOnDismissListener(d->surfaces.remove(activity));}
    static void surface(Activity activity,Dialog dialog,Runnable after){surfaces.put(activity,dialog);dialog.setOnDismissListener(d->{surfaces.remove(activity);after.run();});}
    private static ViewGroup decor(Activity activity){Dialog dialog=surfaces.get(activity);return (ViewGroup)(dialog!=null&&dialog.isShowing()?dialog.getWindow():activity.getWindow()).getDecorView();}
    public static final int BG=Color.rgb(245,245,247), INK=Color.rgb(29,31,38), MUTED=Color.rgb(116,119,128),
        LINE=Color.rgb(218,220,225), ACCENT=Color.rgb(115,117,124), EMPHASIS=0xff555555,
        SECONDARY_TEXT=0xff666666, INACTIVE_PROGRESS=0xff999999, PROGRESS_TRACK=0xffe5e5e5;

    static void tintProgress(ProgressBar bar,int color){
        ColorStateList fill=ColorStateList.valueOf(color);
        bar.setProgressTintList(fill);
        bar.setIndeterminateTintList(fill);
        bar.setProgressBackgroundTintList(ColorStateList.valueOf(PROGRESS_TRACK));
    }
    public static final int ADD_ACTION_TEXT_SIZE=28;
    private Ui(){}
    public static int dp(Context c,int n){return Math.round(c.getResources().getDisplayMetrics().density*n);}
    private static int firstLineHeight(TextView view){return view.getLayout()==null?view.getLineHeight():view.getLayout().getLineBottom(0)-view.getLayout().getLineTop(0);}
    public static int controlHeight(TextView view){return controlHeight(view,2.25f);}
    public static int controlHeight(TextView view,float ratio){return Math.max((int)Math.ceil(view.getTextSize()*ratio),firstLineHeight(view)+2);}
    public static boolean compact(TextView view){
        view.setIncludeFontPadding(false);
        int height=controlHeight(view),extra=height-firstLineHeight(view),top=extra/2,bottom=extra-top;
        if(view.getMinHeight()!=height)view.setMinHeight(height);
        if(view.getMinimumHeight()!=height)view.setMinimumHeight(height);
        if(view.getPaddingTop()!=top||view.getPaddingBottom()!=bottom){view.setPadding(view.getPaddingLeft(),top,view.getPaddingRight(),bottom);return true;}
        return false;
    }
    public static GradientDrawable shape(Context c,int color,int radius,boolean border){
        GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(c,radius));if(border)d.setStroke(dp(c,1),LINE);return d;
    }
    public static GradientDrawable circle(int color){
        GradientDrawable d=new GradientDrawable();d.setShape(GradientDrawable.OVAL);d.setColor(color);return d;
    }
    public static LinearLayout column(Context c){LinearLayout v=new LinearLayout(c);v.setOrientation(LinearLayout.VERTICAL);return v;}
    public static TextView text(Context c,String value,int size){TextView v=new TextView(c);v.setText(value);v.setTextSize(size);v.setTextColor(INK);v.setLineSpacing(dp(c,2),1);return v;}
    public static void setText(TextView view,String value){if(!value.contentEquals(view.getText()))view.setText(value);}
    public static TextView heading(Context c,String value){TextView v=text(c,value,21);v.setTypeface(null,Typeface.BOLD);v.setPadding(0,dp(c,10),0,dp(c,12));return v;}
    public static Button square(Button button){((ActionButton)button).setIconOnly(true);return button;}
    public static void smallIconGlyph(Button button){
        android.text.SpannableString glyph=new android.text.SpannableString(button.getText());
        glyph.setSpan(new android.text.style.RelativeSizeSpan(.8f),0,glyph.length(),android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        button.setText(glyph);
    }
    public static Button button(Context c,String title,Runnable action){Button b=new ActionButton(c);b.setText(title);b.setOnClickListener(v->action.run());if(title.equals("←"))square(b);return b;}
    public static Button iconButton(Context c,String kind,String title,Runnable action){return iconButton(c,kind,title,16,action);}
    public static Button iconButton(Context c,String kind,String title,int textSize,Runnable action){Button b=button(c,title,action);b.setTextSize(textSize);b.setContentDescription(title.isEmpty()?"分享":title);b.setCompoundDrawablePadding(dp(c,6));android.text.SpannableString symbol=new android.text.SpannableString("\ufffc"+(title.isEmpty()?"":"  "+title));Drawable image=icon(c,kind);int size=Math.round(b.getTextSize());image.setBounds(0,0,size,size);symbol.setSpan(new android.text.style.ImageSpan(image,android.text.style.ImageSpan.ALIGN_BASELINE),0,1,android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);b.setText(symbol);if(title.isEmpty())square(b);return b;}
    public static Drawable icon(Context c,String kind){
        Drawable d=new Drawable(){
            final Paint p=new Paint(3);
            public void draw(Canvas original){Canvas canvas=original;canvas.save();canvas.translate(getBounds().left,getBounds().top);canvas.scale(getBounds().width()/24f,getBounds().height()/24f);p.setColor(INK);p.setStrokeWidth(1.6f);p.setStyle(Paint.Style.STROKE);p.setStrokeJoin(Paint.Join.ROUND);p.setStrokeCap(Paint.Cap.ROUND);Path path=new Path();
                if(kind.equals("trash")){path.moveTo(6,8);path.lineTo(7,21);path.lineTo(18,21);path.lineTo(19,8);path.moveTo(4,6);path.lineTo(21,6);path.moveTo(9,6);path.lineTo(9,3);path.lineTo(16,3);path.lineTo(16,6);path.moveTo(10,10);path.lineTo(10,18);path.moveTo(15,10);path.lineTo(15,18);}
                else if(kind.equals("image")){
                    canvas.drawRoundRect(2.5f,3.5f,21.5f,20.5f,3,3,p);
                    canvas.drawCircle(8,9,1.65f,p);
                    path.moveTo(3,17.5f);path.lineTo(8,13);path.lineTo(11,15.5f);
                    path.lineTo(15.5f,10.5f);path.lineTo(21,16);
                }
                else if(kind.equals("refresh")){
                    path.addArc(4,4,20,20,4,316);
                    path.moveTo(19,2);path.lineTo(19,7);path.lineTo(14,7);
                }
                else if(kind.equals("collection")){
                    p.setStyle(Paint.Style.FILL);
                    p.setColor(0xff8b96a4);
                    path.moveTo(0,10);path.lineTo(0,3);path.lineTo(9,3);path.lineTo(12,6);
                    path.lineTo(24,6);path.lineTo(24,10);path.close();
                    canvas.drawRoundRect(0,12,24,22,1.5f,1.5f,p);
                }
                else if(kind.equals("folder")){path.moveTo(3,20);path.lineTo(3,6);path.lineTo(10,6);path.lineTo(12,9);path.lineTo(22,9);path.lineTo(22,20);path.close();path.moveTo(12,11);path.lineTo(12,18);path.moveTo(8.5f,14.5f);path.lineTo(15.5f,14.5f);}
                else if(kind.equals("download")){path.moveTo(4,15);path.lineTo(4,20);path.lineTo(20,20);path.lineTo(20,15);path.moveTo(12,3);path.lineTo(12,15);path.moveTo(7,10);path.lineTo(12,15);path.lineTo(17,10);}
                else if(kind.equals("library")){for(int i=0;i<3;i++){path.moveTo(4+5*i,4);path.lineTo(4+5*i,20);}path.moveTo(17,5);path.lineTo(21,19);}
                else if(kind.equals("expand")){path.moveTo(6,9);path.lineTo(12,15);path.lineTo(18,9);}
                else{path.moveTo(6,11);path.lineTo(6,21);path.lineTo(19,21);path.lineTo(19,11);path.moveTo(12.5f,16);path.lineTo(12.5f,3);path.moveTo(8,8);path.lineTo(12.5f,3);path.lineTo(17,8);}
                canvas.drawPath(path,p);canvas.restore();
            }
            public void setAlpha(int alpha){p.setAlpha(alpha);}public void setColorFilter(ColorFilter filter){p.setColorFilter(filter);}public int getOpacity(){return PixelFormat.TRANSLUCENT;}
        };d.setBounds(0,0,dp(c,20),dp(c,20));return d;
    }
    public static void primary(Button b){b.setTextColor(Color.WHITE);b.setBackgroundTintList(null);b.setBackground(shape(b.getContext(),ACCENT,9,false));}
    public static EditText input(Context c,String hint,boolean number){EditText e=new CompactInput(c);e.setTextColor(INK);e.setTextSize(14);e.setHintTextColor(MUTED);e.setHint(hint);e.setPadding(dp(c,12),0,dp(c,12),0);e.setBackground(shape(c,BG,8,true));e.setSingleLine(number);if(number)e.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);return e;}
    public static void gap(LinearLayout parent,int height){View gap=new View(parent.getContext());parent.addView(gap,new LinearLayout.LayoutParams(1,dp(parent.getContext(),height)));}
    public static ActionRow pair(Context c,View...views){return new ActionRow(c,views);}
    public static AlertDialog modal(Activity a,View content,boolean blur){
        return modal(a,content,blur,20,20);
    }
    public static AlertDialog modal(Activity a,View content,boolean blur,int topPadding,int bottomPadding){
        LinearLayout panel=column(a);int p=dp(a,20);panel.setPadding(p,dp(a,topPadding),p,dp(a,bottomPadding));panel.setBackground(shape(a,Color.WHITE,16,false));panel.addView(content);
        Modal d=new Modal(a);d.setView(panel);
        if(blur){ViewGroup decor=decor(a);
            if(decor.getWidth()>0&&decor.getHeight()>0){
                Bitmap bitmap=blurred(decor);
                ImageView cover=new ImageView(a);cover.setScaleType(ImageView.ScaleType.FIT_XY);cover.setImageBitmap(bitmap);cover.setColorFilter(Color.argb(20,100,100,110),PorterDuff.Mode.SRC_ATOP);decor.addView(cover,new ViewGroup.LayoutParams(-1,-1));
                d.cleanup=()->{decor.removeView(cover);cover.setImageDrawable(null);bitmap.recycle();};
            }
        }
        return d;
    }
    static Bitmap blurred(View view){
        int w=Math.max(1,view.getWidth()/4),h=Math.max(1,view.getHeight()/4);Bitmap bitmap=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);Canvas canvas=new Canvas(bitmap);canvas.drawColor(Color.WHITE);canvas.scale(w/(float)view.getWidth(),h/(float)view.getHeight());view.draw(canvas);
        int[] pixels=new int[w*h],temp=new int[w*h];bitmap.getPixels(pixels,0,w,0,0,w,h);
        for(int pass=0;pass<2;pass++){for(int y=0;y<h;y++)for(int x=0;x<w;x++){int r=0,g=0,b=0;for(int k=-2;k<=2;k++){int at=pass==0?y*w+Math.max(0,Math.min(w-1,x+k)):Math.max(0,Math.min(h-1,y+k))*w+x;int p=pixels[at];r+=(p>>16)&255;g+=(p>>8)&255;b+=p&255;}temp[y*w+x]=0xff000000|((r/5)<<16)|((g/5)<<8)|(b/5);}int[] swap=pixels;pixels=temp;temp=swap;}
        bitmap.setPixels(pixels,0,w,0,0,w,h);return bitmap;
    }
    public static AlertDialog confirm(Activity a,String title,Runnable yes){return confirm(a,title,null,yes);}
    public static AlertDialog confirm(Activity a,String title,View extra,Runnable yes){
        LinearLayout body=column(a);gap(body,12);TextView label=text(a,title,17);label.setGravity(Gravity.CENTER);body.addView(label);gap(body,24);if(extra!=null){body.addView(extra);gap(body,14);}
        AlertDialog dialog=modal(a,body,true);Button accept=button(a,"确认",()->{dialog.dismiss();yes.run();});primary(accept);
        body.addView(pair(a,accept,button(a,"取消",dialog::dismiss)));dialog.show();return dialog;
    }
    /** Style framework actions before the first draw without replacing cancel/show listeners. */
    static AlertDialog.Builder alert(Context context){
        return new AlertDialog.Builder(context){
            @Override public AlertDialog create(){
                AlertDialog dialog=super.create();
                styleActions(dialog);
                return dialog;
            }
        };
    }
    static void styleActions(AlertDialog dialog){
        dialog.getWindow().getDecorView().addOnAttachStateChangeListener(new View.OnAttachStateChangeListener(){
            @Override public void onViewDetachedFromWindow(View v){}
            @Override public void onViewAttachedToWindow(View decor){
                decor.removeOnAttachStateChangeListener(this);
                Button positive=dialog.getButton(DialogInterface.BUTTON_POSITIVE);
                Button negative=dialog.getButton(DialogInterface.BUTTON_NEGATIVE);
                Button neutral=dialog.getButton(DialogInterface.BUTTON_NEUTRAL);
                int count=0;
                for(Button b:new Button[]{positive,negative,neutral})if(b!=null&&b.getVisibility()==View.VISIBLE)count++;
                for(Button b:new Button[]{positive,negative,neutral}){
                    if(b==null||b.getVisibility()!=View.VISIBLE)continue;
                    styleAction(b,b==positive&&count>1,count);
                }
                ListView list=dialog.getListView();
                if(list!=null&&list.getChoiceMode()==ListView.CHOICE_MODE_MULTIPLE){
                    list.setOnHierarchyChangeListener(new ViewGroup.OnHierarchyChangeListener(){
                        @Override public void onChildViewAdded(View parent,View child){
                            if(child instanceof CheckedTextView)
                                ((CheckedTextView)child).setCheckMarkTintList(ColorStateList.valueOf(MUTED));
                        }
                        @Override public void onChildViewRemoved(View parent,View child){}
                    });
                }
            }
        });
    }
    private static void styleAction(Button button,boolean primary,int count){
        Context context=button.getContext();
        int padding=dp(context,count==3?6:10);
        button.setAllCaps(false);
        button.setTextSize(14);
        button.setTypeface(Typeface.DEFAULT);
        button.setLetterSpacing(0);
        button.setSingleLine(false);
        button.setEllipsize(null);
        button.setHorizontallyScrolling(false);
        button.setMinWidth(dp(context,44));
        button.setMinimumWidth(dp(context,44));
        button.setStateListAnimator(null);
        button.setElevation(0);
        button.setGravity(Gravity.CENTER);
        button.setBackgroundTintList(null);
        if(primary)primary(button);else button.setBackground(actionBackground(context));
        button.setTextColor(new ColorStateList(new int[][]{{-android.R.attr.state_enabled},{}},
            new int[]{primary?0xffdadce1:0xffa1a5ad,primary?Color.WHITE:INK}));
        button.setPadding(padding,0,padding,0);
        compact(button);
        ViewGroup.LayoutParams params=button.getLayoutParams();
        params.height=ViewGroup.LayoutParams.WRAP_CONTENT;
        if(params instanceof ViewGroup.MarginLayoutParams){
            ViewGroup.MarginLayoutParams margins=(ViewGroup.MarginLayoutParams)params;
            margins.setMarginStart(dp(context,4));
            margins.setMarginEnd(dp(context,4));
            // Baseline alignment also subtracts the bottom margin from a bottom-aligned
            // button's top edge, clipping the outline against the button bar's padding.
            if(button.getParent() instanceof LinearLayout)
                ((LinearLayout)button.getParent()).setBaselineAligned(false);
            margins.topMargin=dp(context,4);
            margins.bottomMargin=dp(context,4);
        }
        button.setLayoutParams(params);
    }
    static Drawable actionBackground(Context context){
        return new RippleDrawable(ColorStateList.valueOf(0x18777777),shape(context,0xfffafafb,9,true),null);
    }
    static CheckBox checkBox(Context context){
        CheckBox box=new CheckBox(context);
        box.setTextColor(INK);
        box.setButtonTintList(ColorStateList.valueOf(MUTED));
        return box;
    }
    public static void notice(Activity a,String message){
        ViewGroup decor=decor(a);TextView label=text(a,message,14);label.setGravity(Gravity.CENTER);int p=dp(a,14);label.setPadding(p,p,p,p);label.setBackground(shape(a,Color.WHITE,12,true));label.setElevation(dp(a,6));
        FrameLayout.LayoutParams params=new FrameLayout.LayoutParams(-2,-2,Gravity.TOP|Gravity.CENTER_HORIZONTAL);params.topMargin=dp(a,32);params.leftMargin=params.rightMargin=dp(a,24);decor.addView(label,params);
        label.setAlpha(0);label.animate().alpha(1).setDuration(160).start();new Handler(Looper.getMainLooper()).postDelayed(()->decor.removeView(label),3000);
    }
    public static void sheet(View view){
        view.animate().cancel();view.setVisibility(View.VISIBLE);
        // Position the measured sheet before its first frame. Posting this work
        // lets the expanded menu flash in place before the slide begins.
        view.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener(){
            public boolean onPreDraw(){
                view.getViewTreeObserver().removeOnPreDrawListener(this);
                if(view.getVisibility()==View.VISIBLE){view.setTranslationY(view.getHeight());view.animate().translationY(0).setDuration(220).start();}
                return true;
            }
        });
    }
}
