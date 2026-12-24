"""One nonblocking chapter picker at a time; closing postpones this task."""
import tkinter as tk
from tkinter import font, ttk
import ui_messages as messagebox

from ui_common import EMPHASIS, INK, LINE, MUTED, SECONDARY_TEXT, modal, rounded


def _fit(text, face, width):
    text = ' '.join(text.splitlines())
    if face.measure(text) <= width:
        return text
    lo, hi = 0, len(text)
    while lo < hi:
        mid = (lo + hi + 1) // 2
        if face.measure(text[:mid] + '…') <= width:
            lo = mid
        else:
            hi = mid - 1
    return text[:lo] + '…'


class ChapterList(tk.Canvas):
    """Draw only visible rows. The scroll position is independent of the selection."""
    def __init__(self, parent, options, changed, rows):
        self.face = font.Font(root=parent, family='Microsoft YaHei UI', size=12)
        self.stride = max(42, self.face.metrics('linespace') + 16)
        super().__init__(parent, bg='white', highlightthickness=0, takefocus=True,
                         height=rows*self.stride+2, width=1, cursor='hand2')
        self.labels = [f"第 {c['number']} 章 · {c['title']}" for c in options]
        self.checked = [True] * len(options)
        self.changed = changed
        self.first = self.active = 0
        self.scroll = ttk.Scrollbar(parent, command=self._scroll)
        self.bind('<Configure>', self.paint)
        self.bind('<Button-1>', self._click)
        self.bind('<MouseWheel>', lambda e: self._scroll('scroll', -int(e.delta/120)*3, 'units'))
        self.bind('<space>', lambda e: self.toggle(self.active))
        self.bind('<FocusIn>', self.paint)
        self.bind('<FocusOut>', self.paint)
        for key in ('Up', 'Down', 'Prior', 'Next', 'Home', 'End'):
            self.bind('<'+key+'>', self._move)

    def capacity(self):
        return max(1, (self.winfo_height()-2)//self.stride)

    def _scroll(self, action, amount, unit=None):
        if action == 'moveto':
            self.first = round(float(amount)*len(self.labels))
        else:
            self.first += int(amount)*(self.capacity() if unit == 'pages' else 1)
        self.paint()

    def _move(self, event):
        step = self.capacity()
        delta = dict(Up=-1, Down=1, Prior=-step, Next=step, Home=-len(self.labels), End=len(self.labels))
        self.active = max(0, min(len(self.labels)-1, self.active+delta[event.keysym]))
        self.first = min(self.active, max(self.first, self.active-step+1))
        self.paint()

    def _click(self, event):
        self.focus_set()
        row = (event.y-1)//self.stride
        if 0 <= row < self.capacity():
            self.toggle(self.first+row)

    def toggle(self, index):
        if 0 <= index < len(self.checked):
            self.active = index
            self.checked[index] = not self.checked[index]
            self.refresh()

    def set_all(self, checked):
        self.checked = [checked] * len(self.labels)
        self.refresh()

    def refresh(self):
        self.changed(sum(self.checked))
        self.paint()

    def paint(self, event=None):
        self.delete('all')
        total, rows, w = len(self.labels), self.capacity(), self.winfo_width()
        self.first = max(0, min(self.first, total-rows))
        self.active = max(self.first, min(self.active, self.first+rows-1))
        if rows < total:
            self.scroll.pack(side='right', fill='y', padx=(4, 0))
            self.scroll.set(self.first/total, (self.first+rows)/total)
        else:
            self.scroll.pack_forget()
        if w < 10:
            return
        h = min(total, rows)*self.stride
        rounded(self, 1, 1, w-2, h, 10, fill='#f8f9fb', outline=LINE)
        for i in range(self.first, min(self.first+rows, total)):
            y = (i-self.first)*self.stride+1
            mid = y+self.stride//2
            if y > 1:
                self.create_line(2, y, w-2, y, fill='#e4e7eb')
            if i == self.active and self.focus_get() is self:
                rounded(self, 4, y+3, w-8, self.stride-6, 6, fill='#edf1f6', outline='')
            color = '#38485c' if self.checked[i] else 'white'
            rounded(self, 15, mid-9, 18, 18, 3, fill=color, outline='#38485c' if self.checked[i] else MUTED)
            if self.checked[i]:
                self.create_line(19, mid, 23, mid+4, 30, mid-4, fill='white', width=2,
                                 capstyle='round', joinstyle='round')
            self.create_text(44, mid, anchor='w', fill=INK, font=self.face,
                             text=_fit(self.labels[i], self.face, w-56))


class ChapterPicker:
    def __init__(self, app, task):
        self.app, self.task = app, task
        scale = max(1, float(app.root.tk.call('tk', 'scaling')) * .75)
        width = max(448, min(round(464*scale), app.root.winfo_width()-32))
        self.window, body = modal(app.root, width, grab=False)
        self.window.title("选择下载章节")
        body.configure(padding=(0, 16, 0, 18))
        header = ttk.Frame(body)
        header.pack(fill='x', padx=22)
        ttk.Label(header, text='选择下载章节', foreground=INK,
                  font=('Microsoft YaHei UI', 16, 'bold')).pack(side='left')
        close = tk.Button(header, text='×', command=self.postpone, font=('Segoe UI', 16),
                          bd=0, bg='white', fg=MUTED, activebackground='white', cursor='hand2')
        close.pack(side='right')
        detail = tk.Canvas(body, height=32, width=1, highlightthickness=0, bg='white')
        detail.pack(fill='x', padx=22, pady=(2, 14))
        subtitle = font.Font(root=body, family='Microsoft YaHei UI', size=11)
        badge = font.Font(root=body, family='Microsoft YaHei UI', size=10)
        total = len(task.chapter_options)

        def status(count):
            detail.delete('all')
            width = detail.winfo_width()
            label = f'已选 {count}/{total} 章'
            size = badge.measure(label)+24
            name = _fit(f'JM{task.album_id} · {task.title}', subtitle, width-size-10)
            detail.create_text(0, 16, text=name, font=subtitle, anchor='w', fill=SECONDARY_TEXT)
            rounded(detail, width-size, 3, size, 26, 13, fill='#eff3f8', outline='')
            detail.create_text(width-size/2, 16, text=label, font=badge, fill=EMPHASIS)

        detail.bind('<Configure>', lambda e: status(sum(self.list.checked)))
        tk.Frame(body, height=1, bg=LINE).pack(fill='x')
        buttons = ttk.Frame(body)
        buttons.pack(side='bottom', fill='x', padx=22, pady=(18, 0))
        tk.Frame(body, height=1, bg=LINE).pack(side='bottom', fill='x')
        area = ttk.Frame(body)
        area.pack(fill='both', expand=True, padx=22, pady=20)
        stride = max(42, font.Font(root=body, family='Microsoft YaHei UI', size=12).metrics('linespace')+16)
        room = app.root.winfo_height()-246-round(130*(scale-1))
        rows = min(total, max(1, min(9, room//stride)))
        self.list = ChapterList(area, task.chapter_options, status, rows)
        self.list.pack(side='left', fill='both', expand=True)
        style = ttk.Style(body)
        # Keep the four actions on one line even in a 480px window on a high-DPI display.
        size = min(12, max(8, int((width-128)/(16*scale))))
        for name in ('Picker.TButton', 'Picker.Accent.TButton'):
            style.configure(name, font=('Microsoft YaHei UI', size), padding=(12, 8))
        ttk.Button(buttons, text='全选', style='Picker.TButton',
                   command=lambda: self.list.set_all(True)).pack(side='left')
        ttk.Button(buttons, text='清空', style='Picker.TButton',
                   command=lambda: self.list.set_all(False)).pack(side='left', padx=8)
        ttk.Button(buttons, text='下载所选', style='Picker.Accent.TButton', command=self.confirm).pack(side='right')
        ttk.Button(buttons, text='稍后选择', style='Picker.TButton', command=self.postpone).pack(side='right', padx=8)
        self.window.protocol('WM_DELETE_WINDOW', self.postpone)
        self.window.bind('<Escape>', lambda e: self.postpone())

    def confirm(self):
        ids = [c['id'] for c, selected in zip(self.task.chapter_options, self.list.checked) if selected]
        try:
            self.app.engine.choose_chapters(self.task.key, ids)
        except (ValueError, OSError) as error:
            messagebox.showerror('无法开始下载', str(error), parent=self.window)
            return
        self.window.destroy()

    def postpone(self):
        self.app.engine.postpone_chapters(self.task.key)
        self.window.destroy()


def poll_chapters(app):
    picker = getattr(app, "chapter_picker", None)
    if picker and picker.window.winfo_exists():
        if picker.task.status != "selecting":
            picker.window.destroy()
        else:
            return
    if app.root.grab_current():
        return
    task = next((t for t in app.engine.tasks if t.status == "selecting"), None)
    if task:
        app.chapter_picker = ChapterPicker(app, task)
