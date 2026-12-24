import tempfile
import unittest
import zipfile
import threading
import time
from types import SimpleNamespace
from pathlib import Path
from unittest.mock import Mock, patch

from core import Settings, Task
from library import Library


class ChapterCountCacheTest(unittest.TestCase):
    def setUp(self):
        self.temp=tempfile.TemporaryDirectory()
        self.root=Path(self.temp.name)
        self.library=Library(self.root/'state')

    def tearDown(self):
        self.temp.cleanup()

    def task(self, fmt='zip'):
        task=Task('123',Settings(output=str(self.root),format=fmt).__dict__)
        task.status='done';task.title='saved';task.result=str(self.root/('123.'+fmt))
        task.selected_chapters=[dict(id='101',number=1,title='one'),dict(id='109',number=9,title='nine')]
        return task

    def test_completion_persists_selected_count_without_opening_output(self):
        for fmt in ('images','zip','pdf'):
            task=self.task(fmt);task.total=28;key=self.library.key(task.result)
            with patch('reader.ReaderSource',side_effect=AssertionError('unnecessary file read')):
                self.library.sync([task])
            self.assertEqual(self.library.entries[key]['chapter_count'],2)
            folder=self.library.create_collection(fmt)
            self.library.move_to_collection([key],folder);self.library.favorite(key)
            restored=Library(self.root/'state');restored.sync([])
            self.assertEqual(restored.entries[key]['chapter_count'],2)
            self.assertEqual(restored.entries[key]['page_count'],28)
            self.assertTrue(restored.entries[key]['favorite'])
            self.assertEqual(restored.entries[key]['collection'],folder)

    def test_legacy_import_backfill_survives_restart_and_missing_file(self):
        source=self.root/'123-old.zip'
        with zipfile.ZipFile(source,'w') as archive:
            for chapter in (1,4,9):archive.writestr(f'{chapter:04d}/00001.jpg',b'page')
            archive.writestr('0009/00002.jpg',b'page')
            archive.writestr('notes.txt',b'not a page')
        found,_=Library.discover(self.root);self.library.import_found(found)
        key=self.library.key(source)
        counts=self.library.read_book_counts(list(self.library.entries.items()))
        self.assertEqual(counts,{key:(3,4)});self.assertTrue(self.library.save_book_counts(counts))
        source.unlink();restored=Library(self.root/'state')
        self.assertEqual(restored.entries[key]['chapter_count'],3)
        self.assertEqual(restored.entries[key]['page_count'],4)
        self.assertFalse(restored.save_book_counts(counts))

    def test_old_pdf_keeps_known_chapters_when_reading_page_total(self):
        from pypdf import PdfWriter
        task = self.task('pdf')
        pdf = PdfWriter()
        for _ in range(7):
            pdf.add_blank_page(width=100, height=140)
        pdf.write(task.result)
        self.library.sync([task])
        counts = self.library.read_book_counts(list(self.library.entries.items()))
        self.assertTrue(self.library.save_book_counts(counts))
        item = Library(self.root/'state').entries[self.library.key(task.result)]
        self.assertEqual((item['chapter_count'], item['page_count']), (2, 7))

    def test_image_folder_scan_counts_pages_across_chapters(self):
        folder = self.root / 'JM123-test-12345678'
        for chapter, total in [(1, 2), (2, 4)]:
            directory = folder / f'{chapter:04d}'
            directory.mkdir(parents=True)
            for page in range(1, total + 1):
                (directory / f'{page:05d}.jpg').write_bytes(b'page')
        found, _ = Library.discover(self.root)
        self.assertEqual([(i['chapter_count'], i['page_count']) for i in found], [(2, 6)])

    def test_failure_keeps_unknown_and_save_failure_rolls_back(self):
        task=self.task();task.selected_chapters=[];self.library.sync([task])
        key=self.library.key(task.result)
        self.assertEqual(self.library.read_book_counts(list(self.library.entries.items())),{})
        with patch.object(self.library,'save',side_effect=OSError('disk full')):
            with self.assertRaises(OSError):self.library.save_book_counts({key:(3,25)})
        self.assertNotIn('chapter_count',self.library.entries[key])
        self.assertNotIn('page_count',self.library.entries[key])
        self.assertTrue(self.library.save_book_counts({key:(3,25)}))

    def test_late_scan_does_not_restore_removed_entry_or_override_new_count(self):
        task=self.task();task.total=48;self.library.sync([task]);key=self.library.key(task.result)
        self.assertFalse(self.library.save_book_counts({key:(99,88),'removed':(3,25)}))
        self.assertEqual(self.library.entries[key]['chapter_count'],2)
        self.assertEqual(self.library.entries[key]['page_count'],48)
        self.assertNotIn('removed',self.library.entries)

    def test_legacy_scan_does_not_block_menu_and_refreshes_when_ready(self):
        import tkinter as tk
        from library_ui import LibraryWindow
        from ui_library import sort_menu
        for name,chapters in [('123-Z one',1),('124-A many',3)]:
            with zipfile.ZipFile(self.root/(name+'.zip'),'w') as archive:
                for chapter in range(1,chapters+1):archive.writestr(f'{chapter:04d}/00001.jpg',b'page')
        found,_=Library.discover(self.root);self.library.import_found(found)
        gate=threading.Event();entered=threading.Event();original=self.library.read_book_counts
        def scan(items):entered.set();gate.wait(5);return original(items)
        root=tk.Tk();root.withdraw();errors=[];root.report_callback_exception=lambda *args:errors.append(args)
        app=SimpleNamespace(root=root,engine=SimpleNamespace(library=self.library,tasks=[]),read_comic=Mock())
        try:
            with patch.object(self.library,'read_book_counts',side_effect=scan), patch('cover_cache.CoverCache.load',return_value=None):
                view=LibraryWindow(app,parent=root);root.update();self.assertTrue(entered.wait(2))
                with patch('ui_library.tk.Menu') as menu:
                    sort_menu(view);menu.return_value.add_command.call_args_list[2].kwargs['command']()
                self.assertFalse(view.busy);self.assertTrue(view.chapter_scan_running)
                gate.set();deadline=time.monotonic()+5
                while view.chapter_scan_running and time.monotonic()<deadline:root.update();time.sleep(.01)
                self.assertFalse(view.chapter_scan_running)
                self.assertEqual([self.library.entries[k]['page_count'] for k in view.tree.get_children()],[3,1])
                self.assertEqual(sorted(e['chapter_count'] for e in Library(self.root/'state').entries.values()),[1,3])
                with patch('reader.ReaderSource',side_effect=AssertionError('sort rescanned')):view.render()
                self.assertFalse(errors,errors)
        finally:gate.set();root.destroy()
