"""Synchronous application prompts with JM Batch controls and nested-dialog focus restoration."""
import tkinter as tk
from tkinter import font, ttk

from ui_common import BUTTON_FONT, CONTROL_FONT, INK, MUTED, Input, actions, install_styles, modal


def _message(parent, message, width):
    # Long export failures and file lists must remain readable without pushing buttons off screen.
    text = tk.Label(parent, text=message, justify='left', anchor='w', wraplength=width,
                    font=CONTROL_FONT, bg='white', fg=INK, padx=0, pady=0)
    limit = min(300, max(96, parent.winfo_screenheight() - 290))
    if text.winfo_reqheight() <= limit:
        text.pack(fill='x')
        return
    text.destroy()
    area = ttk.Frame(parent)
    area.pack(fill='x')
    lines = max(3, limit // font.Font(root=parent, font=CONTROL_FONT).metrics('linespace'))
    content = tk.Text(area, width=1, height=lines, wrap='char', bg='white', fg=INK, font=CONTROL_FONT,
                      relief='flat', borderwidth=0, highlightthickness=0)
    scroll = ttk.Scrollbar(area, command=content.yview)
    content.configure(yscrollcommand=scroll.set)
    scroll.pack(side='right', fill='y')
    content.pack(fill='x', expand=True)
    content.insert('1.0', message)
    content.configure(state='disabled')


def _prompt(title, message, parent, kind, initialvalue=''):
    own_root = parent is None
    if own_root:
        parent = tk.Tk()
        parent.withdraw()
    root = parent._root()
    prior = parent.grab_current()
    focused = parent.focus_get()
    result = False if kind == 'question' else None
    try:
        # The update helper and early startup errors can run before App._build.
        if not hasattr(root, '_button_surfaces'):
            root.tk.call('tk', 'scaling', 4/3)
            style = ttk.Style(root)
            style.theme_use('clam')
            for name in ('TFrame', 'Card.TFrame', 'TLabel'):
                style.configure(name, background='white')
            install_styles(root)
        width = min(440, parent.winfo_screenwidth()-36)
        window, body = modal(parent, width, fit_owner=False)
        window.title(str(title))
        ttk.Label(body, text=title, font=('Microsoft YaHei UI', 15, 'bold'), foreground=INK,
                  anchor='center', justify='center', wraplength=width-54).pack(fill='x', pady=(0, 15))
        if kind == 'input':
            ttk.Label(body, text=message, foreground=MUTED).pack(anchor='w', pady=(0, 6))
            field = Input(body)
            field.pack(fill='x')
            field.editor.insert(0, initialvalue)
            field.editor.select_range(0, 'end')
            field.editor.icursor('end')
        else:
            _message(body, str(message), width-52)

        def accept():
            nonlocal result
            if kind == 'input':
                result = field.get()
            elif kind == 'question':
                result = True
            else:
                result = 'ok'
            window.destroy()

        def close():
            if kind in ('question', 'input'):
                window.destroy()
            else:
                accept()

        if kind in ('question', 'input'):
            labels = ('是', '否') if kind == 'question' else ('确认', '取消')
            row = actions(body, *labels, accept, close)
            primary, secondary = row.winfo_children()
            if kind == 'question':
                # A one-character answer should have the same hit area as 确认 / 取消.
                extra = font.Font(root=window, font=BUTTON_FONT).measure('确')
                for button in (primary, secondary):
                    button.grid_configure(ipadx=extra // 2)
            target = field.editor if kind == 'input' else primary
        else:
            target = ttk.Button(body, text='确定', command=accept)
            target.pack(pady=(18, 0))
            secondary = None

        def enter(event):
            if window.focus_get() is secondary and secondary is not None:
                close()
            else:
                accept()
            return 'break'

        window.protocol('WM_DELETE_WINDOW', close)
        window.bind('<Escape>', lambda e: close())
        window.bind('<Return>', enter)
        window.bind('<KP_Enter>', enter)
        if kind == 'question':
            for key in ('y', 'Y'):
                window.bind('<Key-'+key+'>', lambda e: accept())
            for key in ('n', 'N'):
                window.bind('<Key-'+key+'>', lambda e: close())
        def on_map(event):
            if event.widget is window:
                window.after_idle(target.focus_set)
        window.bind('<Map>', on_map)
        window.wait_window()
        return result
    finally:
        if own_root:
            parent.destroy()
        else:
            if prior is not None and prior.winfo_exists() and prior.winfo_viewable():
                prior.grab_set()
            if focused is not None and focused.winfo_exists():
                focused.focus_set()


def showinfo(title, message, *, parent=None):
    return _prompt(title, message, parent, 'info')


def showwarning(title, message, *, parent=None):
    return _prompt(title, message, parent, 'warning')


def showerror(title, message, *, parent=None):
    return _prompt(title, message, parent, 'error')


def askyesno(title, message, *, parent=None):
    return _prompt(title, message, parent, 'question')


def askstring(title, message, *, parent, initialvalue=''):
    return _prompt(title, message, parent, 'input', initialvalue)
