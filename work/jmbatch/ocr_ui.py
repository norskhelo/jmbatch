"""Image import shares the Add dialog and never starts downloads itself."""
from __future__ import annotations

import queue
import re
import threading
import tkinter as tk
from dataclasses import dataclass
from pathlib import Path
from tkinter import filedialog, ttk

from PIL import ImageTk

import ocr_client
from ocr_key import OcrKey
from ocr_numbers import Hit, additions, existing_ids
from ui_common import (CONTROL_FONT, EMPHASIS, INK, MUTED, Input, actions, icon_button,
                       placeholder)


@dataclass
class Row:
    path: Path
    hit: Hit
    code: str
    checked: bool = True


def _recognize(paths, client, events):
    """Only plain Python objects cross the thread boundary. Never pass Tk widgets."""
    rows, problems = {}, []
    for index, path in enumerate(paths, 1):
        if index > 1 and client.cancelled.wait(1.5):
            return

        def progress(name):
            events.put(('status', f'{name}  ·  第 {index} / {len(paths)} 张'))

        try:
            client.check()
            progress('读取图片')
            hits, warning = client.recognize(ocr_client.prepare(path), progress)
            for hit in hits:
                rows.setdefault(hit.code, Row(path, hit, hit.code))
            if warning or not hits:
                problems.append(f'图 {index}  ·  ' + (warning or '未找到编号'))
        except ocr_client.Cancelled:
            return
        except ocr_client.Failure as error:
            problems.append(f'图 {index}  ·  {error}')
        except Exception:
            # Raw decoder and HTTP exceptions can include paths or credentials.
            problems.append(f'图 {index}  ·  无法处理图片，请裁剪或更换图片')
        events.put(('done', index))
    events.put(('results', (list(rows.values()), problems)))


def _preview(path, hit, width, result):
    try:
        result.put(ocr_client.preview(path, hit, width))
    except Exception:
        result.put(None)


def _heading(parent, text):
    ttk.Label(parent, text=text, font=('Microsoft YaHei UI', 16, 'bold')).pack(side='left')


class OcrImport:
    def __init__(self, app, main):
        self.app = app
        self.main = main
        self.window = main.winfo_toplevel()
        self.page = main
        self.back = self.window.destroy
        self.client = None
        self.timer = None
        self.rows = []
        row = ttk.Frame(main)
        row.pack(fill='x', pady=(10, 8))
        pick = icon_button(row, 'image', command=self.pick, font=CONTROL_FONT, icon_ratio=.62)
        pick.pack(side='right', anchor='n', padx=(8, 0))
        self.entry = Input(row, multiline=True, max_lines=8, width=120)
        self.entry.pack(side='left', fill='x', expand=True)
        placeholder(self.entry, '请输入数字编号，多个编号请用空格隔开')
        self.window.bind('<Escape>', self._escape)
        self.window.bind('<Destroy>', self._destroyed, add='+')

    def _escape(self, event):
        self.back()
        return 'break'

    def _stop(self):
        if self.client:
            self.client.cancelled.set()
            self.client = None
        if self.timer is not None:
            self.window.after_cancel(self.timer)
            self.timer = None

    def _destroyed(self, event):
        if event.widget is self.window:
            self._stop()

    def _show(self, page, back, *, keep=False):
        self._stop()
        if self.page is self.main or keep:
            self.page.pack_forget()
        else:
            self.page.destroy()
        self.page, self.back = page, back
        page.pack(fill='both', expand=True)
        self.window.focus_set()
        self.window.event_generate('<<InputSizeChanged>>', when='tail')

    def _new_page(self):
        page = ttk.Frame(self.main.master, padding=22)
        self._show(page, self._return)
        return page

    def _return(self):
        self._show(self.main, self.window.destroy)
        self.rows = []
        self.entry.focus_set()

    def pick(self):
        files = filedialog.askopenfilenames(parent=self.window, title='从图片识别编号',
                                            filetypes=[('图片', '*.jpg *.jpeg *.png *.webp *.bmp *.gif *.tif *.tiff')])
        if not files:
            return
        paths = list(dict.fromkeys(map(Path, files)))
        key = OcrKey(self.app.home)
        page = self._new_page()
        header = ttk.Frame(page)
        header.pack(fill='x')
        _heading(header, f'识别 {len(paths)} 张图片')
        text = '图片将上传至 UAPI，使用访客免费额度。\n请确认图片中没有敏感信息。'
        if key.enabled:
            text += '\nUAPI 不可用时会自动发送至 DeepSeek，\n按你的账户计费。'
        ttk.Label(page, text=text, justify='left', wraplength=390, foreground=EMPHASIS).pack(
            fill='x', pady=(12, 0))
        actions(page, '开始识别', '取消', lambda: self._start(paths, key), self._return)

    def _start(self, paths, key):
        page = self._new_page()
        header = ttk.Frame(page)
        header.pack(fill='x')
        _heading(header, '正在识别编号')
        status = ttk.Label(page, text='正在读取图片…', foreground=EMPHASIS)
        status.pack(fill='x', pady=10)
        bar = ttk.Progressbar(page, maximum=len(paths))
        bar.pack(fill='x')
        ttk.Button(page, text='取消', command=self._return).pack(pady=(18, 0))
        self.client = ocr_client.Client(key.read if key.enabled else None)
        events = queue.SimpleQueue()

        def poll():
            self.timer = None
            while True:
                try:
                    kind, data = events.get_nowait()
                except queue.Empty:
                    self.timer = self.window.after(70, poll)
                    return
                if kind == 'status':
                    status.configure(text=data)
                elif kind == 'done':
                    bar.configure(value=data)
                else:
                    self.client = None
                    rows, problems = data
                    self._results(rows, problems, key.enabled)
                    return

        threading.Thread(target=_recognize, args=(paths, self.client, events), daemon=True,
                         name='jm-ocr').start()
        poll()

    def _results(self, rows, problems, backup):
        self.rows = rows
        if not problems and rows:
            self._review()
            return
        page = self._new_page()
        header = ttk.Frame(page)
        header.pack(fill='x')
        _heading(header, '部分图片未完整识别' if rows else '未提取到编号')
        text = '\n'.join(problems[:3]) or '请裁剪图片或手动输入编号。'
        if len(problems) > 3:
            text += f'\n另有 {len(problems) - 3} 张图片未完整识别'
        if not backup and 'UAPI' in text:
            text += '\n可在「设置 → 下载」启用 DeepSeek 备用。'
        ttk.Label(page, text=text, foreground=EMPHASIS, wraplength=390, justify='left').pack(
            fill='x', pady=(12, 0))
        if rows:
            actions(page, '核对编号', '取消', self._review, self._return)
        else:
            ttk.Button(page, text='返回', command=self._return).pack(pady=(18, 0))

    def _review(self):
        page = self._new_page()
        header = ttk.Frame(page)
        header.pack(fill='x', pady=(0, 10))
        _heading(header, '核对编号')
        self.toggle = ttk.Button(header, command=self._toggle_all)
        self.toggle.pack(side='right')
        holder = ttk.Frame(page)
        holder.pack(fill='x')
        style = ttk.Style(page)
        style.configure('Ocr.Vertical.TScrollbar', arrowsize=9)
        style.configure('Ocr.Treeview', rowheight=40, font=('Segoe UI', 14), indent=0, borderwidth=0)
        style.layout('Ocr.Treeview', [('Treeview.treearea', {'sticky': 'nswe'})])
        style.layout('Ocr.Treeview.Item', [('Treeitem.image', {'side': 'left', 'sticky': ''}),
                                          ('Treeitem.text', {'side': 'left', 'sticky': ''})])
        visible = max(3, min(11, (self.app.root.winfo_height() - 210) // 40))
        tree = self.tree = ttk.Treeview(holder, style='Ocr.Treeview', show='tree', selectmode='none',
                                       height=min(visible, len(self.rows)))
        tree.column('#0', width=220, stretch=True)
        if len(self.rows) > visible:
            scroll = ttk.Scrollbar(holder, command=tree.yview, style='Ocr.Vertical.TScrollbar')
            tree.configure(yscrollcommand=scroll.set)
            scroll.pack(side='right', fill='y')
        tree.pack(fill='x', expand=True)
        for i, row in enumerate(self.rows):
            tree.insert('', 'end', iid=str(i), text='  ' + row.code, image=self._mark(row))
        tree.bind('<Button-1>', self._click)
        tree.bind('<space>', lambda event: self._keyboard(False))
        tree.bind('<Return>', lambda event: self._keyboard(True))
        tree.focus('0')
        buttons = actions(page, '导入', '取消', self._apply, self._return)
        self.accept = buttons.winfo_children()[0]
        self.existing = existing_ids(self.entry.get('1.0', 'end-1c'))
        self._refresh()
        tree.focus_set()

    def _mark(self, row):
        return self.app.root._check_icons[int(row.checked)]

    def _refresh(self):
        self.toggle.configure(text='取消全选' if all(row.checked for row in self.rows) else '全选')
        self.selected = additions((row.code for row in self.rows if row.checked), self.existing)
        self.accept.configure(text=f'导入 {len(self.selected)} 个',
                              state='normal' if self.selected else 'disabled')

    def _toggle_all(self):
        state = not all(row.checked for row in self.rows)
        for i, row in enumerate(self.rows):
            row.checked = state
            self.tree.item(str(i), image=self._mark(row))
        self._refresh()

    def _click(self, event):
        iid = self.tree.identify_row(event.y)
        if iid:
            self.tree.focus_set()
            self.tree.focus(iid)
            self._keyboard(event.x >= 30)
        return 'break'

    def _keyboard(self, edit):
        iid = self.tree.focus()
        if iid:
            row = self.rows[int(iid)]
            if edit:
                self._edit(iid, row)
            else:
                row.checked = not row.checked
                self.tree.item(iid, image=self._mark(row))
                self._refresh()
        return 'break'

    def _apply(self):
        if not self.selected:
            return
        original = self.entry.get('1.0', 'end-1c')
        codes = ' '.join(self.selected)
        self.entry.insert('end', (' ' if original else '') + codes)
        self.entry.editor.mark_set('insert', 'end-1c')
        self._return()
        self.entry.editor.see('end-1c')

    def _edit(self, iid, row):
        review = self.page
        page = ttk.Frame(self.main.master, padding=22)

        def back():
            self._show(review, self._return)
            self.tree.focus_set()

        self._show(page, back, keep=True)
        header = ttk.Frame(page)
        header.pack(fill='x')
        _heading(header, '修改编号')
        holder = ttk.Frame(page)
        holder.pack(fill='x', pady=12)
        width = max(150, self.window.winfo_width() - 58)
        canvas = tk.Canvas(holder, bg='white', highlightthickness=0, width=width, height=36)
        canvas.pack(fill='x', expand=True, side='left')
        canvas.create_text(0, 18, text='正在读取原图…', fill=MUTED, anchor='w')
        field = Input(page, width=200)
        field.pack(fill='x')
        field.insert(0, row.code)
        field.editor.icursor('end')
        field.focus_set()
        error = ttk.Label(page, text='请输入 3 至 10 位有效编号', foreground='#a33732')

        def save(event=None):
            code = field.get().strip()
            if not re.fullmatch('[0-9]{3,10}', code) or not int(code):
                error.pack(before=buttons, anchor='w', pady=(6, 0))
                self.window.event_generate('<<InputSizeChanged>>', when='tail')
                return 'break'
            row.code, row.checked = code, True
            self.tree.item(iid, text='  ' + code, image=self._mark(row))
            self._refresh()
            back()
            return 'break'

        buttons = actions(page, '完成', '取消', save, back)
        field.editor.bind('<Return>', save)
        result = queue.SimpleQueue()

        def show_preview():
            self.timer = None
            try:
                image = result.get_nowait()
            except queue.Empty:
                self.timer = self.window.after(50, show_preview)
                return
            canvas.delete('all')
            if image is None:
                canvas.create_text(0, 18, text='原图不可用，仍可修改编号', fill=MUTED, anchor='w')
                return
            canvas.photo = ImageTk.PhotoImage(image, master=canvas)
            canvas.create_image(width // 2, 0, image=canvas.photo, anchor='n')
            limit = max(100, self.app.root.winfo_height() // 3)
            canvas.configure(height=min(image.height, limit), scrollregion=(0, 0, width, image.height))
            if image.height > limit:
                scroll = ttk.Scrollbar(holder, command=canvas.yview, style='Ocr.Vertical.TScrollbar')
                scroll.pack(side='right', fill='y')
                canvas.configure(yscrollcommand=scroll.set)
                canvas.bind('<MouseWheel>', lambda e: canvas.yview_scroll(-int(e.delta / 120), 'units'))
            self.window.event_generate('<<InputSizeChanged>>', when='tail')

        threading.Thread(target=_preview, args=(row.path, row.hit, width, result),
                         daemon=True, name='jm-ocr-preview').start()
        show_preview()
