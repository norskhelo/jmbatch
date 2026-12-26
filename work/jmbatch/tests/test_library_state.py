import tempfile
import tkinter as tk
import unittest
from unittest.mock import patch
from library_state_checks import check_library_state


class LibraryStateTest(unittest.TestCase):
    def test_read_return_refresh_and_favorites_retain_library_state(self):
        root = tk.Tk()
        root.withdraw()

        class BackgroundWindow(tk.Toplevel):
            def __init__(self, *args, **kwargs):
                super().__init__(*args, **kwargs)
                self.attributes('-alpha', 0)

            def focus_force(self):
                pass

        try:
            with tempfile.TemporaryDirectory() as directory, patch.object(tk, 'Toplevel', BackgroundWindow):
                check_library_state(root, directory)
        finally:
            root.destroy()
