"""Main page composition; queue operations remain owned by App and Engine."""
import tkinter as tk
from tkinter import ttk
import ui_messages as messagebox
from display_view import DisplayView
from ui_common import *
from core import VERSION
from download_display import percent,format_speed,format_size,failure_text


class DownloadList(DisplayView):
    def __init__(self,parent,app,**kwargs):
        self.app=app
        super().__init__(parent,kind='download',**kwargs)
        self.canvas.configure(bg='white')
        self.tile_font.configure(size=11)
        self.title_font=tkfont.Font(self,family='Microsoft YaHei UI',size=13,weight='bold')
        self.line_height=self.tile_font.metrics('linespace')
        self.title_height=self.title_font.metrics('linespace')
        self.press_job=None;self.pressed=None;self.held=False
        self.bind('<ButtonPress-1>',self.press)
        self.bind('<ButtonRelease-1>',self.release)
        self.bind('<B1-Motion>',self.motion)
        self.bind('<MouseWheel>',self.cancel_press,add='+')
        self.bind('<Button-3>',self.context)

    def _resize(self,event=None):
        position=self.item_position()
        self.columns=1
        self.cell_width=max(1,self.canvas.winfo_width())
        self.cell_height=max(110,self.title_height+3*self.line_height+28)
        self._extent();self.move_to_index(position);self._schedule()

    def _paint(self):
        self.paint_timer=None
        if self.mode!='tiles':return
        self._extent();self.canvas.delete('all');keys=self.get_children();chosen=set(self.selection())
        self.selection_effects.begin(self.app.selecting)
        tasks={t.key:t for t in self.app.engine.tasks};width=self.canvas.winfo_width();pictures={}
        for key in self.visible_keys():
            task=tasks.get(key)
            if not task:continue
            y=keys.index(key)*self.cell_height;data=self.item(key)
            if self.app.selecting and key in chosen:
                rounded(self.canvas,0,y+3,width-4,self.cell_height-6,10,fill='#f0f0f3',outline='')
            if y:self.canvas.create_line(0,y,width-4,y,fill=LINE)
            if data['image']:
                from PIL import ImageTk,Image
                name=data['image'][0];picture=getattr(self,'row_images',{}).get(name)
                if picture is None:
                    source=tk.PhotoImage(master=self)
                    self.tk.call(str(source),'copy',name)
                    picture=ImageTk.PhotoImage(ImageTk.getimage(source).resize((66,88),Image.Resampling.LANCZOS),master=self)
                pictures[name]=picture
                self.canvas.create_image(34,y+self.cell_height/2,image=picture)
            left,edge=80,width-(40 if self.app.selecting else 10)
            space=max(1,edge-left)
            failure=failure_text(task.status,task.error,task.phase)
            reason=self._lines(failure.removeprefix('失败原因：'),space,2) if failure else ''
            lines=3 if '\n' in reason else 2
            top=y+(self.cell_height-self.title_height-lines*self.line_height-18)//2
            title=self._lines(task.title or 'JM'+task.album_id,space,1,self.title_font)
            self.canvas.create_text(left,top,text=title,anchor='nw',font=self.title_font,fill=INK)
            active=task.status in ('running','resetting')
            finished=task.status=='done'
            status=str(data['values'][2])
            color='#b42336' if failure else BLUE if active else '#545e70'
            state_y=top+self.title_height+3
            self.canvas.create_text(left,state_y,text=status,anchor='nw',fill=color,font=self.tile_font)
            amount=percent(task.done,task.total,task.status)
            label='100%' if finished else f'{min(99,round(amount))}%' if task.total else ''
            self.canvas.create_text(edge,state_y,text=label,anchor='ne',fill=INK,font=self.tile_font)
            if task.total or task.done:
                count=f'{task.done}/{task.total or "?"} 张'
                start=left+self.tile_font.measure(status)+10
                room=edge-start-self.tile_font.measure(label)-6
                if room>12:self.canvas.create_text(start,state_y,text=self._lines(count,room,1),anchor='nw',fill=MUTED,font=self.tile_font)
            bar_y=state_y+self.line_height+5
            rounded(self.canvas,left,bar_y,space,5,2,fill='#e4e8ee',outline='')
            if amount:
                rounded(self.canvas,left,bar_y,max(1,space*amount/100),5,2,fill=BLUE if active else '#969ead',outline='')
            detail_y=bar_y+10
            if failure:
                self.canvas.create_text(left,detail_y,text=reason,anchor='nw',fill='#b42336',font=self.tile_font)
            else:
                speed=format_speed(task.speed) if active else ''
                room=space-self.tile_font.measure(speed)-8
                detail=format_size(task.result_bytes or task.image_bytes) if finished else format_size(task.image_bytes)
                if not finished:
                    estimate=format_size(task.image_bytes*task.total/task.done) if task.done and task.total else '—'
                    if self.tile_font.measure(detail+' / '+estimate)<=room:detail+=' / '+estimate
                self.canvas.create_text(left,detail_y,text=self._lines(detail,room,1),anchor='nw',fill=MUTED,font=self.tile_font)
                if speed:self.canvas.create_text(edge,detail_y,text=speed,anchor='ne',fill=MUTED,font=self.tile_font)
            if self.app.selecting:self.selection_effects.draw(self.canvas,key,width-30,y+self.cell_height/2-10,key in chosen)
        self.row_images=pictures
        if self.selection_effects.end() and self.paint_timer is None:self.paint_timer=self.after(16,self._paint)

    def cancel_press(self,event=None):
        if self.press_job:self.after_cancel(self.press_job)
        self.press_job=None

    def press(self,event):
        self.cancel_press();self.pressed=(self.identify_at(event.x,event.y),event.x,event.y);self.held=False
        if self.pressed[0]:self.press_job=self.after(500,self.long_press)
        return 'break'

    def motion(self,event):
        if self.pressed and (abs(event.x-self.pressed[1])+abs(event.y-self.pressed[2])>12):self.cancel_press();self.pressed=None

    def long_press(self):
        self.press_job=None;self.held=True
        if self.app.selecting:self.selection_add(self.pressed[0])
        else:self.selection_set(self.pressed[0])
        self.app.selecting=True
        show_selection(self.app)

    def release(self,event):
        self.cancel_press()
        if not self.pressed or self.held:return 'break'
        key=self.pressed[0];self.pressed=None
        if not key or key!=self.identify_at(event.x,event.y):return 'break'
        if self.app.selecting:self.selection_toggle(key);show_selection(self.app);return 'break'
        self.selection_set(key);task=self.app.selected_task()
        if task.status in ('running','resetting'):self.app.engine.pause_one(key)
        elif task.status=='failed':self.app.retry()
        elif task.status=='done':self.app.open_selected()
        elif task.status in ('paused','cancelled'):self.app.retry()
        return 'break'

    def context(self,event):
        key=self.identify_at(event.x,event.y)
        if key:task_menu(self.app,key,event.x_root,event.y_root)


def build(app):
    install_styles(app.root)
    app.selecting=False;app.previous_states={};app.library_visible=False
    height=min(940,app.root.winfo_screenheight()-100);app.root.minsize(480,640);app.root.geometry(f'{int(height*.735)}x{height}')
    outer=app.main_page=ttk.Frame(app.root,padding=12,style='Page.TFrame');outer.pack(fill='both',expand=True)
    header=ttk.Frame(outer,style='Page.TFrame');header.pack(fill='x',pady=(0,10))
    brand=ttk.Frame(header,style='Page.TFrame');brand.pack(side='left');ttk.Label(brand,text='JM Batch',font=('Segoe UI',26,'bold'),style='Page.TLabel').pack(anchor='w');ttk.Label(brand,text=f'ver {VERSION}',foreground=MUTED,style='Page.TLabel').pack(anchor='w')
    app.settings_button=square_button(ttk.Button(header,text='⚙',style='SmallIcon.TButton',command=app.settings_dialog),font=CONTROL_FONT,content_font=SMALL_ICON_FONT)
    app.settings_button.pack(side='right')
    app.update_button=ttk.Button(header);app.cleanup_button=ttk.Button(header)
    app.output_var=tk.StringVar(value=app.engine.settings.output);app.format_var=tk.StringVar(value=app.engine.settings.format)
    app.range_start=tk.StringVar();app.range_end=tk.StringVar()
    app.pages=ttk.Frame(outer);app.pages.pack(fill='both',expand=True)
    app.pages.bind('<Configure>',lambda e:align_page_exchange(app))
    app.root.bind('<Configure>',lambda e:align_page_exchange(app) if e.widget==app.root else None,add='+')
    app.page_offset=52
    app.download_panel=Panel(app.pages,padding=16,connected_top=True);body=app.download_panel.body
    app.summary=tk.StringVar();app.speed_text=tk.StringVar()
    heading=ttk.Frame(body);heading.pack(fill='x',pady=(0,10))
    ttk.Label(heading,text='下载',font=('Microsoft YaHei UI',18,'bold')).pack(side='left')
    app.total_speed_label=ttk.Label(heading,textvariable=app.speed_text,foreground=INK,font=('Microsoft YaHei UI',11,'bold'))
    app.total_speed_label.pack(side='right',padx=(10,0))
    bar=app.download_toolbar=ttk.Frame(body);bar.pack(fill='x')
    app.start_button=ttk.Button(bar,text='开始全部',style='Accent.TButton',command=lambda:app.pause() if app.engine.running else app.start());app.start_button.pack(side='left')
    icon_button(bar,'trash','清除下载记录',lambda:clear_history(app)).pack(side='left',padx=10)
    app.pause_button=ttk.Button(bar);app.cancel_button=ttk.Button(bar)
    tk.Frame(body,bg=LINE,height=1).pack(fill='x',pady=(12,0))
    holder=ttk.Frame(body);holder.pack(fill='both',expand=True)
    columns=('id','title','status','progress','size','format','resets');app.tree=DownloadList(holder,app,columns=columns,show='tree headings',selectmode='none')
    from download_covers import DownloadCovers
    app.download_covers=DownloadCovers(app.tree,app.home)
    scroll=ttk.Scrollbar(holder,command=app.tree.yview)
    def scrolled(first,last):
        scroll.set(first,last)
        if float(first)>0 or float(last)<1:scroll.pack(side='right',fill='y')
        else:scroll.pack_forget()
    fab_size=max(52,control_height(holder,('Segoe UI',18)))
    app.tree.configure(yscrollcommand=scrolled);app.tree.pack(fill='both',expand=True);app.tree.set_mode('tiles')
    fab=app.add_button=tk.Canvas(holder,width=fab_size,height=fab_size,bg='white',highlightthickness=0,takefocus=True,cursor='hand2')
    fab.create_oval(1,1,fab_size-1,fab_size-1,fill='#50596b',outline='')
    mid=fab_size/2
    fab.create_line(mid-10,mid,mid+10,mid,fill='white',width=2)
    fab.create_line(mid,mid-10,mid,mid+10,fill='white',width=2)
    # The button floats over the viewport. Only the end of the scrollable content has clearance.
    position_add_button(app)
    for event in ('<Button-1>','<Return>','<space>'):fab.bind(event,lambda e:add_dialog(app))
    fab.bind('<MouseWheel>',app.tree._wheel)
    app.task_sheet=Panel(app.download_panel,padding=20,height=160);app.selection_count=tk.StringVar();ttk.Label(app.task_sheet.body,textvariable=app.selection_count,anchor='center',font=('Microsoft YaHei UI',12,'bold')).pack(fill='x')
    actions(app.task_sheet.body,'删除任务','返回',lambda:remove_selected(app),lambda:exit_selection(app))
    # Keep existing diagnostic widgets as a model, accessed from the task menu.
    hidden=ttk.Frame(app.root);app.input=tk.Text(hidden);app.details=app._text_panel(hidden,4);app.logs=app._text_panel(hidden,4);app.progress_text=tk.StringVar();app.progressbar=ttk.Progressbar(hidden)
    app.root.bind('<Escape>',lambda e:back(app))
    from library_ui import LibraryWindow
    app.library_window=LibraryWindow(app,app.pages)
    app.page_exchange=None;app.page_animation=None
    app.seam_canvas=tk.Canvas(app.pages,highlightthickness=0,bg='white',cursor='hand2',takefocus=True)
    def toggle(event):
        if app.page_exchange is None:set_front_page(app,not app.library_visible)
        return 'break'
    for event in ('<ButtonRelease-1>','<Return>','<space>'):app.seam_canvas.bind(event,toggle)
    bind_page_switch(app,app.download_panel,False)
    bind_page_switch(app,app.library_window.window,True)
    app.root.after_idle(lambda:layout_live_pages(app))


def back(app):
    if getattr(app,'settings_page',None) is not None:app.close_settings()
    elif getattr(app,'page_exchange',None) is None:
        if app.library_visible:hide_library(app)
        else:exit_selection(app)
    return 'break'


def add_dialog(app):
    window,body=modal(app.root,width=540)
    body.configure(padding=(22,34,22,10))
    entry=Input(body,multiline=True);entry.pack(fill='x',pady=(10,8));placeholder(entry,'请输入数字编号，多个编号请用空格隔开')
    row=ttk.Frame(body);row.pack(fill='x',pady=(18,18))
    for label,value in [('pdf','pdf'),('zip','zip'),('文件夹','images')]:ttk.Radiobutton(row,text=label,value=value,variable=app.format_var).pack(side='left',expand=True)
    def accept():
        if app._add(entry.get('1.0','end')):window.destroy();app.engine.running=True;app.engine.tick();app.render()
    actions(body,'添加','返回',accept,window.destroy)


def position_add_button(app):
    if app.selecting:
        app.add_button.place_forget()
        app.tree.bottom_inset=int(app.task_sheet.cget('height'))+4
    else:
        app.add_button.place(relx=1,rely=1,x=-14,y=-4,anchor='se')
        app.tree.bottom_inset=int(app.add_button.cget('height'))+14


def show_selection(app):
    app.selection_count.set(f'已选中{len(app.tree.selection())}项')
    if not app.task_sheet.winfo_ismapped():
        position_add_button(app)
        slide_sheet(app.task_sheet,bottom=lambda:app.download_panel.content_height)
    app.tree._schedule()


def exit_selection(app):
    app.selecting=False;app.tree.selection_remove(app.tree.selection());app.task_sheet.place_forget()
    position_add_button(app)
    app.tree._schedule()


def reset_page(app,library):
    """Clear navigation state without changing tasks, files or sorting."""
    if library:
        app.library_window.reset_page()
    else:
        app.tree.cancel_press();app.tree.pressed=None;app.tree.held=False
        exit_selection(app);app.tree.focus('');app.tree.yview_moveto(0)


def remove_selected(app,keys=None):
    keys=set(app.tree.selection() if keys is None else keys)
    if any(t.key in keys and t.status in ('running','resetting','cancelling','cancel_failed') for t in app.engine.tasks):messagebox.showinfo('请先暂停','等待选中的任务停止后再删除记录。',parent=app.root);return
    def remove():
        app.engine.library.sync(app.engine.tasks);app.engine.tasks[:]=[t for t in app.engine.tasks if t.key not in keys];app.engine.save();exit_selection(app);app.render()
    if keys:confirm(app.root,'是否删除任务记录',remove)


def clear_history(app):
    keys=[t.key for t in app.engine.tasks if t.status in ('done','cancelled')]
    remove_selected(app,keys)


def task_menu(app,key,x,y):
    app.tree.selection_set(key);menu=tk.Menu(app.root,tearoff=False,bg='white',fg=INK)
    def information():
        app.update_details();window,body=modal(app.root,580);ttk.Label(body,text=app.details.get('1.0','end'),wraplength=530).pack();ttk.Button(body,text='返回',command=window.destroy).pack(pady=12)
    for label,action in [('任务信息',information),('重试',app.retry),('阅读',app.open_selected),('打开保存目录',app.open_output),('选择任务',lambda:(setattr(app,'selecting',True),show_selection(app)))]:menu.add_command(label=label,command=action)
    menu.tk_popup(x,y)


def refresh(app):
    app.start_button.configure(state='normal',text='Ⅱ  暂停全部' if app.engine.running else '▶  开始全部')
    for task in app.engine.tasks:
        old=app.previous_states.get(task.key);app.previous_states[task.key]=task.status
        if old and old!='done' and task.status=='done':notice(app.root,'下载完成');refresh_preview(app)
    if app.selecting:show_selection(app)
    app.tree._schedule()


def refresh_preview(app):
    # Refresh data without replacing either persistent page or its viewport.
    view=getattr(app,'library_window',None)
    if view is not None:view.refresh()
    if getattr(app,'page_exchange',None) is None:app.root.after_idle(lambda:paint_live_seam(app))


def native_page_alpha(widget,alpha):
    """Apply opacity to the actual Windows child window and all of its controls."""
    import ctypes
    from ctypes import wintypes
    alpha=round(max(0,min(1,alpha))*255)
    if getattr(widget,'_page_alpha',255)==alpha:return
    user=ctypes.WinDLL('user32',use_last_error=True)
    user.GetWindowLongW.argtypes=[wintypes.HWND,ctypes.c_int];user.GetWindowLongW.restype=ctypes.c_long
    user.SetWindowLongW.argtypes=[wintypes.HWND,ctypes.c_int,ctypes.c_long];user.SetWindowLongW.restype=ctypes.c_long
    user.SetLayeredWindowAttributes.argtypes=[wintypes.HWND,wintypes.COLORREF,wintypes.BYTE,wintypes.DWORD]
    hwnd=widget.winfo_id()
    if not hasattr(widget,'_page_style'):widget._page_style=user.GetWindowLongW(hwnd,-20)
    user.SetWindowLongW(hwnd,-20,widget._page_style|0x80000)
    if not user.SetLayeredWindowAttributes(hwnd,0,alpha,2):raise ctypes.WinError(ctypes.get_last_error())
    if alpha==255:user.SetWindowLongW(hwnd,-20,widget._page_style)
    widget._page_alpha=alpha


def page_tab_height(app,height):
    return min(max(50,control_height(app.pages,('Microsoft YaHei UI',16))),height//2)


def layout_live_pages(app):
    if not hasattr(app,'library_window'):return
    width,height=app.pages.winfo_width(),app.pages.winfo_height()
    if width<2 or height<2:return
    app.page_offset=page_tab_height(app,height)
    app.page_size=(width,height)
    for page,surface in ((app.download_panel,app.download_panel),(app.library_window.window,app.library_window.surface)):
        page.place(x=0,width=width,height=height+28,relwidth=0,relheight=0)
        surface.content_height=height-app.page_offset
        surface.itemconfigure(surface.item,height=max(1,surface.content_height-2*surface.padding))
    app.library_window.page_content_height=height-app.page_offset
    if app.selecting:app.task_sheet.place_configure(y=app.download_panel.content_height-1)
    # Clip the persistent child pages at the common viewport, including its lower corners.
    import ctypes
    from ctypes import wintypes
    gdi=ctypes.windll.gdi32;user=ctypes.windll.user32
    gdi.CreateRoundRectRgn.restype=ctypes.c_void_p;gdi.DeleteObject.argtypes=[ctypes.c_void_p]
    user.SetWindowRgn.argtypes=[wintypes.HWND,ctypes.c_void_p,wintypes.BOOL]
    if not getattr(app.add_button,'rounded',False):
        # Match the hit region to the circle, leaving the list visible at its corners.
        gdi.CreateEllipticRgn.restype=ctypes.c_void_p
        side=int(app.add_button.cget('height'))
        circle=gdi.CreateEllipticRgn(0,0,side+1,side+1)
        if user.SetWindowRgn(app.add_button.winfo_id(),circle,True):app.add_button.rounded=True
        else:gdi.DeleteObject(circle)
    region=gdi.CreateRoundRectRgn(0,0,width+1,height+1,36,36)
    if not user.SetWindowRgn(app.pages.winfo_id(),region,True):gdi.DeleteObject(region)
    settle_live_pages(app)


def settle_live_pages(app):
    front=app.library_window.window if app.library_visible else app.download_panel
    rear=app.download_panel if app.library_visible else app.library_window.window
    for page,y in ((rear,0),(front,app.page_offset)):
        native_page_alpha(page,1);page.place_configure(y=y)
    front.lift();app.root.after_idle(lambda:paint_live_seam(app))


def paint_live_seam(app):
    """Expose one page switch, keeping the covered toolbar out of the hit area."""
    if not hasattr(app,'seam_canvas') or app.page_exchange is not None:return
    if getattr(app,'settings_page',None) is not None:return
    tab=app.seam_canvas
    width=app.pages.winfo_width()
    if width<30:return
    middle=app.page_offset//2
    tab.delete('all')
    # Continue the card outline around the white switch without a bottom rule.
    tab.create_line(0,app.page_offset,0,18,fill=LINE)
    tab.create_arc(0,0,36,36,start=90,extent=90,style='arc',outline=LINE)
    tab.create_line(18,0,width-18,0,fill=LINE)
    tab.create_arc(width-37,0,width-1,36,start=0,extent=90,style='arc',outline=LINE)
    tab.create_line(width-1,18,width-1,app.page_offset,fill=LINE)
    color='#57647a'
    def line(*points):
        tab.create_line(*points,fill=color,width=2,joinstyle='round',capstyle='round')
    if app.library_visible:
        line(27,middle-8,27,middle+2)
        line(22,middle-2,27,middle+3,32,middle-2)
        line(19,middle+3,19,middle+7,35,middle+7,35,middle+3)
    else:
        for x in (19,24,29):line(x,middle-7,x,middle+7)
        line(32,middle-6,36,middle+6)
    tab.create_text(47,middle,text='下载' if app.library_visible else '漫画库',anchor='w',font=('Microsoft YaHei UI',12,'bold'),fill=color)
    line(width-34,middle-3,width-28,middle+3,width-22,middle-3)
    tab.place(x=0,y=0,relwidth=1,height=app.page_offset)
    tk.Misc.lift(tab)


def show_library(app,animate=True):set_front_page(app,True,animate)


def hide_library(app,back=True,animate=True):
    if getattr(app,'page_exchange',None) is not None:return
    if back and getattr(app,'page_exchange',None) is None and app.library_window.back():return
    set_front_page(app,False,animate)


def set_front_page(app,library,animate=True):
    if getattr(app,'page_exchange',None) is not None:return
    if app.library_visible==library:return
    source=app.library_visible;app.library_visible=library
    if not animate:reset_page(app,source);settle_live_pages(app);return
    import time
    from types import SimpleNamespace
    outgoing=app.library_window.window if source else app.download_panel
    incoming=app.download_panel if source else app.library_window.window
    app.seam_canvas.place_forget()
    app.root.focus_set()
    state=app.page_exchange=SimpleNamespace(source_library=source,outgoing=outgoing,incoming=incoming,progress=0.,direction=1,last_frame=time.monotonic(),incoming_on_top=False)
    def ease(t):return t*t*(3-2*t)
    def frame():
        if app.page_exchange is not state:return
        now=time.monotonic();state.progress=max(0,min(1,state.progress+state.direction*(now-state.last_frame)/0.99));state.last_frame=now
        top=state.progress>=1/3
        if top!=state.incoming_on_top:
            state.incoming_on_top=top;(incoming if top else outgoing).lift()
        if not top:
            t=ease(state.progress/(1/3));incoming.place_configure(y=round(-28*t));native_page_alpha(incoming,1);outgoing.place_configure(y=app.page_offset);native_page_alpha(outgoing,1-t)
        else:
            t=ease((state.progress-1/3)/(2/3));incoming.place_configure(y=round(-28+(app.page_offset+28)*t));native_page_alpha(incoming,1);outgoing.place_configure(y=round(app.page_offset*(1-t)));native_page_alpha(outgoing,t)
        if state.direction>0 and state.progress>=1 or state.direction<0 and state.progress<=0:finish_page_exchange(app)
        else:app.page_animation=app.root.after(16,frame)
    frame()


def finish_page_exchange(app):
    job=getattr(app,'page_animation',None)
    if job:app.root.after_cancel(job)
    app.page_animation=None;state=getattr(app,'page_exchange',None);app.page_exchange=None
    if state is not None:
        app.library_visible=state.source_library if state.direction<0 else not state.source_library
        if app.library_visible!=state.source_library:reset_page(app,state.source_library)
    if hasattr(app,'library_window'):settle_live_pages(app)


def align_page_exchange(app):
    if not hasattr(app,'library_window'):return
    size=(app.pages.winfo_width(),app.pages.winfo_height())
    offset=page_tab_height(app,size[1])
    if size!=getattr(app,'page_size',None) or offset!=app.page_offset:
        finish_page_exchange(app);layout_live_pages(app)


def bind_page_switch(app,panel,to_library):
    tag=f'PageSwitch:{panel}';pressed=None
    def handle(event):
        nonlocal pressed
        moving=getattr(app,'page_exchange',None) is not None
        if moving:pressed=None;return 'break'
        if not moving and app.library_visible==to_library:return
        if event.type==tk.EventType.ButtonPress:pressed=(event.x_root,event.y_root)
        elif event.type==tk.EventType.Motion:
            if pressed and abs(event.x_root-pressed[0])+abs(event.y_root-pressed[1])>12:pressed=None
        elif event.type==tk.EventType.ButtonRelease:
            clicked=pressed is not None;pressed=None
            if clicked:set_front_page(app,to_library)
        return 'break'
    for event in ('<ButtonPress>','<Double-ButtonPress-1>','<ButtonRelease>','<Motion>','<MouseWheel>','<KeyPress>','<KeyRelease>'):app.root.bind_class(tag,event,handle)
    def bind(widget):
        widget.bindtags((tag,)+widget.bindtags())
        for child in widget.winfo_children():bind(child)
    bind(panel)
