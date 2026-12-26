"""Local selection shared by both image import modes."""
from __future__ import annotations

import queue
import threading
import tkinter as tk
from tkinter import ttk

from PIL import Image, ImageTk

import ocr_client
from ui_common import BG, EMPHASIS


def _load(path, width, height, result):
    try:
        with ocr_client._pixels(path) as pixels:
            w, h = pixels.size
            scale = min(width / w, height / h)
            display = pixels.resize((max(1, round(w * scale)), max(1, round(h * scale))),
                                    Image.Resampling.LANCZOS)
            result.put(((w, h), display))
    except (ocr_client.Failure, OSError, ValueError, MemoryError):
        result.put(None)


def _clamp(value, low, high):
    return max(low, min(value, high))


def drag(box, start, end, mode, size):
    """All points are in preview coordinates relative to the displayed pixels."""
    l, t, r, b = box
    w, h = size
    x0, y0 = start
    x, y = end
    dx, dy = x - x0, y - y0
    if mode == 'move':
        dx, dy = _clamp(dx, -l, w-r), _clamp(dy, -t, h-b)
        return l+dx, t+dy, r+dx, b+dy
    if mode == 'draw':
        if abs(dx) < 6 or abs(dy) < 6:
            return box
        return min(x0, x), min(y0, y), max(x0, x), max(y0, y)
    if 'l' in mode:
        l = _clamp(l+dx, 0, r-min(w, 6))
    if 'r' in mode:
        r = _clamp(r+dx, l+min(w, 6), w)
    if 't' in mode:
        t = _clamp(t+dy, 0, b-min(h, 6))
    if 'b' in mode:
        b = _clamp(b+dy, t+min(h, 6), h)
    return l, t, r, b


def selection(path, box, preview, original):
    if box == (0, 0, *preview):
        return path
    region = tuple(round(v * original[i % 2] / preview[i % 2]) for i, v in enumerate(box))
    return ocr_client.Selection(path, original, region)


class RegionPicker:
    def __init__(self, owner, paths, confirm, *, search=False):
        self.owner, self.paths, self.confirm, self.search = owner, paths, confirm, search
        self.boxes, self.images = {}, {}
        self.index = 0
        page = self.page = owner._new_page()
        head = ttk.Frame(page)
        head.pack(fill='x', pady=(0, 10))
        ttk.Label(head, text='选择识别区域', font=('Microsoft YaHei UI', 16, 'bold')).pack(side='left')
        self.counter = ttk.Label(head, foreground=EMPHASIS)
        self.counter.pack(side='right')
        parent = owner.window.master
        height = max(120, min(460, parent.winfo_height()-242, owner.window.winfo_screenheight()-265))
        self.canvas = tk.Canvas(page, width=1, height=height, bg=BG, bd=0, highlightthickness=0, cursor='crosshair')
        self.canvas.pack(fill='both', expand=True)
        self.canvas.bind('<ButtonPress-1>', self.press)
        self.canvas.bind('<B1-Motion>', self.motion)
        self.canvas.bind('<ButtonRelease-1>', self.release)
        self.canvas.bind('<Configure>', self.draw)
        self.canvas.bind('<Destroy>', self._clear_preview)
        info = ttk.Frame(page)
        info.pack(fill='x', pady=(9, 12))
        self.reset = ttk.Button(info, text='整图', width=6, command=self.full)
        self.reset.pack(side='right')
        self.hint = ttk.Label(info, foreground=EMPHASIS, wraplength=275)
        self.hint.pack(side='left')
        row = ttk.Frame(page)
        row.pack()
        self.next = ttk.Button(row, width=8, style='Accent.TButton', command=self.advance)
        self.next.grid(row=0, column=0, padx=4)
        self.previous = ttk.Button(row, width=8, text='上一张', command=self.back)
        self.previous.grid(row=0, column=1, padx=4)
        ttk.Button(row, width=8, text='取消', command=owner._return).grid(row=0, column=2, padx=4)
        self.load(0)

    def _clear_preview(self, event=None):
        # Drop Tcl images on the UI thread, before a worker can collect the poll callback cycle.
        self.photo = self.shaded = self.inside = self.gesture = None

    def load(self, index):
        self.index = index
        self._clear_preview()
        self.canvas.delete('all')
        if self.owner.timer is not None:
            self.owner.window.after_cancel(self.owner.timer)
        self.reset.state(['disabled'])
        self.next.state(['disabled'])
        self.last = index == len(self.paths)-1
        self.next.configure(text=('开始搜图' if self.search else '开始识别') if self.last else '下一张')
        self.counter.configure(text=f'{index+1} / {len(self.paths)}' if len(self.paths)>1 else '')
        self.hint.configure(text='正在读取图片…\n')
        if index:
            self.previous.grid()
        else:
            self.previous.grid_remove()
        self.owner.window.event_generate('<<InputSizeChanged>>', when='tail')
        result = queue.Queue()
        path = self.paths[index]

        def begin():
            width, height = self.canvas.winfo_width(), self.canvas.winfo_height()
            if width < 20 or height < 20:
                self.owner.timer = self.owner.window.after(20, begin)
                return
            threading.Thread(target=_load, args=(path, width-18, height-18, result),
                             daemon=True, name='image-region-preview').start()
            poll()

        def poll():
            self.owner.timer = None
            try:
                data = result.get_nowait()
            except queue.Empty:
                self.owner.timer = self.owner.window.after(30, poll)
                return
            if data is None:
                self.boxes.pop(path, None)
                self.hint.configure(text='无法读取图片，请重新选择')
                if not self.last or self.boxes:
                    self.next.configure(text='跳过并识别' if self.last else '跳过')
                    self.next.state(['!disabled'])
                return
            self.original, display = data
            self.size = display.size
            self.photo = ImageTk.PhotoImage(display, master=self.canvas)
            self.shaded = ImageTk.PhotoImage(display.point(lambda n: round(n*.43)), master=self.canvas)
            self.inside = tk.PhotoImage(master=self.canvas, width=display.width, height=display.height)
            display.close()
            self.box = self.boxes.get(path, (0, 0, *self.size))
            self.reset.state(['!disabled'])
            self.next.state(['!disabled'])
            service = 'SoutuBot' if self.search else '识别服务'
            self.hint.configure(text='拖动框选，拖动边角调整\n确认后仅上传选区至 ' + service)
            self.draw()

        self.owner.timer = self.owner.window.after(25, begin)

    def full(self):
        self.box = (0, 0, *self.size)
        self.draw()

    def back(self):
        if self.photo:
            self.boxes[self.paths[self.index]] = self.box
        self.load(self.index-1)

    def advance(self):
        if self.next.instate(['disabled']):
            return
        if self.photo:
            path = self.paths[self.index]
            self.boxes[path] = self.box
            self.images[path] = selection(path, self.box, self.size, self.original)
        if not self.last:
            self.load(self.index+1)
            return
        self.next.state(['disabled'])
        self.confirm([self.images[p] for p in self.paths if p in self.boxes])

    def draw(self, event=None):
        if not self.photo:
            return
        c = self.canvas
        w, h = self.size
        x, y = self.origin = ((c.winfo_width()-w)//2, (c.winfo_height()-h)//2)
        c.delete('all')
        l, t, r, b = self.box
        c.create_image(x, y, anchor='nw', image=self.shaded)
        self.inside.blank()
        self.inside.tk.call(str(self.inside), 'copy', str(self.photo), '-from', l, t, r, b, '-to', l, t)
        c.create_image(x, y, anchor='nw', image=self.inside)
        for color, width in [('#555555', 3), ('white', 1)]:
            c.create_rectangle(x+l, y+t, x+r, y+b, outline=color, width=width)
        for px in (x+l, x+r):
            for py in (y+t, y+b):
                c.create_oval(px-5, py-5, px+5, py+5, fill='white', outline=EMPHASIS, width=2)

    def point(self, event):
        return tuple(_clamp(n-s, 0, v) for n, s, v in zip((event.x, event.y), self.origin, self.size))

    def press(self, event):
        if not self.photo:
            return
        w, h = self.size
        if not (-8 <= event.x-self.origin[0] <= w+8 and -8 <= event.y-self.origin[1] <= h+8):
            return
        x, y = self.point(event)
        l, t, r, b = self.box
        mode = ''
        if l-9 <= x <= r+9 and t-9 <= y <= b+9:
            mx, my = min(9, (r-l)/3), min(9, (b-t)/3)
            mode = ('l' if abs(l-x)<=mx else 'r' if abs(r-x)<=mx else '')
            mode += 't' if abs(t-y)<=my else 'b' if abs(b-y)<=my else ''
        if not mode:
            mode = 'move' if l<x<r and t<y<b and self.box != (0,0,w,h) else 'draw'
        self.gesture = self.box, (x, y), mode

    def motion(self, event):
        if self.gesture:
            before, start, mode = self.gesture
            self.box = drag(before, start, self.point(event), mode, self.size)
            self.draw()

    def release(self, event):
        self.motion(event)
        self.gesture = None
