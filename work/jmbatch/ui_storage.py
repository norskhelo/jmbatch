"""Storage overview, visible cover rows and library-backed bulk actions."""
import queue
import time
import tkinter as tk
from collections import OrderedDict
from tkinter import font as tkfont, ttk

from PIL import ImageTk

from cover_cache import CoverCache
from covers import CoverWorker, fit_cover
from display_view import MarqueeTitle
from download_display import format_size
from ui_common import (BG, INK, LINE, MUTED, EMPHASIS, SMALL_ICON_FONT, Panel, square_button,
                       icon_button, rounded, slide_sheet, notice)
from ui_selection import SelectionEffects


class StorageDetails(tk.Frame):
    def __init__(self, app, close, measure):
        super().__init__(app.root, bg=BG, padx=16, pady=14)
        self.app, self.measure = app, measure
        self.library = app.library_window
        self.selecting = False
        self.selected = {}
        self.descending = True
        self.usage = None
        header = ttk.Frame(self, style='Page.TFrame')
        header.pack(fill='x', pady=(0, 12))
        self.back = square_button(ttk.Button(header, text='←', style='SmallIcon.TButton', command=close),
                                  content_font=SMALL_ICON_FONT)
        self.back.pack(side='left')
        ttk.Label(header, text='空间详情', font=('Microsoft YaHei UI', 18, 'bold'),
                  style='Page.TLabel').place(relx=.5, rely=.5, anchor='center')

        panel = Panel(self, padding=16, height=146)
        panel.pack(fill='x')
        body = panel.body
        body.bind('<Configure>', lambda e: panel.configure(height=body.winfo_reqheight()+32)
                  if e.widget is body else None)
        amounts = ttk.Frame(body)
        amounts.pack(fill='x')
        self.used = ttk.Label(amounts, text='—', font=('Microsoft YaHei UI', 22, 'bold'))
        self.used.pack(side='left')
        self.capacity = ttk.Label(amounts, foreground=EMPHASIS)
        self.capacity.pack(side='left', padx=8, anchor='s', pady=4)
        self.refresh_button = icon_button(amounts, 'refresh', '刷新', command=self.refresh, icon_ratio=.42)
        self.refresh_button.pack(side='right')
        self.count = ttk.Label(body, foreground=EMPHASIS, font=('Microsoft YaHei UI', 11))
        self.count.pack(anchor='w', pady=(3, 9))
        self.bar = tk.Canvas(body, height=9, bg='white', highlightthickness=0)
        self.bar.pack(fill='x')
        self.bar.bind('<Configure>', self.draw_bar)
        footer = ttk.Frame(body)
        footer.pack(fill='x', pady=(9, 0))
        self.clear = icon_button(footer, 'trash', '清除缓存', command=self.cleanup, icon_ratio=.42)
        self.clear.pack(side='right')
        self.note = ttk.Label(footer, foreground=EMPHASIS, justify='left', font=('Microsoft YaHei UI', 10))
        self.note.pack(side='left', fill='x', expand=True, padx=(0, 8))
        self.note.bind('<Configure>', lambda e: self.note.configure(wraplength=max(80, e.width)))
        self.note.bind('<<StorageChanged>>', lambda e: panel.configure(height=body.winfo_reqheight()+32))

        card = Panel(self, padding=12)
        card.pack(fill='both', expand=True, pady=(12, 0))
        controls = ttk.Frame(card.body)
        controls.pack(fill='x', pady=(0, 10))
        self.total = ttk.Label(controls, text='漫画占用', foreground=EMPHASIS)
        self.total.pack(side='left')
        self.order = ttk.Button(controls, text='从大到小 ↓', command=self.sort)
        self.order.pack(side='right')
        tk.Frame(card.body, bg=LINE, height=1).pack(fill='x')
        self.message = ttk.Label(card.body, text='正在统计存储占用…', foreground=MUTED)
        self.rows = BookRows(card.body, self)
        self.rows.pack(fill='both', expand=True)
        self.sheet = Panel(self, padding=17, height=120)
        self.summary = ttk.Label(self.sheet.body, anchor='center', font=('Microsoft YaHei UI', 12, 'bold'))
        self.summary.pack(fill='x', pady=(0, 12))
        buttons = ttk.Frame(self.sheet.body)
        buttons.pack(anchor='center')
        buttons.columnconfigure((0, 1), weight=1, uniform='storage')
        self.delete = ttk.Button(buttons, text='删除', command=self.request_delete)
        self.delete.grid(row=0, column=0, padx=5, sticky='ew')
        ttk.Button(buttons, text='取消', command=self.cancel).grid(row=0, column=1, padx=5, sticky='ew')
        for key, amount, unit in [('Up', -1, 'units'), ('Down', 1, 'units'),
                                  ('Prior', -1, 'pages'), ('Next', 1, 'pages')]:
            self.back.bind('<'+key+'>', lambda e, n=amount, u=unit: self.rows.scroll('scroll', n, u))

    def draw_bar(self, event=None):
        bar = self.bar
        bar.delete('all')
        width = bar.winfo_width()
        rounded(bar, 0, 0, width, 9, 4, fill='#e7e8ec', outline='')
        if self.usage and self.usage.percent > 0:
            rounded(bar, 0, 0, max(3, width*self.usage.percent/100), 9, 4, fill='#5d626a', outline='')

    def cleanup(self):
        from cleanup_ui import show_cleanup
        if not self.selecting:
            show_cleanup(self.app, self.refresh)

    def refresh(self):
        if self.selecting:
            return
        self.refresh_button.configure(text='  统计中', state='disabled')
        self.order.configure(state='disabled')
        if self.usage is None:
            self.message.pack(before=self.rows, pady=28)
        self.leave = self.measure(self)

    def display(self, usage):
        self.refresh_button.configure(text='  刷新', state='normal')
        self.usage = usage
        has_books = bool(usage and usage.books)
        self.order.configure(state='normal' if has_books else 'disabled')
        self.draw_bar()
        self.message.pack_forget()
        if not has_books:
            self.message.configure(text='暂时无法读取存储占用' if not usage else
                                   '暂无可统计的漫画' if usage.partial else '暂无漫画')
            self.message.pack(before=self.rows, pady=28)
        if usage:
            self.used.configure(text=format_size(usage.on_volume) if usage.capacity else '—')
            self.capacity.configure(text='/  ' + format_size(usage.capacity) if usage.capacity else '')
            self.count.configure(text=f'共 {len(usage.books)} 本漫画  ·  下载缓存 {format_size(usage.cache_bytes)}')
            self.total.configure(text=('已统计 ' if usage.partial else '漫画占用 ') + format_size(usage.book_bytes))
            line = f'保存盘剩余 {format_size(usage.available)}' if usage.available >= 0 else ''
            self.note.configure(text='\n'.join(filter(None, [line, usage.notes()])))
        else:
            self.used.configure(text='—')
            self.total.configure(text='漫画占用')
            for label in (self.count, self.capacity, self.note):
                label.configure(text='')
        self.note.event_generate('<<StorageChanged>>', when='tail')
        self.rows.set_books(self.ordered())

    def ordered(self):
        if not self.usage:
            return []
        if self.descending:
            return self.usage.books
        return sorted(self.usage.books, key=lambda book: (book.size < 0, book.size))

    def sort(self):
        self.descending = not self.descending
        self.order.configure(text='从大到小 ↓' if self.descending else '从小到大 ↑')
        self.rows.books = self.ordered()
        self.rows.scroll('moveto', 0)

    def handle_back(self):
        if self.selecting and self.library.busy:
            return True
        if self.selecting:
            self.cancel()
            return True
        return False

    def choose(self, book, start=False):
        if self.library.busy or self.order.instate(['disabled']) or (not start and not self.selecting):
            return
        if not book.library_key or book.size < 0:
            notice(self, '请先将漫画扫描入库' if not book.library_key else '请先恢复文件访问权限')
            return
        if not self.selecting:
            self.selecting = True
            self.refresh_button.configure(state='disabled')
            self.clear.configure(state='disabled')
            slide_sheet(self.sheet)
        if not start and book.library_key in self.selected:
            del self.selected[book.library_key]
        else:
            self.selected[book.library_key] = book
        size = sum(item.size for item in self.selected.values())
        self.summary.configure(text=f'已选中 {len(self.selected)} 本，共 {format_size(size)}')
        self.delete.configure(state='normal' if self.selected else 'disabled')
        self.rows.draw()
        if start:
            self.rows.reveal(book)

    def cancel(self):
        if self.library.busy:
            return
        self.selected.clear()
        self.selecting = False
        self.sheet.place_forget()
        self.refresh_button.configure(state='normal')
        self.clear.configure(state='normal')
        self.rows.draw()

    def request_delete(self):
        from ui_library import delete_selection
        if self.library.busy or not self.selected:
            return
        def finished(text):
            self.cancel()
            self.refresh()
            if text:
                notice(self, text)
        delete_selection(self.library, list(self.selected), owner=self, on_deleted=finished)


class BookRows(ttk.Frame):
    """Draw only visible rows and load thumbnails off the Tk thread."""
    def __init__(self, parent, page):
        super().__init__(parent)
        self.page, self.books = page, []
        self.title = tkfont.Font(self, family='Microsoft YaHei UI', size=13, weight='bold')
        self.meta = tkfont.Font(self, family='Microsoft YaHei UI', size=10)
        self.titles = {}
        self.marquee_timer = None
        self.height = 96
        self.canvas = tk.Canvas(self, bg='white', highlightthickness=0, yscrollincrement=1)
        self.canvas.pack(fill='both', expand=True)
        self.scrollbar = tk.Canvas(self, bg='white', highlightthickness=0, width=6)
        self.canvas.configure(yscrollcommand=self.thumb)
        self.scrollbar.bind('<ButtonPress-1>', self.drag)
        self.scrollbar.bind('<B1-Motion>', self.drag)
        self.canvas.bind('<Configure>', self.draw)
        self.canvas.bind('<Map>', self.draw)
        self.canvas.bind('<ButtonPress-1>', self.press)
        self.canvas.bind('<ButtonRelease-1>', self.release)
        self.canvas.bind('<B1-Motion>', self.motion)
        self.canvas.bind('<Button-3>', lambda e: self.start(self.at(e)))
        for sequence in ('<Leave>', '<FocusOut>'):
            self.canvas.bind(sequence, self.cancel_press)
        for widget in (self.canvas, self.scrollbar):
            widget.bind('<MouseWheel>', lambda e: self.scroll('scroll', -int(e.delta/120), 'units'))
        self.effects = SelectionEffects()
        self.pressed = self.timer = self.animation = None
        self.worker = CoverWorker(CoverCache(page.app.engine.home).load)
        self.pending, self.images = set(), OrderedDict()
        self.generation = 0
        self.poll_timer = self.after(70, self.poll)
        self.bind('<Destroy>', self.dispose)

    def dispose(self, event):
        if event.widget is self:
            self.worker.close()
            for timer in (self.timer, self.animation, self.poll_timer, self.marquee_timer):
                if timer is not None:
                    self.after_cancel(timer)

    def set_books(self, books):
        self.cancel_press()
        self.generation += 1
        self.worker.clear()
        self.images.clear()
        self.pending.clear()
        self.books = books
        self.total = sum(max(0, book.size) for book in books)
        self.draw()

    def poll(self):
        changed = False
        while True:
            try:
                ticket, key, cover = self.worker.results.get_nowait()
            except queue.Empty:
                break
            if ticket != self.generation:
                continue
            self.pending.discard(key)
            self.images[key] = ImageTk.PhotoImage(fit_cover(cover, (54, 72)), master=self) if cover else None
            if len(self.images) > 64:
                self.images.popitem(last=False)
            changed = True
        if changed:
            self.draw()
        self.poll_timer = self.after(75, self.poll)

    def thumb(self, first, last):
        bar = self.scrollbar
        height = self.canvas.winfo_height()
        bar.delete('all')
        if float(first) <= 0 and float(last) >= 1:
            bar.place_forget()
            return
        bar.place(relx=1, anchor='ne', width=5, relheight=1)
        h = max(22, int((float(last)-float(first))*height))
        y = min(height-h, int(float(first)*height))
        rounded(bar, 1, y, 4, h, 2, fill='#e2e3e6', outline='')

    def drag(self, event):
        first, last = self.canvas.yview()
        self.scroll('moveto', event.y/max(1, self.scrollbar.winfo_height())-(last-first)/2)

    def at(self, event):
        i = int(self.canvas.canvasy(event.y)//self.height)
        return self.books[i] if 0 <= i < len(self.books) else None

    def press(self, event):
        self.cancel_press()
        book = self.at(event)
        if book:
            self.pressed = book, event.x, event.y
            self.timer = self.after(500, lambda: self.start(book))

    def motion(self, event):
        if self.pressed and max(abs(event.x-self.pressed[1]), abs(event.y-self.pressed[2])) > 8:
            self.cancel_press()

    def cancel_press(self, event=None):
        if self.timer is not None:
            self.after_cancel(self.timer)
            self.timer = None
        self.pressed = None

    def start(self, book):
        self.cancel_press()
        if book:
            self.page.choose(book, True)

    def release(self, event):
        original = self.pressed
        self.cancel_press()
        if original and self.at(event) is original[0]:
            self.page.choose(original[0])

    def scroll(self, *args):
        self.cancel_press()
        if args[0] == 'scroll' and args[2] == 'units':
            args = ('scroll', int(args[1]) * self.height, 'units')
        self.canvas.yview(*args)
        self.draw()
        return 'break'

    def reveal(self, book):
        # The sheet slides over the bottom of the list. Keep the pressed cover visible.
        bottom = (self.books.index(book)+1)*self.height
        offset = bottom + 125 - self.canvas.winfo_height()
        if offset > self.canvas.canvasy(0):
            self.scroll('moveto', offset / (len(self.books)*self.height + 125))

    def animate_titles(self):
        self.marquee_timer = None
        if self.titles and self.canvas.winfo_ismapped():
            now = time.monotonic()
            for title in self.titles.values():
                title.animate(now)
            self.marquee_timer = self.after(33, self.animate_titles)

    def draw(self, event=None):
        if self.animation is not None:
            self.after_cancel(self.animation)
            self.animation = None
        canvas = self.canvas
        canvas.delete('all')
        height, width = self.height, canvas.winfo_width()-12
        extra = 125 if self.page.selecting else 0
        canvas.configure(scrollregion=(0, 0, max(0, width), height*len(self.books)+extra))
        first = max(0, int(canvas.canvasy(0)//height))
        last = min(len(self.books), first + canvas.winfo_height()//height + 2) if width >= 160 else first
        visible_titles = {}
        self.effects.begin(self.page.selecting)
        for i in range(first, last):
            y, book = i*height, self.books[i]
            key = book.path
            if key in self.images:
                self.images.move_to_end(key)
            elif key not in self.pending and not self.worker.jobs.full():
                self.worker.jobs.put_nowait((self.generation, key, key, book.format))
                self.pending.add(key)
            image = self.images.get(key)
            if image:
                canvas.create_image(4, y+12, image=image, anchor='nw')
            else:
                rounded(canvas, 4, y+12, 54, 72, 5, fill=BG, outline=LINE)
                canvas.create_text(31, y+48, text='暂无\n封面', font=self.meta, fill=MUTED)
            x, right = 73, width
            if self.page.selecting and book.library_key and book.size >= 0:
                self.effects.draw(canvas, key, width-22, y+(height-20)//2, book.library_key in self.page.selected)
                right -= 38
            text = ' '.join(book.title.split())
            if self.title.measure(text)+2 > right-x:
                viewport = self.titles.pop(key, None) or MarqueeTitle(canvas)
                viewport.show(text, right-x, self.title, 'white')
                canvas.create_window(x, y+14, anchor='nw', window=viewport)
                visible_titles[key] = viewport
            else:
                canvas.create_text(x, y+14, anchor='nw', text=text, font=self.title, fill=INK)
            canvas.create_text(x, y+44, anchor='nw', text=book.info, font=self.meta, fill=EMPHASIS)
            ratio = max(0, book.size)/self.total if self.total else 0
            rounded(canvas, x, y+72, right-x, 6, 3, fill='#e7e8ec', outline='')
            if ratio:
                rounded(canvas, x, y+72, max(3,(right-x)*ratio), 6, 3, fill='#60656d', outline='')
            canvas.create_line(2, y+height-1, width, y+height-1, fill='#e7e8ec')
        for title in self.titles.values():
            title.destroy()
        self.titles = visible_titles
        if self.marquee_timer is None:
            self.animate_titles()
        if self.effects.end():
            self.animation = self.after(16, self.draw)
