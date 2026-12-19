package app.jmbatch.android;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Checkable;

/** Shared download and library selection square with a bottom-up fill and a white tick. */
public final class TaskSelectionBox extends View implements Checkable {
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box=new RectF();
    private final Path tick=new Path();
    private boolean checked;
    private float fill;
    private ValueAnimator filling;

    public TaskSelectionBox(Context context){super(context);setVisibility(GONE);setFocusable(true);}

    public void bind(boolean selecting,boolean value){
        bind(selecting,value,true);
    }

    public void bind(boolean selecting,boolean value,boolean animate){
        if(!selecting){
            cancelAnimation();checked=false;fill=0;setSelected(false);setAlpha(1);setVisibility(GONE);return;
        }
        boolean entering=getVisibility()!=VISIBLE;
        if(animate&&!entering&&checked==value)return; // Progress refreshes must not restart the effect.
        cancelAnimation();checked=value;setSelected(value);setVisibility(VISIBLE);
        float target=value?1:0;
        if(!animate||!isAttachedToWindow()||!ValueAnimator.areAnimatorsEnabled()){fill=target;setAlpha(1);invalidate();return;}
        if(entering){fill=0;setAlpha(0);animate().alpha(1).setDuration(100).start();}
        else setAlpha(1);
        if(fill!=target){
            filling=ValueAnimator.ofFloat(fill,target);filling.setStartDelay(entering?100:0);filling.setDuration(160);
            filling.addUpdateListener(animation->{fill=(float)animation.getAnimatedValue();invalidate();});filling.start();
        }
        invalidate();
    }

    private void cancelAnimation(){animate().cancel();if(filling!=null){filling.cancel();filling=null;}}
    @Override protected void onSizeChanged(int w,int h,int oldW,int oldH){
        super.onSizeChanged(w,h,oldW,oldH);
        float d=getResources().getDisplayMetrics().density,cx=w/2f,cy=h/2f;
        tick.rewind();
        tick.moveTo(cx-5.5f*d,cy);
        tick.lineTo(cx-1.75f*d,cy+3.75f*d);
        tick.lineTo(cx+5.75f*d,cy-3.75f*d);
    }
    @Override protected void onDraw(Canvas canvas){
        super.onDraw(canvas);float density=getResources().getDisplayMetrics().density,side=20*density,radius=2*density;
        box.set((getWidth()-side)/2,(getHeight()-side)/2,(getWidth()+side)/2,(getHeight()+side)/2);
        paint.setColor(Ui.ACCENT);paint.setStyle(Paint.Style.FILL);
        if(fill>0){int saved=canvas.save();canvas.clipRect(box.left,box.bottom-side*fill,box.right,box.bottom);canvas.drawRoundRect(box,radius,radius,paint);canvas.restoreToCount(saved);}
        paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(1.5f*density);canvas.drawRoundRect(box,radius,radius,paint);
        if(checked&&fill>=.75f){
            paint.setColor(Color.WHITE);
            paint.setStrokeWidth(2*density);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            canvas.drawPath(tick,paint);
        }
    }
    @Override public boolean isChecked(){return checked;}
    @Override public void setChecked(boolean value){bind(getVisibility()==VISIBLE,value);}
    @Override public void toggle(){setChecked(!checked);}
    @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info){super.onInitializeAccessibilityNodeInfo(info);info.setClassName("android.widget.CheckBox");info.setCheckable(true);info.setChecked(checked);}
    @Override protected void onDetachedFromWindow(){cancelAnimation();super.onDetachedFromWindow();}
}
