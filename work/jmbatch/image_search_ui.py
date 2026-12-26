"""The single image button opens a mode chooser inside the existing Add dialog."""
from __future__ import annotations

import queue
import threading
import time
import tkinter as tk
from pathlib import Path
from tkinter import filedialog, ttk
from tkinter.font import Font

from display_view import MarqueeTitle
from image_matches import album_id
from image_search import Cancelled, Failure, Search
from ocr_numbers import additions, existing_ids
from ui_common import BG, CONTROL_FONT, EMPHASIS, INK, SECONDARY_TEXT, actions, rounded

SMALL = ('Microsoft YaHei UI', 10)


def _heading(page, title, tag='', total=0):
    row = ttk.Frame(page)
    row.pack(fill='x', pady=(0, 8))
    ttk.Label(row, text=title, font=('Microsoft YaHei UI', 16, 'bold')).pack(side='left')
    if total > 1:
        count = tk.StringVar(row, f'已选 0/{total} 本')
        font = Font(root=row, font=SMALL)
        w, h = font.measure(count.get()) + 22, font.metrics('linespace') + 7
        badge = tk.Canvas(row, width=w, height=h, bg='white', highlightthickness=0)
        badge.pack(side='right', padx=(9, 0))
        rounded(badge, 0, 0, w, h, h/2, fill='#eff3f8', outline='')
        label = ttk.Label(badge, textvariable=count, font=SMALL, foreground=EMPHASIS, background='#eff3f8')
        badge.create_window(w/2, h/2, window=label)
    if tag:
        ttk.Label(row, text=tag, foreground=SECONDARY_TEXT, font=SMALL).pack(side='right')
    return count if total > 1 else None


def choose_mode(owner):
    if owner.mode_menu is not None:
        owner.mode_menu.close()
        return
    owner.mode_menu = ModeMenu(owner)
    owner.mode_menu.show()


class ModeMenu(tk.Toplevel):
    """A light, two-item popup without the Windows menu frame or checkmark gutter."""
    def __init__(self, owner):
        super().__init__(owner.window, bg='#e4e5e9', borderwidth=0)
        self.withdraw()
        self.overrideredirect(True)
        self.transient(owner.window)
        self.owner = owner
        self.previous = owner.window.focus_get()
        self.items = []
        self.active = None
        body = tk.Frame(self, bg='white')
        body.pack(padx=1, pady=1, fill='both', expand=True)
        for text, action in (('识别图片编号', owner.pick), ('以图搜本', lambda: pick(owner))):
            item = tk.Button(body, text=text, font=CONTROL_FONT, padx=16, pady=1,
                             bg='white', fg=INK, activebackground=BG, activeforeground=INK,
                             relief='flat', borderwidth=0, highlightthickness=0, takefocus=False,
                             command=lambda fn=action: self.select(fn))
            item.pack(fill='x')
            item.bind('<Enter>', lambda e: self.highlight(e.widget))
            self.items.append(item)
        self.bind('<Escape>', self.close)
        self.bind('<ButtonPress>', self.outside)
        self.bind('<FocusOut>', self.close)
        self.bind('<Down>', lambda e: self.step(1))
        self.bind('<Up>', lambda e: self.step(-1))
        self.bind('<Tab>', lambda e: self.step(1))
        self.bind('<Return>', self.accept)
        self.bind('<space>', self.accept)
        self.protocol('WM_DELETE_WINDOW', self.close)

    def show(self):
        icon = self.owner.image_button
        self.update_idletasks()
        width, height = self.winfo_reqwidth(), self.winfo_reqheight()
        width += (icon.winfo_width() - width) % 2
        x = icon.winfo_rootx() + (icon.winfo_width() - width) // 2
        y = icon.winfo_rooty() - height - 4
        self.geometry(f'{width}x{height}+{x}+{y}')
        self.deiconify()
        self.lift()
        self.grab_set()
        self.focus_set()

    def highlight(self, item):
        self.active = item
        for row in self.items:
            row.configure(bg=BG if row is item else 'white')

    def step(self, direction):
        index = self.items.index(self.active) + direction if self.active else (0 if direction > 0 else -1)
        self.highlight(self.items[index % len(self.items)])
        return 'break'

    def accept(self, event):
        if self.active:
            self.active.invoke()
        return 'break'

    def outside(self, event):
        if not (0 <= event.x_root - self.winfo_rootx() < self.winfo_width() and
                0 <= event.y_root - self.winfo_rooty() < self.winfo_height()):
            return self.close()

    def close(self, event=None):
        if self.owner.mode_menu is not self:
            return 'break'
        self.owner.mode_menu = None
        self.destroy()
        self.owner.window.grab_set()
        if event is None or event.type != tk.EventType.FocusOut:
            (self.previous or self.owner.image_button).focus_set()
        return 'break'

    def select(self, action):
        self.close()
        action()


def pick(owner):
    path = filedialog.askopenfilename(parent=owner.window, title='以图搜本 · 选择图片',
                                      filetypes=[('图片', '*.jpg *.jpeg *.png *.webp *.bmp *.gif *.tif *.tiff')])
    if path:
        from image_region import RegionPicker
        RegionPicker(owner, [Path(path)], lambda images: start(owner, images[0]), search=True)


def _work(job, path, events):
    try:
        result = job.run(path, lambda text: events.put(('status', text)))
    except Cancelled:
        return
    except Failure as error:
        events.put(('error', str(error)))
    except Exception:
        events.put(('error', '无法完成搜图，请裁剪图片或稍后再试'))
    else:
        events.put(('result', result))


def start(owner, path):
    page = owner._new_page()
    _heading(page, '以图搜本')
    status = ttk.Label(page, text='正在读取图片…', foreground=EMPHASIS)
    status.pack(fill='x', pady=8)
    bar = ttk.Progressbar(page, mode='indeterminate')
    bar.pack(fill='x')
    bar.start(14)
    ttk.Button(page, text='取消', command=owner._return).pack(pady=(18, 0))
    events = queue.SimpleQueue()
    job = owner.client = Search(owner.app.home)

    def poll():
        owner.timer = None
        while True:
            try:
                kind, data = events.get_nowait()
            except queue.Empty:
                owner.timer = owner.window.after(70, poll)
                return
            if kind == 'status':
                status.configure(text=data)
            else:
                owner.client = None
                if kind == 'error':
                    _empty(owner, '搜图未完成', data)
                else:
                    review(owner, data)
                return

    threading.Thread(target=_work, args=(job, path, events), daemon=True, name='jm-image-search').start()
    poll()


def _text(page, value, height):
    # A selectable read-only title, including the part beyond the visible lines.
    box = tk.Text(page, font=CONTROL_FONT, width=1, height=height, bg=BG, fg=INK, padx=9, pady=7,
                  borderwidth=0, highlightthickness=0, wrap='char', relief='flat', takefocus=True)
    box.insert('1.0', value)
    box.configure(state='disabled')
    box.pack(fill='x', pady=(7, 0))
    return box


def _empty(owner, title, detail, source='', cached=False):
    page = owner._new_page()
    _heading(page, title, '本地缓存' if cached else '')
    ttk.Label(page, text=detail, foreground=EMPHASIS, justify='left',
              wraplength=owner.window.winfo_width()-52).pack(fill='x', pady=(4, 0))
    if source:
        _text(page, source, 3)
    actions(page, '重新选图', '返回', lambda: pick(owner), owner._return)


def _titles(owner, page):
    """Only the title moves. One timer, cancelled by the Add dialog on page exit."""
    face = Font(root=page, font=CONTROL_FONT)
    views = []

    def animate():
        owner.timer = None
        moving = [v for v in views if v.overflow]
        if moving:
            now = time.monotonic()
            for view in moving:
                view.animate(now)
            owner.timer = owner.window.after(33, animate)

    def add(row, name, check):
        slot = ttk.Frame(row, height=face.metrics('linespace'), width=1)
        slot.pack(side='left', fill='x', expand=True, padx=(10, 8))
        view = MarqueeTitle(slot)
        views.append(view)
        view.configure(cursor='' if check.instate(['disabled']) else 'hand2')
        view.place(x=0, y=0, relwidth=1, relheight=1)
        slot.bind('<ButtonPress-1>', lambda e: check.invoke())

        def resized(event):
            view.show(name or '暂无标题', event.width, face, 'white')
            view.start_x = 1
            view.animate(time.monotonic())
            if view.overflow and owner.timer is None:
                animate()

        slot.bind('<Configure>', resized)

    return add


def review(owner, result):
    note = result.warning or ('搜图服务只返回了部分结果' if result.partial else '')
    if result.source == 'pixiv':
        detail = f'图片相似度 {result.score:.2f}%\n此结果是插图，无法导入 JM 编号。'
        if note:
            detail += '\n' + note
        _empty(owner, 'Pixiv 插图', detail, result.illustration, result.cached)
        return
    books = {}
    for book in result.matches:
        if book.chapters > 0 and album_id(book.code):
            books.setdefault(book.code, book)
    if not books:
        if result.titles:
            source = f'{result.source_name}  ·  图片相似度 {result.score:.2f}%'
            detail = (note or '标题反查没有找到可核对的 JM 作品。') + '\n' + source
            _empty(owner, '反查未完成' if note else '未找到可靠匹配', detail, result.titles[0], result.cached)
        else:
            detail = note or '请换一张清晰的封面或内页，也可以返回手动输入编号。'
            _empty(owner, '查询未完成' if note else '未找到可靠匹配', detail, cached=result.cached)
        return
    page = owner._new_page()
    existing = existing_ids(owner.entry.get('1.0', 'end-1c'))
    selected = {code: tk.BooleanVar(page, False) for code in books}
    available = [code for code in books if code not in existing]
    counter = _heading(page, '搜索结果', '本地缓存' if result.cached else '', len(available))
    source = (f'标题反查  ·  {result.source_name} 图片相似度 {result.score:.2f}%' if result.titles else
              '图片匹配  ·  请选择要导入的作品')
    ttk.Label(page, text=source, foreground=EMPHASIS, font=SMALL).pack(anchor='w', pady=(0, 6))
    if note:
        ttk.Label(page, text=note, foreground=EMPHASIS, font=SMALL, wraplength=390).pack(anchor='w')
    add_title = _titles(owner, page)

    def refresh():
        count = sum(selected[code].get() for code in available)
        if counter is not None:
            counter.set(f'已选 {count}/{len(available)} 本')
        accept.configure(state='normal' if count else 'disabled',
                         style='Accent.TButton' if count else 'SearchIdle.TButton')

    def set_all(value):
        for code in available:
            selected[code].set(value)
        refresh()

    def apply():
        # Keep the result order regardless of which checkbox was clicked first.
        codes = [code for code in available if selected[code].get()]
        owner.selected = additions(codes, existing_ids(owner.entry.get('1.0', 'end-1c')))
        if owner.selected:
            owner._apply()

    for book in books.values():
        item = ttk.Frame(page, padding=(0, 8, 0, 0))
        item.pack(fill='x')
        row = ttk.Frame(item, padding=(0, 0, 0, 5))
        row.pack(fill='x')
        check = ttk.Checkbutton(row, text='JM' + book.code, variable=selected[book.code], command=refresh)
        check.pack(side='left')
        def toggle(event, box=check):
            box.invoke()
        item.bind('<Button-1>', toggle)
        row.bind('<Button-1>', toggle)
        tags = [f'{book.chapters} 章'] if book.chapters > 1 else []
        if book.code in existing:
            check.state(['disabled'])
            tags.append('已在输入框')
        elif not result.titles:
            tags.append(f'{book.score:.2f}%')
        if tags:
            badge = ttk.Label(row, text='  ·  '.join(tags), font=SMALL, foreground=EMPHASIS)
            badge.pack(side='right')
            badge.bind('<Button-1>', toggle)
        add_title(row, book.title, check)
        if book.chapters > 1:
            text = (f'原图在第 {book.chapter} 章（JM{book.chapter_id}）' if book.chapter else
                    '仅匹配到标题，原图章节未知' if result.titles else '原图章节未知')
            if book.chapter > 1:
                text += '，按首章编号导入'
            hint = ttk.Label(item, text=text, font=SMALL, wraplength=owner.window.winfo_width()-80,
                             foreground=SECONDARY_TEXT)
            hint.pack(fill='x', padx=(24, 0))
            hint.bind('<Button-1>', toggle)
    if counter is not None:
        buttons = ttk.Frame(page)
        buttons.pack(fill='x', pady=(18, 0))
        ttk.Button(buttons, text='全选', command=lambda: set_all(True)).pack(side='left')
        ttk.Button(buttons, text='清空', command=lambda: set_all(False)).pack(side='left', padx=8)
        ttk.Button(buttons, text='返回', command=owner._return).pack(side='right')
        accept = ttk.Button(buttons, text='导入编号', command=apply)
        accept.pack(side='right', padx=8)
    else:
        buttons = actions(page, '导入编号', '返回', apply, owner._return)
        accept = buttons.winfo_children()[0]
    ttk.Style(page).map('SearchIdle.TButton', foreground=[('disabled', '#999999')])
    refresh()
