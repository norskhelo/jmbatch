package app.jmbatch.android;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.content.res.TypedArray;
import android.util.LruCache;
import android.os.*;
import android.text.*;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Searchable multiselect library; storage work never runs on the UI thread. */
public final class LibraryScreen {
    private final Activity activity;
    private final Store store;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final AtomicBoolean cancelled=new AtomicBoolean();
    private final Set<String> selected=new HashSet<>();
    private LibraryStore library;
    private Dialog dialog;
    private FrameLayout page;
    private LinearLayout sheet,moveBar;
    private TextView selectionTitle;
    private Button sortButton;
    private String sort="name";
    private boolean descending, moving;
    private boolean metadataScanning;
    private final Set<String> metadataScanAttempted=new HashSet<>();
    private List<LibraryStore.Entry> movingItems;
    private String moveOrigin="";
    private Bundle moveViewport;
    private JmApi.Control batchUpdateControl;
    private final ExecutorService updateWorker=Executors.newSingleThreadExecutor();
    public boolean back(){if(moving){cancelMove();return true;}if(batchMode){setBatchMode(false);return true;}if(!collection.isEmpty()){navigate("");return true;}return false;}

    private EditText query;
    private CheckBox favorites;
    private TextView status;
    private TextView breadcrumb;
    private Button backButton;
    private String collection="";
    private Map<String,List<LibraryStore.Entry>> collectionPreviews=new HashMap<>();
    private LibraryGridView list;
    private boolean tiles;
    private RadioGroup displaySelector;
    private Button stop;
    private Button modeButton;
    private TextView hint;
    private LinearLayout selectionControls,batchActions;
    private final List<Button> singleButtons=new ArrayList<>(),batchButtons=new ArrayList<>();
    private boolean batchMode;
    private BaseAdapter adapter;
    private static final int MAX_PENDING_COVERS=24;
    private final ThreadPoolExecutor coverWorker=new ThreadPoolExecutor(1,1,0L,TimeUnit.MILLISECONDS,new ArrayBlockingQueue<>(MAX_PENDING_COVERS));
    private static final class Cover {final Bitmap bitmap;Cover(Bitmap bitmap){this.bitmap=bitmap;}}
    private final LruCache<String,Cover> coverCache=new LruCache<String,Cover>(8*1024*1024){protected int sizeOf(String key,Cover cover){return cover.bitmap==null?1024:cover.bitmap.getByteCount();}};
    private final Set<String> coverPending=new HashSet<>();
    private int coverGeneration;
    private boolean coverScrolling;
    private List<LibraryStore.Entry> entries=new ArrayList<>();
    private boolean busy,loading;
    private boolean returningFromReader;
    private Bundle pendingViewState;
    private int generation;
    private String filter="",report="";
    private volatile CancellationSignal scanSignal;
    private volatile JmApi.Control updateControl;
    private final ChapterUpdates.Open chapterUpdateSession;
    public LibraryScreen(Activity activity,Store store){this(activity,store,(options,cookie,control)->ChapterUpdates.open(activity,options,cookie,control));}
    LibraryScreen(Activity activity,Store store,ChapterUpdates.Open open){this.activity=activity;this.store=store;this.chapterUpdateSession=open;}
    private int dp(int n){return (int)(n*activity.getResources().getDisplayMetrics().density);}
    private boolean visible(){return page!=null&&page.getParent()!=null&&!activity.isFinishing()&&!activity.isDestroyed()&&(dialog==null||dialog.isShowing());}
    private String title(LibraryStore.Entry e){return e.id.isEmpty()?e.title:"JM"+e.id+" · "+e.title;}
    private Button button(String text,Runnable action){Button b=new ActionButton(activity);b.setText(text);b.setTextSize(14);b.setOnClickListener(v->{if(!busy&&!loading)action.run();});return b;}
    private void row(LinearLayout body,Button... buttons){body.addView(new ActionRow(activity,buttons));}
    public boolean isOpen(){return visible();}
    public void close(){if(dialog!=null){dialog.dismiss();return;}dispose();if(page!=null&&page.getParent()!=null)((ViewGroup)page.getParent()).removeView(page);}
    private void dispose(){generation++;resetCovers();cancel();worker.shutdown();updateWorker.shutdownNow();coverWorker.shutdownNow();}
    public void refresh(){load();}
    public void resetPage(){
        if(!visible())return;
        generation++; // Reject any result that still targets the previous folder.
        moving=false;batchMode=false;movingItems=null;moveViewport=null;moveOrigin="";collection="";
        selected.clear();list.clearChoices();list.setChoiceMode(ListView.CHOICE_MODE_NONE);
        boolean working=busy;busy=true;query.setText("");favorites.setChecked(false);busy=working;
        report="";returningFromReader=false;pendingViewState=new Bundle();
        sheet.animate().cancel();sheet.setVisibility(View.GONE);moveBar.setVisibility(View.GONE);
        batchActions.setVisibility(View.GONE);selectionTitle.setVisibility(View.VISIBLE);modeButton.setText("批量处理");
        long now=SystemClock.uptimeMillis();MotionEvent cancel=MotionEvent.obtain(now,now,MotionEvent.ACTION_CANCEL,0,0,0);
        list.dispatchTouchEvent(cancel);cancel.recycle();list.smoothScrollBy(0,0);list.restorePosition(0,0);
        coverScrolling=false;
        cancelCoverJobs();
        load(false);
    }
    public void resume(){if(returningFromReader&&visible()){returningFromReader=false;load();}}
    public Bundle saveState(){
        if(!visible())return null;
        Bundle state=new Bundle();state.putString("query",query.getText().toString());state.putBoolean("favorites",favorites.isChecked());
        state.putBoolean("batch",batchMode);state.putStringArrayList("selected",new ArrayList<>(selected));state.putString("report",report);
        state.putString("collection",collection);
        Bundle viewport=pendingViewState!=null?pendingViewState:viewportState();state.putBundle("viewport",viewport);
        return state;
    }
    private Bundle viewportState(){
        Bundle state=new Bundle();int first=list.getFirstVisiblePosition();View child=list.getChildAt(0);
        state.putInt("first",first);state.putInt("top",child==null?0:child.getTop());
        if(first>=0&&first<entries.size())state.putString("anchor",entries.get(first).uri);
        return state;
    }
    private void restoreViewport(Bundle state){
        if(state==null||entries.isEmpty())return;
        int first=Math.max(0,Math.min(state.getInt("first"),entries.size()-1));String anchor=state.getString("anchor","");
        for(int i=0;i<entries.size();i++)if(entries.get(i).uri.equals(anchor)){first=i;break;}
        list.restorePosition(first,state.getInt("top"));
    }
    private LinearLayout toolbar;
    public void show(){show(null);}
    public void show(Bundle saved){
        if(visible())return;
        page=new FrameLayout(activity);page.setBackground(Ui.shape(activity,android.graphics.Color.WHITE,18,true));
        LinearLayout root=Ui.column(activity);root.setPadding(dp(12),dp(8),dp(12),dp(8));root.setFocusableInTouchMode(true);page.addView(root,new FrameLayout.LayoutParams(-1,-1));
        root.addView(Ui.heading(activity,"漫画库"));
        hint=new TextView(activity);hint.setTextSize(12);query=new EditText(activity);favorites=Ui.checkBox(activity);modeButton=button("批量处理",()->setBatchMode(!batchMode));displaySelector=new RadioGroup(activity);selectionControls=Ui.column(activity);
        sortButton=button("排序方式",this::sortMenu);Button newCollection=Ui.button(activity,"",()->editCollection(null));newCollection.setTextSize(16);Ui.square(newCollection);newCollection.setForeground(new android.graphics.drawable.InsetDrawable(Ui.icon(activity,"folder"),.18f,.18f,.18f,.18f));newCollection.setContentDescription("新建收藏夹");toolbar=new LinearLayout(activity);toolbar.setBaselineAligned(false);toolbar.setGravity(Gravity.CENTER_VERTICAL);LinearLayout leftTools=new LinearLayout(activity);leftTools.setGravity(Gravity.CENTER_VERTICAL);leftTools.addView(button("检查更新",this::checkAllUpdates));LinearLayout.LayoutParams sortSpace=new LinearLayout.LayoutParams(-2,-2);sortSpace.leftMargin=dp(8);leftTools.addView(sortButton,sortSpace);toolbar.addView(leftTools,new LinearLayout.LayoutParams(0,-2,1));toolbar.addView(newCollection,new LinearLayout.LayoutParams(-2,-2));root.addView(toolbar);
        // Keep the left actions in place while raising the taller folder button.
        toolbar.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->toolbar.setTranslationY((leftTools.getHeight()-newCollection.getHeight())/2f));
        breadcrumb=Ui.text(activity,"漫画库",12);breadcrumb.setTextColor(Ui.MUTED);backButton=button("返回漫画库",()->navigate(""));
        status=Ui.text(activity,"",12);status.setTextColor(Ui.MUTED);
        Ui.gap(root,12);tiles=true;list=new LibraryGridView(activity);list.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);list.setHorizontalSpacing(dp(6));list.setVerticalSpacing(dp(10));list.setNumColumns(4);list.setChoiceMode(ListView.CHOICE_MODE_NONE);adapter=new CoverAdapter();list.setAdapter(adapter);root.addView(list,new LinearLayout.LayoutParams(-1,0,1));
        list.setOnScrollListener(new AbsListView.OnScrollListener(){
            public void onScroll(AbsListView v,int first,int count,int total){fillVisibleCovers();}
            public void onScrollStateChanged(AbsListView v,int state){
                coverScrolling=state!=SCROLL_STATE_IDLE;
                if(coverScrolling)cancelCoverJobs();else fillVisibleCovers();
            }
        });
        list.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->fillVisibleCovers());
        list.setOnItemClickListener((p,v,position,id)->itemClick(position));list.setOnItemLongClickListener((p,v,position,id)->itemLongClick(position));

        sheet=Ui.column(activity);sheet.setPadding(dp(16),dp(18),dp(16),dp(20));sheet.setBackground(Ui.shape(activity,android.graphics.Color.WHITE,18,true));sheet.setElevation(dp(12));selectionTitle=Ui.text(activity,"",16);selectionTitle.setTypeface(null,android.graphics.Typeface.BOLD);selectionTitle.setGravity(Gravity.CENTER);sheet.addView(selectionTitle);Ui.gap(sheet,14);
        batchActions=Ui.column(activity);sheet.addView(batchActions);
        Button export=button("导出",()->{List<LibraryStore.Entry> items=selection();if(!items.isEmpty())new ExportScreen(activity,store,items,this::load).show();}),delete=button("删除",()->confirmRemove(true)),share=Ui.iconButton(activity,"share","",this::shareSelection),favorite=button("收藏",()->{List<LibraryStore.Entry> items=selection();boolean all=true;for(LibraryStore.Entry e:items)all&=e.favorite;favorite(!all);}),move=button("移动",this::beginMove),cancel=button("取消",()->setBatchMode(false));
        share.setTextSize(14);batchButtons.addAll(Arrays.asList(export,delete,share,favorite,move));batchActions.addView(new ActionRow(activity,3,export,share,delete,favorite,move,cancel));
        moveBar=Ui.column(activity);moveBar.addView(Ui.pair(activity,button("确认",this::commitMove),button("返回",this::cancelMove)));moveBar.setVisibility(View.GONE);sheet.addView(moveBar);page.addView(sheet,new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM));sheet.setVisibility(View.GONE);
        stop=button("停止操作",this::cancel);stop.setEnabled(false);
        if(activity instanceof MainActivity){page.setBackgroundColor(Color.TRANSPARENT);((MainActivity)activity).libraryHost().addView(page,new FrameLayout.LayoutParams(-1,-1));}
        else{dialog=new Dialog(activity);dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);dialog.setContentView(page);dialog.setOnKeyListener((d,key,event)->{if(key==KeyEvent.KEYCODE_BACK&&event.getAction()==KeyEvent.ACTION_UP)return back();return false;});dialog.setOnDismissListener(d->dispose());dialog.show();dialog.getWindow().setLayout(-1,(int)(activity.getResources().getDisplayMetrics().heightPixels*.93));}
        setBatchMode(saved!=null&&saved.getBoolean("batch"));
        if(saved!=null){
            collection=saved.getString("collection","");
            query.setText(saved.getString("query",""));favorites.setChecked(saved.getBoolean("favorites"));report=saved.getString("report","");
            ArrayList<String> choices=saved.getStringArrayList("selected");if(batchMode&&choices!=null)selected.addAll(choices);
            filter=query.getText().toString()+"|"+favorites.isChecked()+"|"+collection;pendingViewState=saved.getBundle("viewport");
        }
        root.requestFocus();
        query.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int st,int c,int a){}public void onTextChanged(CharSequence s,int st,int before,int count){load();}public void afterTextChanged(Editable e){}});
        favorites.setOnCheckedChangeListener((b,c)->load());load();
    }
    private void changeDisplay(boolean value){
        if(busy||loading||tiles==value)return;
        Bundle state=viewportState();tiles=value;list.setNumColumns(tiles?4:1);adapter.notifyDataSetChanged();
        list.post(()->restoreViewport(state));
    }
    private void read(LibraryStore.Entry entry){
        if(entry.isCollection()){navigate(entry.uri);return;}
        returningFromReader=true;
        query.clearFocus();list.requestFocus();
        InputMethodManager keyboard=(InputMethodManager)activity.getSystemService(Context.INPUT_METHOD_SERVICE);
        if(keyboard!=null)keyboard.hideSoftInputFromWindow(query.getWindowToken(),0);
        ReaderActivity.open(activity,entry);
    }
    private void itemClick(int position){
        if(busy||position<0||position>=entries.size()||!list.isEnabled())return;
        LibraryStore.Entry entry=entries.get(position);
        if(entry.isCollection()){navigate(entry.uri);return;}
        // AbsListView toggles its choice before delivering the click. Destination
        // browsing must keep the original move selection, even when a comic is tapped.
        if(moving){list.setItemChecked(position,selected.contains(entry.uri));return;}
        if(!batchMode){read(entry);return;}
        if(!selected.add(entry.uri))selected.remove(entry.uri);
        list.setItemChecked(position,selected.contains(entry.uri));counts();
    }
    private boolean itemLongClick(int position){
        if(moving)return true;
        if(!busy&&position>=0&&position<entries.size()&&list.isEnabled()){
            if(entries.get(position).isCollection()){manageCollection(entries.get(position).uri);return true;}
            if(!batchMode)setBatchMode(true);
            selected.add(entries.get(position).uri);list.setItemChecked(position,true);counts();
        }
        return true;
    }
    private void setBatchMode(boolean value){
        if(busy||loading)return;
        batchMode=value;selected.clear();list.clearChoices();
        list.setChoiceMode(value?ListView.CHOICE_MODE_MULTIPLE:ListView.CHOICE_MODE_NONE);
        modeButton.setText(value?"完成":"批量处理");
        hint.setText(value?"勾选漫画后可移入收藏夹；点击“完成”退出。":"点击漫画阅读，点击收藏夹进入；长按可管理。");
        selectionControls.setVisibility(View.GONE);batchActions.setVisibility(value?View.VISIBLE:View.GONE);
        if(value){selectionTitle.setVisibility(View.VISIBLE);moveBar.setVisibility(View.GONE);Ui.sheet(sheet);}else if(!moving)sheet.setVisibility(View.GONE);
        adapter.notifyDataSetChanged();counts();
    }
    private void cancelCoverJobs(){
        coverGeneration++;
        coverWorker.getQueue().clear();
        coverPending.clear();
    }
    private void resetCovers(){cancelCoverJobs();coverCache.evictAll();}

    // GridView also binds rows just to measure them. Dispatch work only for
    // attached rows, and only while idle. A fast fling can still use the LRU.
    private void fillVisibleCovers(){
        if(coverScrolling||!visible()||coverWorker.isShutdown())return;
        int first=list.getFirstVisiblePosition();
        if(first<0)return;
        for(int i=0;i<list.getChildCount()&&first+i<entries.size();i++){
            if(!(list.getChildAt(i) instanceof CoverRow))continue;
            CoverRow row=(CoverRow)list.getChildAt(i);
            LibraryStore.Entry entry=entries.get(first+i);
            if(!entry.uri.equals(row.boundUri))continue;
            Cover cover=coverCache.get(entry.uri);
            if(cover!=null){row.showCover(entry,cover.bitmap);continue;}
            if(row.displayed==null&&coverPending.size()<MAX_PENDING_COVERS&&coverPending.add(entry.uri))
                requestCover(entry,first+i);
        }
    }
    private void requestCover(LibraryStore.Entry entry,int position){
        final int ticket=coverGeneration;
        List<LibraryStore.Entry> previews=collectionPreviews.getOrDefault(entry.uri,Collections.emptyList());
        try{
            coverWorker.execute(()->{
                Context context=activity.getApplicationContext();
                Bitmap result=entry.isCollection()?CollectionCover.load(context,entry.uri,previews):LibraryCover.load(context,entry);
                main.post(()->{
                    if(!visible()||ticket!=coverGeneration)return;
                    boolean full=coverPending.size()==MAX_PENDING_COVERS;
                    coverPending.remove(entry.uri);
                    coverCache.put(entry.uri,new Cover(result));
                    View tile=list.getChildAt(position-list.getFirstVisiblePosition());
                    boolean same=tile instanceof CoverRow&&entry.uri.equals(((CoverRow)tile).boundUri);
                    if(same)((CoverRow)tile).showCover(entry,result);
                    // A large viewport may have overflowed the queue, or a sort
                    // may have moved this entry to a different tile.
                    if(full||!same)fillVisibleCovers();
                });
            });
        }catch(RejectedExecutionException error){coverPending.remove(entry.uri);}
    }
    private final class CoverRow extends LinearLayout implements Checkable {
        final ImageView image;final TextView placeholder,star,number;final CheckedTextView text;final boolean tile=tiles;
        final TaskSelectionBox choice;boolean choosing;String boundUri;
        private Bitmap displayed;
        private android.graphics.drawable.Drawable folderIcon;
        CoverRow(){
            super(activity);
            setOrientation(tile?LinearLayout.VERTICAL:LinearLayout.HORIZONTAL);
            setGravity(tile?Gravity.TOP:Gravity.CENTER_VERTICAL);
            if(!tile)setPadding(dp(4),dp(8),dp(4),dp(8));
            FrameLayout frame=new FrameLayout(activity){
                private final android.graphics.Path clip=new android.graphics.Path();
                @Override protected void onSizeChanged(int w,int h,int oldW,int oldH){
                    super.onSizeChanged(w,h,oldW,oldH);
                    if(tile){
                        clip.rewind();
                        clip.addRoundRect(0,0,w,h,dp(9),dp(9),android.graphics.Path.Direction.CW);
                    }
                }
                @Override protected void dispatchDraw(android.graphics.Canvas canvas){
                    if(!tile){super.dispatchDraw(canvas);return;}
                    int save=canvas.save();
                    canvas.clipPath(clip);
                    super.dispatchDraw(canvas);
                    canvas.restoreToCount(save);
                }
                @Override protected void onMeasure(int widthSpec,int heightSpec){
                    // Four columns can be much narrower than the old fixed 136dp cover.
                    if(tile&&MeasureSpec.getMode(widthSpec)!=MeasureSpec.UNSPECIFIED)
                        heightSpec=MeasureSpec.makeMeasureSpec(Math.max(1,Math.round(MeasureSpec.getSize(widthSpec)*4f/3f)),MeasureSpec.EXACTLY);
                    super.onMeasure(widthSpec,heightSpec);
                }
            };
            if(tile){
                frame.setBackground(Ui.shape(activity,Ui.BG,9,false));
                android.graphics.drawable.GradientDrawable edge=Ui.shape(activity,Color.TRANSPARENT,9,false);
                edge.setStroke(dp(1),0x241d1f26);
                frame.setForeground(edge);
            }else{
                frame.setBackgroundColor(Ui.BG);
                setBackground(Ui.shape(activity,Color.WHITE,10,true));
            }
            image=new ImageView(activity);image.setScaleType(ImageView.ScaleType.CENTER_CROP);frame.addView(image,new FrameLayout.LayoutParams(-1,-1));
            placeholder=new TextView(activity);placeholder.setText("暂无\n封面");placeholder.setTextSize(12);placeholder.setGravity(Gravity.CENTER);placeholder.setTextColor(Ui.SECONDARY_TEXT);frame.addView(placeholder,new FrameLayout.LayoutParams(-1,-1));
            star=Ui.text(activity,"★",22);star.setTextColor(0xffd6a039);FrameLayout.LayoutParams badge=new FrameLayout.LayoutParams(-2,-2,Gravity.TOP|Gravity.LEFT);badge.leftMargin=dp(4);frame.addView(star,badge);
            choice=new TaskSelectionBox(activity);choice.setFocusable(false);choice.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);frame.addView(choice,new FrameLayout.LayoutParams(dp(28),dp(28),Gravity.TOP|Gravity.RIGHT));
            addView(frame,new LinearLayout.LayoutParams(tile?-1:dp(64),tile?-2:dp(86)));
            text=new CheckedTextView(activity);text.setTextSize(tile?13:14);if(tile)text.setTypeface(null,android.graphics.Typeface.BOLD);text.setSingleLine(true);text.setTextColor(Ui.INK);text.setGravity(Gravity.CENTER);text.setEllipsize(TextUtils.TruncateAt.MARQUEE);text.setMarqueeRepeatLimit(-1);text.setSelected(true);text.setPadding(tile?0:dp(12),tile?dp(4):0,0,0);
            // On Android 9 a full-width marquee can draw even short titles at the left edge.
            // Center the view itself and let the cover width bound longer titles.
            LinearLayout.LayoutParams titleLine=tile
                ?new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT,LayoutParams.WRAP_CONTENT)
                :new LinearLayout.LayoutParams(0,LayoutParams.WRAP_CONTENT,1);
            if(tile)titleLine.gravity=Gravity.CENTER_HORIZONTAL;
            addView(text,titleLine);
            number=Ui.text(activity,"",11);
            number.setSingleLine(true);number.setEllipsize(TextUtils.TruncateAt.END);
            number.setTextColor(Ui.MUTED);number.setGravity(Gravity.CENTER);
            // The CJK suffix must not make a folder row taller than a numeric comic ID.
            if(Build.VERSION.SDK_INT>=28)number.setFallbackLineSpacing(false);
            number.setCompoundDrawablePadding(dp(3));
            LinearLayout.LayoutParams line=new LinearLayout.LayoutParams(tile?-1:-2,-2);
            line.gravity=tile?Gravity.CENTER_HORIZONTAL:Gravity.CENTER_VERTICAL;
            addView(number,line);
        }
        private void showCover(LibraryStore.Entry entry,Bitmap bitmap){
            if(entry.uri.equals(boundUri)&&displayed==bitmap)return;
            boundUri=entry.uri;
            displayed=bitmap;
            image.setImageBitmap(bitmap);
            image.setContentDescription(entry.isCollection()?"收藏夹内漫画封面预览":bitmap==null?"暂无封面":"第一页封面");
            placeholder.setText(entry.isCollection()?"收藏夹":"暂无\n封面");
            placeholder.setVisibility(bitmap==null?View.VISIBLE:View.GONE);
        }
        private void bindNumber(LibraryStore.Entry entry){
            boolean folder=entry.isCollection();
            if(folder&&folderIcon==null){
                folderIcon=Ui.icon(activity,"collection");
                int side=Math.round(number.getTextSize());
                folderIcon.setBounds(0,0,side,side);
            }
            // Wrap the icon and count as one centered line. Clear the icon on recycled comics.
            LinearLayout.LayoutParams line=(LinearLayout.LayoutParams)number.getLayoutParams();
            int width=tile&&!folder?LayoutParams.MATCH_PARENT:LayoutParams.WRAP_CONTENT;
            if(line.width!=width){
                line.width=width;
                number.setLayoutParams(line);
            }
            if(folderIcon!=null)number.setCompoundDrawablesRelative(folder?folderIcon:null,null,null,null);
            Ui.setText(number,folder?entry.label:entry.id);
        }
        @Override protected void onMeasure(int widthSpec,int heightSpec){
            super.onMeasure(widthSpec,heightSpec);
            if(!tile)return;
            // Retain the grid's existing row pitch at every screen density.
            int rowPitch=dp(4)+Math.max(1,Math.round((getMeasuredWidth()-2*dp(2))*4f/3f))+dp(6);
            int spare=rowPitch-getChildAt(0).getMeasuredHeight();
            setMeasuredDimension(getMeasuredWidth(),resolveSize(getMeasuredHeight()+Math.max(0,spare),heightSpec));
        }
        private void bindChoice(boolean show,boolean checked,boolean sameEntry){
            choosing=show;text.setCheckMarkDrawable(null);text.setChecked(show&&checked);
            choice.bind(show,show&&checked,sameEntry);
            // Binding recycled rows or refreshed covers is not a user selection change.
            text.jumpDrawablesToCurrentState();
        }
        public boolean isChecked(){return text.isChecked();}public void setChecked(boolean value){text.setChecked(choosing&&value);choice.bind(choosing,choosing&&value);}public void toggle(){setChecked(!isChecked());}
    }
    private final class CoverAdapter extends BaseAdapter {
        public int getCount(){return entries.size();}public Object getItem(int position){return entries.get(position);}public long getItemId(int position){return position;}
        public View getView(int position,View recycled,ViewGroup parent){
            LibraryStore.Entry entry=entries.get(position);
            CoverRow row=recycled instanceof CoverRow?(CoverRow)recycled:null;
            if(row==null||row.tile!=tiles)row=new CoverRow();
            if(!entry.title.contentEquals(row.text.getText()))row.text.setText(entry.title);
            row.bindNumber(entry);
            row.star.setVisibility(entry.favorite?View.VISIBLE:View.GONE);
            row.bindChoice((batchMode||moving)&&!entry.isCollection(),selected.contains(entry.uri),entry.uri.equals(row.boundUri));
            row.text.setSelected(true);
            Cover cover=coverCache.get(entry.uri);
            row.showCover(entry,cover==null?null:cover.bitmap);
            return row;
        }
    }
    private void cancel(){
        cancelled.set(true);
        if(scanSignal!=null)scanSignal.cancel();
        JmApi.Control single=updateControl;
        if(single!=null)single.cancel("检查已取消");
        if(batchUpdateControl!=null){
            batchUpdateControl.cancel("检查已取消");
            batchUpdateControl=null;
        }
    }
    private void counts(){selectionTitle.setText("已选中"+selected.size()+"项");status.setText("共 "+entries.size()+" 项"+(batchMode?"，已选 "+selected.size()+" 项":"")+(report.isEmpty()?"":"\n"+report));modeButton.setEnabled(!busy&&!loading);backButton.setEnabled(!busy&&!loading&&!collection.isEmpty());for(int i=0;i<displaySelector.getChildCount();i++)displaySelector.getChildAt(i).setEnabled(!busy&&!loading);for(Button b:singleButtons)b.setEnabled(!busy&&!loading&&selected.size()==1);for(Button b:batchButtons)b.setEnabled(!busy&&!loading&&!selected.isEmpty());}
    private void select(int mode){if(busy||loading||!batchMode)return;for(int i=0;i<entries.size();i++){LibraryStore.Entry entry=entries.get(i);if(entry.isCollection())continue;String uri=entry.uri;boolean checked=mode==0||(mode==1&&!selected.contains(uri));if(checked)selected.add(uri);else selected.remove(uri);list.setItemChecked(i,checked);}counts();}
    private List<LibraryStore.Entry> selection(){List<LibraryStore.Entry> result=new ArrayList<>();for(LibraryStore.Entry e:entries)if(!e.isCollection()&&selected.contains(e.uri))result.add(e);return result;}
    private void acceptEntries(List<LibraryStore.Entry> result){
        loading=false;entries=result;Set<String> present=new HashSet<>();list.clearChoices();
        for(LibraryStore.Entry e:result)if(!e.isCollection())present.add(e.uri);if(!moving)selected.retainAll(present);
        for(int i=0;i<entries.size();i++)list.setItemChecked(i,selected.contains(entries.get(i).uri));
        adapter.notifyDataSetChanged();restoreViewport(pendingViewState);pendingViewState=null;list.setEnabled(true);counts();
    }
    private void load(){load(true);}
    private void load(boolean refreshCovers){
        if(!visible()||busy)return;
        final int ticket=++generation;String search=query.getText().toString();boolean only=favorites.isChecked();String requestedCollection=collection;String nextFilter=search+"|"+only+"|"+collection;
        if(!filter.equals(nextFilter)){if(!moving)selected.clear();filter=nextFilter;pendingViewState=new Bundle();}
        else if(pendingViewState==null)pendingViewState=viewportState();
        loading=true;counts();status.setText("正在读取…");list.setEnabled(false);
        final String order=sort;
        final boolean reverse=descending;
        worker.execute(()->{
            try{
                library=LibraryStore.get(activity);library.sync(store.snapshot());
                String folder=library.collectionName(requestedCollection)==null?"":requestedCollection;
                List<LibraryStore.Entry> result=browseSorted(search,only,folder,order,reverse);Map<String,List<LibraryStore.Entry>> previews=library.collectionPreviews();String name=library.collectionName(folder);
                main.post(()->{if(!visible()||ticket!=generation)return;collection=folder;breadcrumb.setText(folder.isEmpty()?"漫画库（默认收藏夹）":"漫画库 / "+name);collectionPreviews=previews;if(refreshCovers)resetCovers();acceptEntries(result);prepareMetadata();});
            }catch(Exception error){main.post(()->{if(visible()&&ticket==generation){loading=false;list.setEnabled(true);counts();status.setText(error.getMessage());}});}
        });
    }
    private interface Operation{String run()throws Exception;}
    private void perform(Operation operation,Runnable success){perform(operation,success,true);}
    private void perform(Operation operation,Runnable success,boolean reload){
        if(busy||loading||!visible())return;busy=true;generation++;cancelled.set(false);stop.setEnabled(true);list.setEnabled(false);query.setEnabled(false);favorites.setEnabled(false);if(dialog!=null)dialog.setCancelable(false);counts();status.setText("正在处理…");
        worker.execute(()->{String failure=null,result="";try{library=LibraryStore.get(activity);result=operation.run();}catch(OperationCanceledException | CancellationException e){result="操作已取消，未导入文件";}catch(SecurityException e){failure="目录授权失效或没有写入权限，请重新选择原保存目录授权后重试。";}catch(Exception e){failure=e.getMessage()==null?e.getClass().getSimpleName():e.getMessage();}
            final String error=failure,done=result;main.post(()->{busy=false;scanSignal=null;if(!visible())return;stop.setEnabled(false);list.setEnabled(true);query.setEnabled(true);favorites.setEnabled(true);if(dialog!=null)dialog.setCancelable(true);report=error==null?done:"操作未完成";if(error!=null)message(error);else if(success!=null)success.run();if(reload)load();else counts();});});
    }
    private void message(String text){if(visible())Ui.alert(activity).setMessage(text).setPositiveButton("确定",null).show();}
    private void navigate(String key){
        if(busy||loading)return;
        if(!moving)setBatchMode(false);collection=key;pendingViewState=new Bundle();
        // Suppress intermediate text/filter loads while resetting navigation.
        busy=true;query.setText("");favorites.setChecked(false);busy=false;
        query.clearFocus();list.requestFocus();load(!moving);
    }
    private void editCollection(String key){
        LinearLayout body=Ui.column(activity);TextView title=Ui.heading(activity,key==null?"新建收藏夹":"重命名收藏夹");title.setGravity(Gravity.CENTER);body.addView(title);EditText name=Ui.input(activity,"请输入名称",false);name.setSingleLine(true);if(key!=null)name.setText(library.collectionName(key));body.addView(name);Ui.gap(body,18);AlertDialog modal=Ui.modal(activity,body,false);Button accept=Ui.button(activity,"确认",()->{String value=name.getText().toString().trim();if(value.isEmpty()||value.length()>40){name.setError("请输入 1–40 个字符");return;}modal.dismiss();perform(()->{if(key==null)library.createCollection(value);else library.renameCollection(key,value);return "收藏夹已保存";},null);});Ui.primary(accept);body.addView(Ui.pair(activity,accept,Ui.button(activity,"取消",modal::dismiss)));modal.show();
    }
    private interface CollectionChoice {void chosen(String key);}
    private void chooseCollection(String title,boolean includeDefault,CollectionChoice action){
        try{
            LinkedHashMap<String,String> choices=new LinkedHashMap<>();if(includeDefault)choices.put("","漫画库（默认收藏夹）");choices.putAll(library.collections());
            if(choices.isEmpty()){message("请先新建收藏夹");return;}
            List<String> keys=new ArrayList<>(choices.keySet());Ui.alert(activity).setTitle(title).setItems(choices.values().toArray(new String[0]),(d,i)->action.chosen(keys.get(i))).setNegativeButton("取消",null).show();
        }catch(Exception error){message(error.getMessage());}
    }
    private void manageCollection(){if(!collection.isEmpty())manageCollection(collection);else chooseCollection("选择要管理的收藏夹",false,this::manageCollection);}
    private void manageCollection(String key){
        Ui.alert(activity).setTitle(library.collectionName(key)).setItems(new String[]{"打开收藏夹","重命名","删除收藏夹"},(d,i)->{
            if(i==0)navigate(key);
            else if(i==1)editCollection(key);
            else Ui.alert(activity).setTitle("删除收藏夹").setMessage("仅删除收藏夹，其中漫画将回到漫画库。文件、星标和阅读记录保留。")
                .setNegativeButton("取消",null).setPositiveButton("删除收藏夹",(confirm,w)->perform(()->{library.deleteCollection(key);return "收藏夹已删除，漫画已回到漫画库";},()->{if(collection.equals(key))collection="";})).show();
        }).setNegativeButton("关闭",null).show();
    }
    private void moveToCollection(){
        List<LibraryStore.Entry> items=selection();if(items.isEmpty())return;
        chooseCollection("移入收藏夹",true,key->perform(()->"已将 "+library.moveToCollection(items,key)+" 本漫画移入"+library.collectionName(key),null));
    }
    private void scan(){
        String tree=store.settings.outputUri,label=store.settings.outputLabel;
        Ui.alert(activity).setTitle("扫描保存目录").setMessage(label+"\n将此目录中可识别的图片文件夹、PDF 和 ZIP 添加到漫画库。已存在的漫画保留原有标题和收藏。\n其他目录请先在首页选择后再扫描。").setNegativeButton("取消",null).setPositiveButton("开始扫描",(d,w)->perform(()->{
            CancellationSignal signal=new CancellationSignal();scanSignal=signal;if(cancelled.get())signal.cancel();
            LibraryScanner.Result found=LibraryScanner.scan(activity,tree,label,signal);if(cancelled.get())throw new OperationCanceledException();int added=library.importFound(found.entries);
            return "扫描完成：新增 "+added+" 项，已存在 "+(found.entries.size()-added)+" 项，跳过 "+found.skipped+" 项。";
        },null)).show();
    }
    private void favorite(boolean value){List<LibraryStore.Entry> items=selection();if(items.isEmpty()){message("请先勾选漫画");return;}perform(()->"已更新 "+library.setFavorites(items,value)+" 项收藏。",null);}
    private void confirmRemove(boolean delete){
        List<LibraryStore.Entry> items=selection();if(items.isEmpty())return;
        if(!delete){Ui.confirm(activity,"是否移除记录（文件保留）",()->perform(()->library.removeMany(store,items,false,cancelled::get,(d,t)->{}).summary(),null));return;}
        confirmFileRemoval(items,null);
    }
    boolean fileOperationBusy(){return busy;}
    void confirmFileRemoval(List<LibraryStore.Entry> items,Runnable afterRemoval){
        if(items.isEmpty())return;
        if(busy||loading){Ui.notice(activity,"漫画库正在处理，请稍后重试");return;}
        Map<String,ChapterDeletion.Plan> plans=new LinkedHashMap<>();
        perform(()->{for(LibraryStore.Entry item:items)plans.put(item.uri,ChapterDeletion.inspect(activity,item,cancelled::get));return "请选择要删除的文件或章节";},()->{
            LinearLayout choices=Ui.column(activity);Map<String,Set<Integer>> removed=new LinkedHashMap<>();
            if(afterRemoval!=null)choices.addView(Ui.text(activity,"已选中 "+items.size()+" 本漫画。整本删除将同时移除本地文件和漫画库记录。",14));
            for(LibraryStore.Entry item:items){ChapterDeletion.Plan plan=plans.get(item.uri);Set<Integer> selectedChapters=new LinkedHashSet<>(plan.counts.keySet());removed.put(item.uri,selectedChapters);if(plan.counts.size()<2)continue;choices.addView(Ui.text(activity,title(item),14));
                for(Integer chapter:plan.counts.keySet()){CheckBox choice=Ui.checkBox(activity);choice.setText(plan.counts.size()>1?"第 "+chapter+" 章 · "+plan.counts.get(chapter)+" 页":"整本漫画");choice.setChecked(true);choice.setOnCheckedChangeListener((v,on)->{if(on)selectedChapters.add(chapter);else selectedChapters.remove(chapter);});choices.addView(choice);}}
            ScrollView scroll=new ScrollView(activity);scroll.addView(choices);scroll.setLayoutParams(new LinearLayout.LayoutParams(-1,Math.min(dp(300),dp(64)*items.size()+dp(36)*plans.values().stream().mapToInt(p->p.counts.size()).sum())));
            Ui.confirm(activity,"是否删除文件",choices.getChildCount()==0?null:scroll,()->perform(()->{List<LibraryStore.Entry> full=new ArrayList<>();StringBuilder result=new StringBuilder();for(LibraryStore.Entry item:items){Set<Integer> selectedChapters=removed.get(item.uri);ChapterDeletion.Plan plan=plans.get(item.uri);if(selectedChapters.isEmpty())continue;if(selectedChapters.size()==plan.counts.size())full.add(item);else result.append(ChapterDeletion.delete(activity,store,item,plan,selectedChapters,cancelled::get,text->{})).append("\n");}if(!full.isEmpty())result.append(library.removeMany(store,full,true,cancelled::get,(d,t)->{}).summary());return result.toString();},()->{
                if(afterRemoval==null)setBatchMode(false);
                else{afterRemoval.run();if(!report.isEmpty())Ui.notice(activity,report);}
            }));
        },false); // Inspection is read-only. A reload here could block an immediate confirmation.
    }
    private List<LibraryStore.Entry> browseSorted(String search,boolean only,String folder,String order,boolean reverse)throws java.io.IOException{
        List<LibraryStore.Entry> visible=library.browse(search,only,folder);
        boolean filtered=order.equals("reading")&&!folder.isEmpty()&&(only||!search.trim().isEmpty());
        return LibrarySort.sorted(activity,visible,order,reverse,filtered?library.browse("",false,folder):visible);
    }
    private void sortCached(){
        try{
            if(pendingViewState==null)pendingViewState=viewportState();
            acceptEntries(browseSorted(query.getText().toString(),favorites.isChecked(),collection,sort,descending));
        }catch(Exception error){message(error.getMessage());}
    }
    private void prepareMetadata(){
        if(metadataScanning||!visible())return;
        List<LibraryStore.Entry> pending=new ArrayList<>();
        try{for(LibraryStore.Entry item:library.list("",false))if((item.chapterCount<0||item.pageCount<0)&&metadataScanAttempted.add(item.uri))pending.add(item);}
        catch(Exception error){status.setText(error.getMessage());return;}
        if(pending.isEmpty())return;metadataScanning=true;
        worker.execute(()->{
            boolean changed=false;String failure=null;
            try{changed=library.fillBookCounts(pending);}catch(Exception error){failure=error.getMessage();}
            final boolean updated=changed;final String problem=failure;
            main.post(()->{
                metadataScanning=false;if(!visible())return;
                if(problem!=null){status.setText("漫画信息保存失败："+problem);return;}
                if(updated&&(sort.equals("chapters")||sort.equals("pages"))&&!busy&&!loading)sortCached();
                prepareMetadata();
            });
        });
    }
    private void sortMenu(){
        PopupMenu menu=new PopupMenu(activity,sortButton);
        String[] names={"名称","时间","总页数","章节数","序号","阅读顺序"},values={"name","time","pages","chapters","number","reading"};
        for(int i=0;i<names.length;i++){
            CharSequence label=names[i];
            if(sort.equals(values[i])){
                android.text.SpannableString current=new android.text.SpannableString(names[i]+(descending?"  ↓":"  ↑"));
                current.setSpan(new android.text.style.RelativeSizeSpan(1.35f),current.length()-1,current.length(),android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                label=current;
            }
            menu.getMenu().add(0,i,i,label);
        }
        menu.setOnMenuItemClickListener(item->{
            String next=values[item.getItemId()];
            descending=sort.equals(next)&&!descending;
            sort=next;
            pendingViewState=new Bundle();
            if(loading||sort.equals("time"))load();
            else if(sort.equals("reading"))load(false);
            else sortCached();
            return true;
        });
        menu.show();
    }

    private void shareSelection(){shareItems(selection());}
    private void shareItems(List<LibraryStore.Entry> items){
        if(items.isEmpty())return;
        for(LibraryStore.Entry item:items)if(item.format.equals("images")){message("图片文件夹请先导出为 PDF 或 ZIP 后分享");return;}
        final Intent[] ready=new Intent[1];
        perform(()->{
            CancellationSignal signal=new CancellationSignal();scanSignal=signal;
            if(cancelled.get())signal.cancel();
            ready[0]=FileSharing.prepare(activity,items,signal);
            return "";
        },()->{
            if(cancelled.get()||ready[0]==null)return;
            try{activity.startActivity(Intent.createChooser(ready[0],"分享文件"));}
            catch(ActivityNotFoundException error){message("没有支持分享此文件的应用。");}
            catch(SecurityException error){message("文件读取权限已失效，请重新选择原保存目录授权后重试。");}
        });
    }
    private void beginMove(){
        movingItems=selection();if(movingItems.isEmpty())return;
        moveOrigin=collection;moveViewport=viewportState();moving=true;batchMode=false;
        batchActions.setVisibility(View.GONE);selectionTitle.setVisibility(View.GONE);moveBar.setVisibility(View.VISIBLE);Ui.sheet(sheet);
        // In the default library only the menu changes. Keep the live grid and
        // its decoded covers instead of replacing them with loading placeholders.
        collection="";if(moveOrigin.isEmpty())counts();else load(false);
    }
    private void cancelMove(){
        if(busy||loading)return;
        boolean sameCollection=collection.equals(moveOrigin);
        moving=false;movingItems=null;collection=moveOrigin;batchMode=true;
        filter=query.getText().toString()+"|"+favorites.isChecked()+"|"+collection;
        pendingViewState=moveViewport;moveViewport=null;
        batchActions.setVisibility(View.VISIBLE);selectionTitle.setVisibility(View.VISIBLE);moveBar.setVisibility(View.GONE);Ui.sheet(sheet);
        if(sameCollection){restoreViewport(pendingViewState);pendingViewState=null;counts();}else load(false);
    }
    private void commitMove(){List<LibraryStore.Entry> items=movingItems;if(items==null)return;String target=collection;perform(()->"已移动 "+library.moveToCollection(items,target)+" 本漫画",()->{moving=false;movingItems=null;moveViewport=null;selected.clear();list.clearChoices();list.setChoiceMode(ListView.CHOICE_MODE_NONE);sheet.setVisibility(View.GONE);});}
    private void checkAllUpdates(){
        if(batchUpdateControl!=null){Ui.notice(activity,"正在检查章节更新");return;}
        JmApi.Control control=new JmApi.Control();
        batchUpdateControl=control;
        Ui.notice(activity,"开始检查章节更新");
        Store.Settings options=new Store.Settings(store.settings.json());
        String cookie=store.cookie;
        updateWorker.execute(()->{
            Map<LibraryStore.Entry,ChapterUpdates.Result> changed=new LinkedHashMap<>();
            List<String> failures=new ArrayList<>();
            try{
                library.sync(store.snapshot());
                Map<String,LibraryStore.Entry> books=new LinkedHashMap<>();
                for(LibraryStore.Entry book:library.list("",false)){
                    control.check();
                    if(book.id.matches("[0-9]{1,10}")&&!(book.chapterCount==1&&book.history.single()))
                        books.put(book.id,book); // newest first: append future updates to the earliest saved copy
                }
                if(!books.isEmpty()){
                    ChapterUpdates.Session session=chapterUpdateSession.open(options,cookie,control);
                    ExecutorService pool=Executors.newFixedThreadPool(Math.min(4,books.size()));
                    try{
                        ChapterUpdates.LegacyRecords records=new ChapterUpdates.LegacyRecords();
                        CompletionService<List<ChapterRules.Chapter>> completed=new ExecutorCompletionService<>(pool);
                        Map<Future<List<ChapterRules.Chapter>>,LibraryStore.Entry> active=new HashMap<>();
                        Map<LibraryStore.Entry,ChapterUpdates.Result> updates=new HashMap<>();
                        Map<LibraryStore.Entry,String> errors=new HashMap<>();
                        for(LibraryStore.Entry book:books.values()){
                            control.check();
                            active.put(completed.submit(()->{control.check();return session.get(book.id);}),book);
                        }
                        while(!active.isEmpty()){
                            control.check();
                            Future<List<ChapterRules.Chapter>> request=completed.take();
                            LibraryStore.Entry item=active.remove(request);
                            try{
                                List<ChapterRules.Chapter> catalog=request.get();
                                control.check();
                                if(catalog.size()<2)continue;
                                ChapterUpdates.Result result=ChapterUpdates.compare(activity,item.id,catalog,records);
                                if(!result.fresh.isEmpty())updates.put(item,result);
                            }catch(Exception error){
                                control.check();
                                Throwable cause=error instanceof ExecutionException?error.getCause():error;
                                errors.put(item,"JM"+item.id+"："+Core.error(cause,cookie));
                            }
                        }
                        for(LibraryStore.Entry book:books.values()){
                            if(updates.containsKey(book))changed.put(book,updates.get(book));
                            if(errors.containsKey(book))failures.add(errors.get(book));
                        }
                    }finally{pool.shutdownNow();WorkerDrain.await(pool);}
                }
            }catch(Exception error){
                if(control.stop.isEmpty())failures.add("检查更新失败："+Core.error(error,cookie));
            }finally{control.cancel("检查结束");}
            main.post(()->{
                if(batchUpdateControl!=control)return;
                batchUpdateControl=null;
                if(visible())showChapterUpdateResults(changed,failures,options);
            });
        });
    }
    private void showChapterUpdateResults(Map<LibraryStore.Entry,ChapterUpdates.Result> changed,List<String> failures,Store.Settings options){
        String summary=failures.isEmpty()?"检查完成":"检查完成，"+failures.size()+" 项失败";
        Ui.notice(activity,summary);
        if(changed.isEmpty()&&failures.isEmpty())return;
        StringBuilder text=new StringBuilder();
        if(!changed.isEmpty()){
            text.append("发现新章节，是否下载并追加到原漫画？");
            for(Map.Entry<LibraryStore.Entry,ChapterUpdates.Result> row:changed.entrySet())
                text.append("\n").append(title(row.getKey())).append(" · ").append(row.getValue().fresh.size()).append(" 章");
        }
        if(failures.isEmpty()){
            Ui.confirm(activity,text.toString(),()->queueChapterUpdates(changed,options));
            return;
        }
        if(text.length()>0)text.append("\n\n");
        text.append(summary).append("\n").append(String.join("\n\n",failures));
        AlertDialog.Builder dialog=Ui.alert(activity).setTitle("漫画章节更新").setMessage(text);
        if(changed.isEmpty())dialog.setPositiveButton("确定",null);
        else dialog.setNegativeButton("暂不下载",null).setPositiveButton("下载新章节",(d,w)->queueChapterUpdates(changed,options));
        dialog.show();
    }
    private void queueChapterUpdates(Map<LibraryStore.Entry,ChapterUpdates.Result> changed,Store.Settings options){
        List<String> failures=new ArrayList<>();
        int queued=0;
        for(Map.Entry<LibraryStore.Entry,ChapterUpdates.Result> row:changed.entrySet()){
            String id=row.getKey().id;
            ChapterUpdates.Result result=row.getValue();
            try{store.addChapterUpdate(row.getKey(),result.catalog,result.fresh,options);queued++;}
            catch(Exception error){failures.add("JM"+id+"："+error.getMessage());}
        }
        if(queued>0){
            try{
                if(!store.running)activity.startForegroundService(new Intent(activity,DownloadService.class).setAction(DownloadService.SELECTED));
                Ui.notice(activity,"新章节已加入下载队列");
            }catch(RuntimeException error){failures.add("请到下载页继续已入队的任务："+error.getMessage());}
        }
        if(!failures.isEmpty())message(String.join("\n",failures));
    }
    private void details(LibraryStore.Entry entry){
        Ui.alert(activity).setTitle(title(entry)).setItems(new String[]{"开始阅读","分享文件",entry.favorite?"取消收藏":"加入收藏","打开保存目录","应用内查看目录","导出漫画","删除章节","检查更新"},(d,index)->{
            if(index==7){checkUpdates(entry);return;}
            if(index==6){deleteChapters(entry);return;}
            if(index==0){read(entry);return;}
            if(index==1&&entry.format.equals("images")){message("图片文件夹请先导出为 ZIP 或 PDF 后分享。");return;}
            if(index==5){new ExportScreen(activity,store,Collections.singletonList(entry),this::load).show();return;}
            if(index==1)shareItems(Collections.singletonList(entry));
            else if(index==2)perform(()->{library.favorite(entry);return "已更新收藏";},null);
            else if(index==3)new SavedDirectory(activity,entry.tree,entry.label).openExternal();
            else new SavedDirectory(activity,entry.tree,entry.label).show();
        }).setNegativeButton("关闭",null).show();
    }
    private void checkUpdates(LibraryStore.Entry entry){
        if(!entry.id.matches("[0-9]{1,10}")){message("这条漫画记录没有有效的 JM 编号，无法检查更新。");return;}
        Store.Settings options=new Store.Settings(store.settings.json());String cookie=store.cookie;
        final ChapterUpdates.Result[] result=new ChapterUpdates.Result[1];
        perform(()->{
            JmApi.Control control=new JmApi.Control();updateControl=control;
            try{
                if(cancelled.get())throw new OperationCanceledException();
                List<ChapterRules.Chapter> catalog=chapterUpdateSession.open(options,cookie,control).get(entry.id);
                if(cancelled.get())throw new OperationCanceledException();
                library.sync(store.snapshot());result[0]=ChapterUpdates.compare(activity,entry.id,catalog);
                return "章节目录检查完成";
            }finally{updateControl=null;control.cancel("检查结束");}
        },()->{
            if(cancelled.get()||result[0]==null)return;
            ChapterUpdates.Result update=result[0];
            if(update.initialized){message("缺少原下载章节记录，已记录当前目录作为检查起点；以后可检查新增章节。");return;}
            if(update.fresh.isEmpty()){message("检查完成，暂无新章节。");return;}
            StringBuilder text=new StringBuilder("发现 "+update.fresh.size()+" 个新章节。\n");
            for(int i=0;i<Math.min(20,update.fresh.size());i++){ChapterRules.Chapter c=update.fresh.get(i);text.append("\n第 ").append(c.number).append(" 章 · ").append(c.title);}
            if(update.fresh.size()>20)text.append("\n……另 ").append(update.fresh.size()-20).append(" 章");
            text.append("\n\n是否下载并追加到原漫画？\n保存目录：").append(entry.label).append("\n格式：").append(entry.format.toUpperCase(Locale.ROOT));
            Ui.alert(activity).setTitle("漫画章节更新").setMessage(text)
                .setNegativeButton("暂不下载",null).setPositiveButton("下载新章节",(d,w)->{
                    try{
                        store.addChapterUpdate(entry,update.catalog,update.fresh,options);
                        report="新章节已加入正常下载队列";
                        if(!store.running)activity.startForegroundService(new Intent(activity,DownloadService.class).setAction(DownloadService.SELECTED));
                    }catch(Exception error){message("无法开始下载："+error.getMessage()+"\n已入队的任务可在下载页继续。");}
                }).show();
        });
    }
    private void deleteChapters(LibraryStore.Entry entry){
        final ChapterDeletion.Plan[] result=new ChapterDeletion.Plan[1];
        perform(()->{result[0]=ChapterDeletion.inspect(activity,entry,cancelled::get,text->main.post(()->{if(visible())status.setText(text);}));return "请选择要删除的章节";},()->{
            ChapterDeletion.Plan plan=result[0];if(plan==null)return;
            if(plan.counts.size()<=1){message("本书仅识别到一个章节。PDF 或平铺 ZIP 没有可分辨的分章信息；删除整本请使用“删除文件”。");return;}
            List<Integer> chapters=new ArrayList<>(plan.counts.keySet());String[] labels=new String[chapters.size()];Set<Integer> removed=new HashSet<>();
            for(int i=0;i<labels.length;i++)labels[i]="第 "+chapters.get(i)+" 章 · "+plan.counts.get(chapters.get(i))+" 页";
            AlertDialog picker=Ui.alert(activity).setTitle("删除章节（至少保留一章）")
                .setMultiChoiceItems(labels,new boolean[labels.length],(d,index,checked)->{if(checked)removed.add(chapters.get(index));else removed.remove(chapters.get(index));})
                .setNegativeButton("取消",null).setPositiveButton("删除所选章节",null).create();
            picker.setOnShowListener(d->picker.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
                if(removed.isEmpty()||removed.size()==chapters.size()){message("请选择要删除的章节，并至少保留一章。");return;}
                int pages=0;StringBuilder names=new StringBuilder();for(int c:chapters)if(removed.contains(c)){pages+=plan.counts.get(c);names.append("第 ").append(c).append(" 章、");}
                Ui.alert(activity).setTitle("确认删除章节").setMessage("将永久删除 "+removed.size()+" 章，共 "+pages+" 页。\n"+names+"\n\n删除页的书签会移除。先校验保留章节再替换漫画，文件名会更新，需要临时可用空间；不进入回收站。")
                    .setNegativeButton("取消",null).setPositiveButton("删除章节",(confirm,which)->{
                        if(busy||loading){message("漫画库正在刷新，请稍后再次确认。");return;}
                        picker.dismiss();Set<Integer> selection=new HashSet<>(removed);
                        perform(()->ChapterDeletion.delete(activity,store,entry,plan,selection,cancelled::get,text->main.post(()->{if(visible())status.setText(text);})),()->{if(report.contains("清理未完成"))message(report);});
                    }).show();
            }));picker.show();
        });
    }
}
