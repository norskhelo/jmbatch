package app.jmbatch.android;

import android.app.Activity;
import android.graphics.Typeface;
import android.text.InputType;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.widget.*;

/** Inline controls in Settings > Download. A stored secret never goes back into a view. */
final class OcrSettings {
    static void add(Activity a,LinearLayout parent,int font) {
        add(a,parent,font,new OcrKey(a));
    }

    static void add(Activity a,LinearLayout parent,int font,OcrKey key) {
        Ui.gap(parent,18);
        LinearLayout title=row(a);
        TextView heading=Ui.text(a,"图片识别",font+3);
        heading.setTypeface(null,Typeface.BOLD);
        title.addView(heading,new LinearLayout.LayoutParams(0,-2,1));
        title.addView(caption(a,"优先使用 UAPI 免费额度",font));
        parent.addView(title);
        Ui.gap(parent,9);

        LinearLayout credentials=row(a);
        EditText input=Ui.input(a,"",false);
        input.setTextSize(font+1);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD
                |InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setTypeface(Typeface.DEFAULT);
        input.setImeOptions(EditorInfo.IME_ACTION_DONE|EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        input.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        input.setSaveEnabled(false);
        input.setContentDescription("DeepSeek API Key");
        protectEntry(a,input);
        credentials.addView(input,new LinearLayout.LayoutParams(0,-2,1));
        parent.addView(credentials);

        LinearLayout backup=row(a);
        CheckBox use=Ui.checkBox(a);
        use.setText("启用 DeepSeek 备用");
        use.setTextSize(font+1);
        use.setChecked(key.enabled());
        backup.addView(use,new LinearLayout.LayoutParams(0,-2,1));
        parent.addView(backup);
        TextView help=caption(a,"UAPI 不可用时，图片会发送至 DeepSeek，按你的账户计费。",font);
        parent.addView(help);
        TextView status=Ui.text(a,"",font);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        status.setVisibility(View.GONE);
        parent.addView(status);

        // Removal is confirmed in the same row, without opening another surface.
        LinearLayout confirm=row(a);
        confirm.addView(Ui.text(a,"移除密钥？",font+1),new LinearLayout.LayoutParams(0,-2,1));
        confirm.setVisibility(View.GONE);
        parent.addView(confirm);
        Button remove=button(a,"移除密钥",font,()->{
            backup.setVisibility(View.GONE);
            help.setVisibility(View.GONE);
            status.setVisibility(View.GONE);
            credentials.setVisibility(View.GONE);
            confirm.setVisibility(View.VISIBLE);
        });
        backup.addView(remove);
        Runnable reset=()->{
            confirm.setVisibility(View.GONE);
            credentials.setVisibility(View.VISIBLE);
            backup.setVisibility(View.VISIBLE);
            help.setVisibility(View.VISIBLE);
            input.setHint(key.saved()?"密钥已保存，可输入新密钥":"输入 DeepSeek API Key");
            remove.setVisibility(key.saved()?View.VISIBLE:View.GONE);
            status.setVisibility(View.GONE);
        };
        reset.run();
        Button save=button(a,"保存",font+2,()->{
            String token=input.getText().toString().trim();
            if(!OcrKey.valid(token)) {
                feedback(status,"请填写有效的 DeepSeek API Key",true);
                return;
            }
            try {
                key.save(token,use.isChecked());
                input.setText("");
                input.clearFocus();
                reset.run();
                feedback(status,use.isChecked()?"已保存并启用备用识别":"已保存密钥",false);
            } catch(Exception e) {
                feedback(status,"无法加密保存，请检查设备密钥库",true);
            }
        });
        LinearLayout.LayoutParams spacing=new LinearLayout.LayoutParams(-2,-2);
        spacing.leftMargin=Ui.dp(a,8);
        credentials.addView(save,spacing);
        input.setOnEditorActionListener((v,action,event)->{
            if(action!=EditorInfo.IME_ACTION_DONE) return false;
            if(input.length()>0) save.performClick();
            return false;
        });
        use.setOnCheckedChangeListener((box,checked)->{
            if(!key.saved()) {
                if(checked) feedback(status,"填写并保存密钥后生效",false);
                else status.setVisibility(View.GONE);
                return;
            }
            key.setEnabled(checked);
            status.setVisibility(View.GONE);
        });
        confirm.addView(button(a,"确认移除",font+1,()->{
            key.clear();
            input.setText("");
            use.setChecked(false);
            reset.run();
        }));
        confirm.addView(button(a,"取消",font+1,reset),new LinearLayout.LayoutParams(spacing));
    }

    private static void protectEntry(Activity a,EditText input) {
        Window w=a.getWindow();
        int flag=WindowManager.LayoutParams.FLAG_SECURE;
        if((w.getAttributes().flags&flag)!=0) return;
        input.setOnFocusChangeListener((v,focused)->{
            if(focused) w.addFlags(flag);
            else w.clearFlags(flag);
        });
        input.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            public void onViewAttachedToWindow(View v) {}
            public void onViewDetachedFromWindow(View v) {
                input.setText("");
                w.clearFlags(flag);
            }
        });
    }

    private static LinearLayout row(Activity a) {
        LinearLayout row=new LinearLayout(a);
        row.setGravity(Gravity.CENTER_VERTICAL);
        return row;
    }

    private static Button button(Activity a,String title,int size,Runnable action) {
        Button b=Ui.button(a,title,action);
        b.setTextSize(size);
        return b;
    }

    private static void feedback(TextView label,String value,boolean error) {
        label.setText(value);
        label.setTextColor(error?0xffa33732:Ui.SECONDARY_TEXT);
        label.setVisibility(View.VISIBLE);
    }

    private static TextView caption(Activity a,String value,int size) {
        TextView label=Ui.text(a,value,size);
        label.setTextColor(Ui.SECONDARY_TEXT);
        return label;
    }

    static TextView note(Activity a,String value) { return caption(a,value,13); }
}
