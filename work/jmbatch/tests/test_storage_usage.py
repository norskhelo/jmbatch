import os
import shutil
import tempfile
import threading
import unittest
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import patch

from storage_usage import BookUsage, StorageUsage, managed_paths, measure


class StorageUsageTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.stop = threading.Event()

    def test_overlapping_folders_records_and_hard_links(self):
        folder = self.root / 'album'
        folder.mkdir()
        page = folder / '01.jpg'
        page.write_bytes(b'a' * 37)
        os.link(page, folder / 'copy.jpg')
        pdf = self.root / 'comic.pdf'
        pdf.write_bytes(b'b' * 19)
        (self.root / 'personal.txt').write_bytes(b'c' * 900)
        usage = measure(self.root / 'future' / 'downloads', [page, folder, pdf, self.root / 'gone'], self.stop)
        self.assertEqual(usage.on_volume, 56)
        self.assertEqual(usage.all_locations, 56)
        self.assertEqual(usage.capacity, shutil.disk_usage(self.root).total)
        self.assertFalse(usage.partial)

    def test_inputs_include_install_data_all_books_and_current_and_historical_cache(self):
        old, new = self.root / 'old', self.root / 'new'
        archive = old / 'book.zip'
        album = new / 'album'
        engine = SimpleNamespace(home=self.root / 'data', state_lock=threading.RLock(),
            tasks=[SimpleNamespace(settings={'output': str(old)}, result=str(archive))],
            library=SimpleNamespace(select=lambda: [('book', {'path': str(album), 'root': str(new)})], error=''))
        import sys
        with patch('core.Settings', return_value=SimpleNamespace(output=str(new))), patch.object(sys, 'frozen', True, create=True), patch.object(sys, '_MEIPASS', str(self.root / '_internal'), create=True):
            paths, incomplete = managed_paths(engine, str(new))
        self.assertFalse(incomplete)
        self.assertTrue({Path(sys.executable), self.root / '_internal', engine.home, archive, album,
                         old / '.jmbatch-work', new / '.jmbatch-work'} <= paths)
        self.assertNotIn(old, paths)
        self.assertNotIn(new, paths)

    def test_detail_counts_whole_albums_once_and_ignores_favorite_order_and_cache(self):
        album = self.root / 'JM100-旧名称-01234567'
        folder = album / 'chapter'
        folder.mkdir(parents=True)
        (folder / '1.jpg').write_bytes(b'x' * 60)
        (album / 'index.json').write_bytes(b'x' * 20)
        pdf = self.root / 'book.pdf'
        pdf.write_bytes(b'x' * 12)
        (self.root / 'JM300-未入库-aabbccdd.zip').write_bytes(b'x' * 32)
        cache = self.root / '.jmbatch-work'
        cache.mkdir()
        (cache / 'cache').write_bytes(b'x' * 999)
        entries = [('1', dict(path=str(pdf), root=str(self.root), format='pdf', favorite=True,
                              id='200', title='星标', collection='collection:1')),
                   ('2', dict(path=str(album), root=str(self.root), format='images', favorite=False,
                              id='100', title='漫画库名称', chapter_count=3, page_count=120))]
        task = SimpleNamespace(settings={'output': str(self.root), 'format': 'images'},
                               result=str(album), title='下载名称', album_id='100', status='done')
        engine = SimpleNamespace(home=self.root, state_lock=threading.RLock(), tasks=[task],
                                 library=SimpleNamespace(select=lambda: entries, error=''))
        books = {}
        with patch('core.Settings', return_value=SimpleNamespace(output=str(self.root))):
            paths, partial = managed_paths(engine, str(self.root), self.stop, books)
        local = {p for p in paths if p == self.root or p.parent == self.root}
        usage = measure(self.root, local, self.stop, partial, books)
        self.assertEqual([(b.title, b.size) for b in usage.books],
                         [('漫画库名称', 80), ('未入库', 32), ('星标', 12)])
        self.assertEqual(usage.book_bytes, 124)
        self.assertEqual(usage.cache_bytes, 999)
        self.assertEqual(usage.books[0].info, '100 · 80 B')
        self.assertEqual(usage.books[1].info, '300 · 32 B')
        self.assertEqual(usage.books[0].path, str(album))
        self.assertEqual([book.library_key for book in usage.books], ['2', '', '1'])
        self.assertEqual(usage.all_locations, 1123)
        self.assertEqual((folder / '1.jpg').read_bytes(), b'x' * 60)

    def test_details_preserve_unknown_sizes_skip_deleted_and_allow_cancellation(self):
        empty, gone, denied = [self.root / name for name in ('empty.pdf', 'gone.zip', 'denied.zip')]
        empty.touch()
        books = {p: BookUsage.from_path(p) for p in [empty, gone, denied]}
        real_stat = Path.stat

        def read(path, *args, **kwargs):
            if path == denied:
                raise PermissionError()
            return real_stat(path, *args, **kwargs)

        with patch.object(Path, 'stat', read):
            usage = measure(self.root, books, self.stop, books=books)
        self.assertTrue(usage.partial)
        self.assertEqual([(b.title, b.size) for b in usage.books], [('empty', 0), ('denied', -1)])
        self.assertEqual(usage.books[0].info, '0 B')
        self.assertEqual(usage.books[1].info, '无法读取')
        self.stop.set()
        with self.assertRaises(InterruptedError):
            measure(self.root, books, self.stop, books=books)

    def test_files_left_after_record_removal_and_unrelated_shared_files(self):
        personal = self.root / 'notes.pdf'
        personal.touch()
        unknown = self.root / '321.zip'
        unknown.touch()
        book = self.root / 'JM123-test-aabbccdd.pdf'
        book.touch()
        album = self.root / 'JM456-example-01234567'
        album.mkdir()
        numeric = self.root / '123.zip'
        numeric.touch()
        engine = SimpleNamespace(home=self.root / 'data', state_lock=threading.RLock(),
            tasks=[SimpleNamespace(album_id='123', result='', settings={'output': str(self.root), 'numeric_filename': True, 'format':'zip'})],
            library=SimpleNamespace(select=lambda: [], error=''))
        with patch('core.Settings', return_value=SimpleNamespace(output=str(self.root / 'default'))):
            paths, partial = managed_paths(engine, str(self.root))
        self.assertFalse(partial)
        self.assertTrue({book, numeric, album} <= paths)
        self.assertTrue({unknown, personal}.isdisjoint(paths))

    def test_other_volume_is_in_total_but_outside_bar(self):
        book = self.root / 'book.zip'
        book.write_bytes(b'012345')
        real_stat = Path.stat

        def other_volume(path, *args, **kwargs):
            info = real_stat(path, *args, **kwargs)
            if path == book:
                return SimpleNamespace(st_dev=info.st_dev + 1, st_ino=info.st_ino,
                                       st_mode=info.st_mode, st_size=info.st_size)
            return info

        with patch.object(Path, 'stat', other_volume):
            usage = measure(self.root, [book], self.stop)
        self.assertEqual((usage.on_volume, usage.all_locations, usage.percent), (0, 6, 0))
        self.assertIn('各位置合计 6 B', usage.describe())

    def test_unknown_capacity_small_nonzero_and_cancel(self):
        self.assertIn('暂时无法读取', measure('', [], self.stop).describe())
        self.assertIn('<0.1%', StorageUsage(1_000_000, 1, 1).describe())
        self.stop.set()
        with self.assertRaises(InterruptedError):
            measure(self.root, [self.root], self.stop)

    def test_settings_refreshes_after_catalog_file_changes(self):
        import tkinter as tk
        from tkinter import ttk
        from ui_settings import storage_meter
        import time

        root = tk.Tk()
        root.withdraw()
        self.addCleanup(root.destroy)
        body = ttk.Frame(root)
        book = self.root / 'book.pdf'
        book.write_bytes(b'123')
        app = SimpleNamespace(output_var=tk.StringVar(root, str(self.root)), engine=object())
        with patch('ui_settings.managed_paths', return_value=([book], False)):
            refresh = storage_meter(body, app)
            detail = next(widget for widget in body.winfo_children() if isinstance(widget, ttk.Label))
            bar = next(widget for widget in body.winfo_children() if isinstance(widget, ttk.Progressbar))
            for size in [3, 7]:
                book.write_bytes(b'a' * size)
                refresh()
                deadline = time.monotonic() + 5
                while '正在' in detail.cget('text') and time.monotonic() < deadline:
                    root.update()
                    time.sleep(.01)
                self.assertIn(f'{size} B / ', detail.cget('text'))
                self.assertGreater(float(bar.cget('value')), 0)
            refresh()
            body.destroy()
            root.update()
