"""Background cache maintenance with a modal progress/result window."""
import queue
import threading
import tkinter as tk
from tkinter import ttk
import ui_messages as messagebox

from cache_cleanup import clean_tasks


def show_cleanup(app, on_complete=None):
    engine = app.engine
    with engine.state_lock:
        if (engine.running or engine.active or engine.cancelling or engine.cancel_workers or
                engine.cleaning or engine.file_targets is not None):
            messagebox.showinfo('清理下载缓存', '请先暂停全部下载，待任务及文件操作结束后再清理缓存。', parent=app.root)
            return
        engine.cleaning = True
        tasks = list(engine.tasks)
    window = tk.Toplevel(app.root)
    window.title('清理下载缓存')
    window.transient(app.root)
    window.grab_set()
    window.protocol('WM_DELETE_WINDOW', lambda: None)
    label = ttk.Label(window, text='正在清理…', padding=20, wraplength=500)
    label.pack(fill='x')
    ttk.Label(window, text='清理已完成任务的下载缓存及临时文件。\n保留已保存文件和继续下载所需的数据。', padding=20).pack()
    events = queue.Queue()

    def work():
        try:
            result = clean_tasks(tasks, lambda r: events.put(('progress', r.message())))
            events.put(('done', result.message()))
        except Exception as error:
            events.put(('done', '部分清理未完成：' + str(error)))

    def poll():
        while not events.empty():
            kind, text = events.get_nowait()
            label.configure(text=text)
            if kind == 'done':
                engine.cleaning = False
                app.log(text)
                if on_complete and app.settings_page is not None:
                    on_complete()
                window.protocol('WM_DELETE_WINDOW', window.destroy)
                ttk.Button(window, text='关闭', command=window.destroy).pack(pady=12)
                return
        app.root.after(100, poll)

    threading.Thread(target=work, daemon=True).start()
    app.root.after(100, poll)
