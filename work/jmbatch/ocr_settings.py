"""Inline OCR controls for the Download section. Never display the stored key."""
import tkinter as tk
from tkinter import ttk

from ocr_key import OcrKey
from ui_common import BG, MUTED, SECONDARY_TEXT, Input


def add_settings(parent, home):
    key = OcrKey(home)
    group = ttk.Frame(parent)
    group.pack(fill='x', pady=(17, 4))
    heading = ttk.Frame(group)
    heading.pack(fill='x', pady=(0, 8))
    ttk.Label(heading, text='图片识别', font=('Microsoft YaHei UI', 14, 'bold')).pack(side='left')
    ttk.Label(heading, text='优先使用 UAPI 免费额度', foreground=SECONDARY_TEXT).pack(side='right')

    controls = ttk.Frame(group)
    controls.pack(fill='x')
    credentials = ttk.Frame(controls)
    credentials.pack(fill='x')
    field = Input(credentials, width=100)
    field.editor.configure(show='●', exportselection=False)
    hint = ttk.Label(field.editor, foreground=MUTED, background=BG)
    hint.bind('<Button-1>', lambda e: field.focus_set())

    def refresh_hint(event=None):
        if field.get() or field.editor.focus_get() is field.editor:
            hint.place_forget()
        else:
            hint.configure(text='密钥已保存，可输入新密钥' if key.saved else '输入 DeepSeek API Key')
            hint.place(x=1, y=0)

    for sequence in ('<FocusIn>', '<FocusOut>', '<KeyRelease>'):
        field.editor.bind(sequence, refresh_hint, add='+')
    refresh_hint()
    use = tk.BooleanVar(group, key.enabled)
    options = ttk.Frame(controls)
    options.pack(fill='x', pady=(6, 3))
    disclosure = ttk.Label(controls, foreground=SECONDARY_TEXT, justify='left',
                           text='启用后，若 UAPI 不可用，图片将发送至 DeepSeek，费用由你的账户承担。')
    disclosure.pack(fill='x')
    disclosure.bind('<Configure>', lambda e: disclosure.configure(wraplength=max(80, e.width)))
    status = ttk.Label(group)
    confirm = ttk.Frame(group)

    def feedback(message='', error=False):
        if not message:
            status.pack_forget()
            return
        status.configure(text=message, foreground='#a33732' if error else SECONDARY_TEXT)
        status.pack(anchor='w', pady=(4, 0))

    def toggle():
        if not key.saved:
            feedback('填写并保存密钥后生效' if use.get() else '')
            return
        try:
            key.set_enabled(use.get())
            feedback()
        except OSError:
            use.set(key.enabled)
            feedback('无法保存备用设置，请检查数据目录', True)

    def save(event=None):
        try:
            key.save(field.get().strip(), use.get())
        except ValueError:
            feedback('请填写有效的 DeepSeek API Key', True)
        except OSError:
            feedback('无法加密保存，请检查系统账户及数据目录', True)
        else:
            field.delete(0, 'end')
            save_button.focus_set()
            refresh_hint()
            remove.pack(side='right')
            feedback('已保存并启用备用识别' if key.enabled else '已保存密钥')
        return 'break'

    def show_confirm():
        feedback()
        controls.pack_forget()
        confirm.pack(fill='x')

    def cancel():
        confirm.pack_forget()
        controls.pack(fill='x')
        feedback()

    def clear():
        try:
            key.clear()
        except OSError:
            feedback('无法移除密钥，请检查数据目录', True)
            return
        field.delete(0, 'end')
        use.set(False)
        remove.pack_forget()
        cancel()
        refresh_hint()

    field.editor.bind('<Return>', save)
    save_button = ttk.Button(credentials, text='保存', command=save)
    save_button.pack(side='right', padx=(8, 0))
    field.pack(side='left', fill='x', expand=True)
    ttk.Checkbutton(options, text='启用 DeepSeek 备用', variable=use, command=toggle).pack(side='left')
    remove = ttk.Button(options, text='移除密钥', command=show_confirm)
    if key.saved:
        remove.pack(side='right')
    ttk.Label(confirm, text='移除密钥？').pack(side='left')
    ttk.Button(confirm, text='取消', command=cancel).pack(side='right')
    ttk.Button(confirm, text='确认移除', command=clear).pack(side='right', padx=(0, 8))
