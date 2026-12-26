"""Category priority, per-category sorting and per-field direction changes."""
import os
from pathlib import Path
from tempfile import TemporaryDirectory
from types import SimpleNamespace
from unittest import TestCase
from unittest.mock import Mock, patch
from ui_library import sorted_items, sort_menu


class LibrarySortTest(TestCase):
    def setUp(self):
        self.items = [
            ('normal-b', dict(title='B', favorite=False)),
            ('fav-z', dict(title='Z', favorite=True)),
            ('folder-z', dict(title='Z folder', format='collection')),
            ('normal-a', dict(title='A', favorite=False)),
            ('folder-a', dict(title='A folder', format='collection')),
            ('fav-c', dict(title='C', favorite=True)),
        ]
        self.view = SimpleNamespace(sort_mode='name', sort_facts={},
                                    library=SimpleNamespace(entries={k:v for k,v in self.items if v.get('format')!='collection'}))

    def keys(self):
        return [key for key, _ in sorted_items(self.view, self.items)]

    def test_name_and_favorite_changes_preserve_category_priority(self):
        self.assertEqual(self.keys(), ['folder-a', 'folder-z', 'fav-c', 'fav-z', 'normal-a', 'normal-b'])
        self.items[1][1]['favorite'] = False
        self.assertEqual(self.keys(), ['folder-a', 'folder-z', 'fav-c', 'normal-a', 'normal-b', 'fav-z'])
        self.assertEqual(self.items[0][0], 'normal-b')  # Input order is not mutated.

    def test_name_numbers_reverse_within_groups_only(self):
        self.items = [(title, dict(title=title, favorite=title.startswith('星'),
                                   format='collection' if title.startswith('夹') else 'images'))
                      for title in ['20', '星21', '夹20', '3', '2', '星3', '21', '夹2']]
        self.assertEqual(self.keys(), ['夹2', '夹20', '星3', '星21', '2', '3', '20', '21'])
        self.view.sort_descending = True
        self.assertEqual(self.keys(), ['夹20', '夹2', '星21', '星3', '21', '20', '3', '2'])

    def test_other_sort_modes_keep_their_existing_title_tiebreaker(self):
        self.items = [(title, dict(title=title, id='1')) for title in ['卷2', '卷10']]
        self.view.library.entries = dict(self.items)
        for mode in ('time', 'pages', 'chapters', 'number'):
            self.view.sort_mode = mode
            self.assertEqual(self.keys(), ['卷10', '卷2'], mode)

    def test_numeric_modes_include_favorites_and_every_folder_member(self):
        self.view.sort_facts = {'normal-a': 5, 'normal-b': 2, 'fav-c': 8, 'fav-z': 4}
        for i in range(5):
            key = 'member-' + str(i)
            self.view.library.entries[key] = dict(collection='folder-a')
            self.view.sort_facts[key] = 10 if i == 4 else 1
        self.view.library.entries['member-z'] = dict(collection='folder-z')
        self.view.sort_facts['member-z'] = 6
        for key,item in self.view.library.entries.items():
            item['chapter_count']=self.view.sort_facts[key]
            item['page_count']=self.view.sort_facts[key]*10
        for mode in ('time', 'pages', 'chapters'):
            with self.subTest(mode=mode):
                self.view.sort_mode = mode
                self.view.sort_descending = False
                self.assertEqual(self.keys(), ['folder-a', 'folder-z', 'fav-c', 'fav-z', 'normal-a', 'normal-b'])
                self.view.sort_descending = True
                self.assertEqual(self.keys(), ['folder-z', 'folder-a', 'fav-z', 'fav-c', 'normal-b', 'normal-a'])

    def test_metadata_menu_defaults_to_highest_value_and_toggles(self):
        self.view.window = Mock()
        self.view.sort_button = Mock()
        self.view.sort_button.winfo_rooty.return_value = 10
        self.view.sort_button.winfo_height.return_value = 20
        self.view.busy = False
        self.view.render = Mock()
        self.view.run = lambda load, done: done(load())
        with TemporaryDirectory() as directory, patch('ui_library.tk.Menu') as factory:
            self.items = []
            for key, time, pages, chapters in [('A', 1, 20, 3), ('B', 3, 10, 2), ('C', 2, 30, 1)]:
                path = Path(directory) / key
                path.write_bytes(bytes(40 - pages))
                os.utime(path, (1700000000, 1700000000 + time * 10))
                self.items.append((key, dict(title=key, path=str(path), page_count=pages, chapter_count=chapters)))
            self.view.library.entries = dict(self.items)

            def menu():
                factory.return_value.add_command.reset_mock()
                sort_menu(self.view)
                return {c.kwargs['label']: c.kwargs['command']
                        for c in factory.return_value.add_command.call_args_list}

            for label, expected in [('时间', 'BCA'), ('总页数', 'CAB'), ('章节数', 'ABC')]:
                with self.subTest(label=label):
                    menu()[label]()
                    self.assertEqual(self.keys(), list(expected))
                    menu()[label + '  ↑']()
                    self.assertEqual(self.keys(), list(reversed(expected)))
                    self.assertIn(label + '  ↓', menu())

    def test_empty_and_equal_values_use_name_within_each_group(self):
        self.view.sort_mode = 'pages'
        self.assertEqual(self.keys(), ['folder-a', 'folder-z', 'fav-c', 'fav-z', 'normal-a', 'normal-b'])
        self.items = [pair for pair in self.items if pair[0].startswith('fav')]
        self.assertEqual(self.keys(), ['fav-c', 'fav-z'])

    def test_numbers_are_numeric_with_leading_zero_ties_and_unknowns_last(self):
        self.items=[(title,dict(title=title,id=number)) for title,number in [
            ('ten','10'),('two-z','2'),('two-a','0002'),('zero','0'),
            ('huge','999999999999999999999999'),('missing',''),('invalid','JM2')]]
        self.view.sort_mode='number'
        self.assertEqual(self.keys(),['zero','two-a','two-z','ten','huge','invalid','missing'])
        self.assertEqual(self.items[0][0],'ten')

    def test_numbers_keep_folder_and_favorite_priority(self):
        for index,(_,item) in enumerate(self.items):item['id']=str(10-index)
        self.view.sort_mode='number'
        self.assertEqual(self.keys(),['folder-a','folder-z','fav-c','fav-z','normal-a','normal-b'])
        self.items[5][1]['id']=''
        self.assertEqual(self.keys(),['folder-a','folder-z','fav-z','fav-c','normal-a','normal-b'])

    def test_number_menu_toggles_and_resets_when_switching(self):
        self.items = [(i, dict(title=i, id=i)) for i in ('10', '2', 'invalid')]
        self.view.window=Mock();self.view.sort_button=Mock();self.view.busy=False
        self.view.sort_button.winfo_rooty.return_value=10
        self.view.sort_button.winfo_height.return_value=20
        self.view.render=Mock();self.view.run=Mock()
        with patch('ui_library.tk.Menu') as factory:
            sort_menu(self.view)
            item=next(c.kwargs for c in factory.return_value.add_command.call_args_list if c.kwargs['label']=='序号')
            item['command']()
            self.assertEqual(self.keys(), ['2', '10', 'invalid'])
            item['command']()
            self.assertEqual(self.keys(), ['10', '2', 'invalid'])
            sort_menu(self.view)
            labels = [c.kwargs['label'] for c in factory.return_value.add_command.call_args_list[-6:]]
            self.assertEqual(labels, ['名称', '时间', '总页数', '章节数', '序号  ↓', '阅读顺序'])
            factory.return_value.add_command.call_args_list[-6].kwargs['command']()
            self.assertFalse(self.view.sort_descending)
            self.assertEqual(self.view.sort_mode,'name')
        self.view.run.assert_not_called()

    def test_pinyin_names_apply_inside_all_groups_and_metadata_ties(self):
        self.items = [(str(i), dict(title=title, favorite=group==1,
                                  format='collection' if group==0 else 'images'))
                      for i, (group, title) in enumerate([
                          (2, '安白'), (1, '白安'), (0, '白安'),
                          (2, '安阿'), (1, '安阿'), (0, '安阿')])]
        for mode in ('name', 'reading', 'pages', 'time', 'chapters'):
            with self.subTest(mode=mode):
                self.view.sort_mode = mode
                self.view.library.entries = {}
                self.assertEqual(self.keys(), ['5', '2', '4', '1', '3', '0'])

    def test_selecting_same_mode_twice_restores_ascending(self):
        self.view.window = Mock()
        self.view.sort_button = Mock()
        self.view.sort_button.winfo_rooty.return_value = 10
        self.view.sort_button.winfo_height.return_value = 20
        self.view.busy = False
        self.view.render = Mock()
        with patch('ui_library.tk.Menu') as factory:
            sort_menu(self.view)
            choose = factory.return_value.add_command.call_args_list[0].kwargs['command']
            choose()
            first = self.keys()
            choose()
            self.assertEqual(first, ['folder-z', 'folder-a', 'fav-z', 'fav-c', 'normal-b', 'normal-a'])
            self.assertEqual(self.keys(), ['folder-a', 'folder-z', 'fav-c', 'fav-z', 'normal-a', 'normal-b'])

    def test_page_and_chapter_menus_use_persisted_counts_without_background_loading(self):
        self.view.window=Mock();self.view.sort_button=Mock();self.view.busy=False
        self.view.sort_button.winfo_rooty.return_value=10
        self.view.sort_button.winfo_height.return_value=20
        self.view.render=Mock();self.view.run=Mock()
        with patch('ui_library.tk.Menu') as factory, patch('reader.ReaderSource',side_effect=AssertionError('sort opened a comic')):
            sort_menu(self.view)
            for index in (2,3):
                choose=factory.return_value.add_command.call_args_list[index].kwargs['command']
                for _ in range(3):choose()
        self.assertEqual(self.view.sort_mode,'chapters')
        self.view.run.assert_not_called()
        self.assertEqual(self.view.render.call_count,6)
