"""Concept C001: fixed contents rail and one continuous settings document."""
import tkinter as tk
import time
import queue
import threading
from pathlib import Path
from tkinter import font as tkfont
from tkinter import ttk
import ui_messages as messagebox
from ui_common import *
from core import Settings
from storage_usage import managed_paths, measure
from ui_storage import StorageDetails


def _section_step(limit, count):
    # Leave room for one wheel step per link even on tall windows.
    return min(48, limit // max(1, count - 1))


def _section_positions(tops, limit):
    """Keep a wheel step for each following section, sharing shorter ranges."""
    last = len(tops) - 1
    step = _section_step(limit, len(tops))
    return [min(top - tops[0], limit - (last - i) * step)
            for i, top in enumerate(tops)]


def storage_meter(body, app):
    heading = ttk.Frame(body)
    heading.pack(fill='x', pady=(10, 2))
    ttk.Label(heading, text='JMBatch 占用（含漫画）').pack(side='left')
    detail = ttk.Label(body, foreground=MUTED, justify='left')
    detail.pack(fill='x')
    detail.bind('<Configure>', lambda event: detail.configure(wraplength=max(80, event.width)))
    bar = ttk.Progressbar(body, maximum=100, mode='determinate')
    bar.pack(fill='x', pady=(4, 6))
    active = None
    timer = None

    def stop():
        nonlocal timer
        if active is not None:
            active.set()
        if timer is not None:
            body.after_cancel(timer)
            timer = None

    def refresh(details=None):
        nonlocal active, timer
        stop()
        active = cancelled = threading.Event()
        result = queue.SimpleQueue()
        output = app.output_var.get().strip()
        if details is None:
            detail.configure(text='正在统计存储占用…')
            bar.configure(value=0)

        def work():
            try:
                books = {} if details is not None else None
                paths, partial = managed_paths(app.engine, output, cancelled, books)
                result.put(measure(output, paths, cancelled, partial, books))
            except InterruptedError:
                return
            except (OSError, ValueError):
                result.put(None)

        def poll():
            nonlocal timer
            timer = None
            try:
                usage = result.get_nowait()
            except queue.Empty:
                timer = body.after(100, poll)
            else:
                detail.configure(text=usage.describe() if usage else '暂时无法读取存储占用')
                bar.configure(value=usage.percent if usage else 0)
                if details is not None and details.winfo_exists():
                    details.display(usage)

        threading.Thread(target=work, name='jm-storage-usage', daemon=True).start()
        timer = body.after(100, poll)

        def leave():
            if active is cancelled and timer is not None:
                refresh()
        return leave

    ttk.Button(heading, text='刷新', command=refresh).pack(side='right')
    body.bind('<Destroy>', lambda event: stop() if event.widget is body else None, add='+')
    return refresh


def slide(app, entering, finished, previous=None, page=None):
    """Move the two live pages together, with the same path in reverse on return."""
    if getattr(app,'settings_transition',None) is not None:return
    previous=previous or app.main_page
    page=page or app.settings_page
    state=app.settings_transition=object()
    tag=getattr(app,'settings_input_tag',None)
    if tag is None:
        tag=app.settings_input_tag=f'SettingsSlide:{app.root}'
        def block(event):
            if getattr(app,'settings_transition',None) is not None:return 'break'
        for event in ('<ButtonPress>','<Double-ButtonPress-1>','<ButtonRelease>','<Motion>','<MouseWheel>','<KeyPress>','<KeyRelease>'):
            app.root.bind_class(tag,event,block)
    def bind(widget):
        if tag not in widget.bindtags():widget.bindtags((tag,)+widget.bindtags())
        for child in widget.winfo_children():bind(child)
    bind(previous);bind(page)
    app.root.focus_set()
    if previous is app.main_page:previous.pack_forget()
    previous.place(relx=0 if entering else -1,y=0,relwidth=1,relheight=1)
    page.place(relx=1 if entering else 0,y=0,relwidth=1,relheight=1);page.lift()
    app.root.update_idletasks()
    # Tk child HWNDs otherwise reuse stale pixels while their parents slide.
    import ctypes
    from ctypes import wintypes
    redraw=ctypes.windll.user32.RedrawWindow
    redraw.argtypes=[wintypes.HWND,ctypes.c_void_p,ctypes.c_void_p,wintypes.UINT]
    started=time.monotonic()
    def frame():
        if getattr(app,'settings_transition',None) is not state:return
        t=min(1,(time.monotonic()-started)/.3);eased=t*t*(3-2*t)
        progress=eased if entering else 1-eased
        previous.place_configure(relx=-progress);page.place_configure(relx=1-progress)
        app.root.update_idletasks()
        redraw(app.root.winfo_id(),None,None,0x185)  # invalidate, erase, all children, update now
        app.root.update_idletasks()
        if t<1:app.settings_animation=app.root.after(16,frame)
        else:
            app.settings_transition=None;app.settings_animation=None
            if entering:
                previous.place_forget()
                page.place_configure(relx=0)
                if previous is app.main_page:
                    from ui_main import reset_page
                    reset_page(app,app.library_visible)
            elif previous is app.main_page:
                previous.place_forget()
                previous.pack(fill='both',expand=True)
            else:
                previous.place_configure(relx=0)
            finished()
    frame()


def show(app):
    if getattr(app,'settings_page',None) is not None or getattr(app,'page_exchange',None) is not None or getattr(app,'settings_transition',None) is not None:return
    page=app.settings_page=tk.Frame(app.root,bg='white')
    nav=tk.Frame(page,bg='#edf0f5',width=166);nav.pack(side='left',fill='y');nav.pack_propagate(False)
    back=square_button(ttk.Button(nav,text='←',style='SmallIcon.TButton',command=lambda:save(True)),content_font=SMALL_ICON_FONT);back.pack(anchor='w',padx=16,pady=(16,0))
    tk.Label(nav,text='设置',bg='#edf0f5',fg=INK,font=('Microsoft YaHei UI',20,'bold'),anchor='w').pack(fill='x',padx=16,pady=(16,18))
    page.bind('<Configure>',lambda e:nav.configure(width=max(100,min(166,e.width//4))) if e.widget is page else None)
    holder=ttk.Frame(page,style='Card.TFrame');holder.pack(fill='both',expand=True)
    canvas=tk.Canvas(holder,bg='white',highlightthickness=0,yscrollincrement=1);canvas.pack(fill='both',expand=True)
    body=ttk.Frame(canvas,padding=(16,14,16,24),style='Card.TFrame');item=canvas.create_window(0,0,anchor='nw',window=body)
    canvas.bind('<Configure>',lambda e:canvas.itemconfigure(item,width=e.width));body.bind('<Configure>',lambda e:canvas.configure(scrollregion=canvas.bbox('all')))
    anchors=[];links=[];fields={};initializing=[True]
    all_chapters=tk.BooleanVar(value=app.engine.settings.download_all_chapters);mode=tk.StringVar(value=app.engine.settings.reading_mode or 'scroll');chapter=tk.IntVar(value=app.engine.settings.chapter_view_mode);changed=[False]
    def save(close=False):
        if initializing[0] or getattr(app,'settings_transition',None) is not None:return
        try:
            options=dict(app.engine.settings.__dict__);options.update({key:int(value.get()) for key,value in fields.items()});options.update(output=app.output_var.get(),download_all_chapters=all_chapters.get(),chapter_view_mode=chapter.get())
            if changed[0]:options['reading_mode']=mode.get()
            app.engine.settings=Settings(**options).validate();app.engine.save()
            if close:
                def returned():
                    app.root.unbind('<MouseWheel>',wheel_binding)
                    app.settings_page=None;app.close_settings=None
                    page.destroy();app.settings_button.focus_set()
                slide(app,False,returned)
        except (ValueError,OSError) as error:
            if close:messagebox.showerror('设置未保存',str(error),parent=app.root)
    active = None

    def scroll_limit():
        return max(0, body.winfo_height() - canvas.winfo_height())

    def positions():
        return _section_positions([row.winfo_y() for row in anchors], scroll_limit())

    def highlight(index):
        nonlocal active
        if active == index:
            return
        active = index
        for i, link in enumerate(links):
            link.configure(fg=EMPHASIS if i == index else INK,
                           bg='#d1d5df' if i == index else '#edf0f5')

    def jump(index):
        highlight(index)
        canvas.yview_moveto(positions()[index] / max(1, body.winfo_height()))

    def scroll(first, last):
        if not links:
            return
        top = max(0, canvas.canvasy(0))
        stops = positions()
        # A fully visible page has no scroll event to distinguish link clicks.
        if active is not None and top == stops[active]:
            return
        highlight(max((i for i, y in enumerate(stops) if 0 < y <= top), default=0))
    canvas.configure(yscrollcommand=scroll)
    def wheel(e):
        widget=e.widget
        while widget is not None:
            if widget is page:
                step = max(1, _section_step(scroll_limit(), len(anchors)))
                canvas.yview_scroll(-int(e.delta/120)*step, 'units')
                return 'break'
            widget=widget.master
    wheel_binding=app.root.bind('<MouseWheel>',wheel,add='+')
    def section(title,inline=False):
        if anchors:tk.Frame(body,bg=LINE,height=1).pack(fill='x',pady=(14,8))
        row=ttk.Frame(body);row.pack(fill='x',pady=(6,8));anchor=ttk.Label(row,text=title,font=('Microsoft YaHei UI',18,'bold'));anchor.pack(side='left');anchors.append(row)
        label=tk.Label(nav,text=title,bg='#edf0f5',fg=INK,padx=16,pady=12,anchor='w',font=('Microsoft YaHei UI',12),cursor='hand2')
        label.pack(fill='x',padx=10,pady=2)
        label.bind('<Button-1>',lambda e, index=len(links):jump(index))
        links.append(label)
        return row
    def number(key,label):
        row=ttk.Frame(body);row.pack(fill='x',pady=5);ttk.Label(row,text=label,width=16).pack(side='left');value=tk.StringVar(value=str(getattr(app.engine.settings,key)));field=Input(row,textvariable=value,width=110);field.pack(side='right',fill='x',expand=True,padx=(12,0));field.editor.bind('<FocusOut>',lambda e:save());fields[key]=value
    section('下载');number('timeout','任务超时时间');number('concurrent_tasks','同时下载任务数');number('download_limit_kbps','下载限速')
    row=ttk.Frame(body);row.pack(fill='x',pady=8);ttk.Label(row,text='默认下载全部章节').pack(side='left');ttk.Checkbutton(row,variable=all_chapters,command=save).pack(side='left',padx=12)
    row=ttk.Frame(body);row.pack(fill='x',pady=8);ttk.Label(row,text='保存目录').pack(side='left');path=Input(row,multiline=True,width=80);path.editor.configure(state='disabled',wrap='char',fg=MUTED);path.pack(side='left',fill='x',expand=True,padx=8)
    def refresh_path(*_):
        value=app.output_var.get().strip()
        display=str(Path(value).expanduser().absolute()) if value else ''
        path.editor.configure(state='normal');path.editor.delete('1.0','end');path.editor.insert('1.0',display);path.editor.configure(state='disabled');path.schedule_fit()
    def open_current_directory():
        value=app.output_var.get().strip()
        if not value:
            messagebox.showinfo('请选择保存目录','请先选择下载保存目录。',parent=app.root)
            return
        app._open(Path(value).expanduser().absolute())
    directories=ttk.Frame(body);directories.pack(fill='x',pady=4)
    ttk.Button(directories,text='选择目录',command=lambda:(app.choose_dir(),save())).pack(side='left',padx=(0,8))
    ttk.Button(directories,text='打开当前保存目录',command=open_current_directory).pack(side='left')
    from cleanup_ui import show_cleanup
    refresh_usage=storage_meter(body,app)
    def open_details():
        if app.settings_transition is not None:return
        close_settings=app.close_settings
        def returned():
            details.destroy()
            app.close_settings=close_settings
            details_button.focus_set()
        def close_details():
            if app.settings_transition is not None:return
            if details.handle_back():return
            details.leave()
            slide(app,False,returned,page,details)
        details=StorageDetails(app,close_details,refresh_usage)
        app.close_settings=close_details
        details.refresh()
        slide(app,True,details.back.focus_set,page,details)
    storage_actions=ttk.Frame(body);storage_actions.pack(fill='x',pady=4)
    ttk.Button(storage_actions,text='清除缓存',command=lambda:show_cleanup(app,refresh_usage)).pack(side='left',padx=(0,8))
    details_button=ttk.Button(storage_actions,text='详情',command=open_details)
    details_button.pack(side='left')
    from ocr_settings import add_settings
    add_settings(body, app.home)
    def directory_changed(*_):
        refresh_path()
        refresh_usage()
    path_trace=app.output_var.trace_add('write',directory_changed)
    page.bind('<Destroy>',lambda e:app.output_var.trace_remove('write',path_trace) if e.widget is page else None,add='+')
    directory_changed()
    section('阅读');ttk.Label(body,text='阅读模式').pack(anchor='w');row=ttk.Frame(body);row.pack(fill='x',pady=(8,12))
    def reading():changed[0]=True;save()
    for label,value in [('左右翻页','paged'),('上下翻页','vertical'),('上下滚动','scroll')]:ttk.Radiobutton(row,text=label,value=value,variable=mode,command=reading).pack(side='left',expand=True,anchor='w')
    ttk.Label(body,text='多章节观看模式').pack(anchor='w');row=ttk.Frame(body);row.pack(fill='x',pady=(10,4))
    for label,value in [('多章节合一',1),('分章节观看',2)]:ttk.Radiobutton(row,text=label,value=value,variable=chapter,command=save).pack(side='left',padx=(0,24))
    row=section('更新');update_button=ttk.Button(row,text='检查更新');update_button.pack(side='left',padx=(16,8));app.updates.bind_settings_button(update_button);ttk.Button(row,text='更新日志',command=app.updates.show_notes).pack(side='left')
    section('软件说明');description=ttk.Label(body,text='本软件主要为作者自用，维护与开发均由 AI 进行',wraplength=425);description.pack(anchor='w');body.bind('<Configure>',lambda e:description.configure(wraplength=max(120,e.width-32)),add='+');ttk.Label(body,text='详情请见：').pack(anchor='w');repo=ttk.Label(body,text='github.com/norskhelo/jmbatch',foreground=EMPHASIS,cursor='hand2');repo.pack(anchor='w');repo.bind('<Button-1>',lambda e:__import__('webbrowser').open('https://github.com/norskhelo/jmbatch'))
    initializing[0]=False;app.close_settings=lambda:save(True)
    slide(app,True,back.focus_set);page.after_idle(lambda:scroll(*canvas.yview()))
