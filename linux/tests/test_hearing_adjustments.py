"""Run with QT_QPA_PLATFORM=offscreen. No hardware or real profiles are used."""

import importlib.util
import os
from pathlib import Path
from threading import Event, get_ident
import time
import unittest
from unittest.mock import patch

from PyQt5.QtCore import Qt, QTimer
from PyQt5.QtTest import QTest
from PyQt5.QtWidgets import QApplication, QDialogButtonBox, QMessageBox, QTableWidget

from test_hearing_profile import ACK, ADDRESS, READ, WRITE, Peer, response, sample
from hearing_profile import BOOST, CHANNEL_SIZE, GAIN, REDUCTION, TONE, ProfileChanged, UnverifiedWrite

spec = importlib.util.spec_from_file_location(
    "hearing_adjustments", Path(__file__).resolve().parents[1] / "hearing-aid-adjustments.py"
)
ui = importlib.util.module_from_spec(spec)
spec.loader.exec_module(ui)


class MemoryDevice:
    def __init__(self):
        self.current = sample()
        self.operations = []
        self.thread_ids = []
        self.gate = Event()
        self.gate.set()
        self.failure = None

    def exchange(self, address, change):
        self.thread_ids.append(get_ident())
        self.operations.append((address, change))
        if not self.gate.wait(2):
            raise TimeoutError()
        if self.failure:
            raise self.failure
        if change is not None:
            if change.original != self.current:
                raise ProfileChanged()
            self.current = change.proposed
        return self.current


def snapshot(widget, name):
    folder = os.getenv("LIBREPODS_HEARING_SCREENSHOTS")
    if folder:
        widget.grab().save(str(Path(folder) / (name + ".png")))


class HearingEditorTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.app = QApplication.instance() or QApplication(["profile-editor-test"])
        cls.app.setQuitOnLastWindowClosed(False)

    def setUp(self):
        self.peer = MemoryDevice()
        self.dialogs = []
        self.window = ui.HearingAidApp(ADDRESS, self.peer.exchange)
        self.window.show()
        self.wait()
        self.inputs = self.window.inputs

    def tearDown(self):
        self.peer.gate.set()
        self.wait()
        with patch.object(QMessageBox, "question", return_value=QMessageBox.Discard):
            self.window.close()
        self.window.deleteLater()
        self.app.processEvents()

    def wait(self):
        until = time.monotonic() + 3.0
        while self.window.pending is not None and time.monotonic() < until:
            QTest.qWait(10)
        self.assertIsNone(self.window.pending)
        self.app.processEvents()

    def open_review(self, action):
        def inspect():
            dialog = self.app.activeModalWidget()
            if dialog is None:
                return
            table = dialog.findChild(QTableWidget)
            buttons = dialog.findChild(QDialogButtonBox)
            if table is None or buttons is None:
                dialog.reject()
                return
            self.dialogs.append([
                [table.item(r, c).text() for c in range(3)] for r in range(table.rowCount())
            ])
            snapshot(dialog, "review")
            if action == "enter":
                QTest.keyClick(dialog, Qt.Key_Return)
            else:
                buttons.button(action).click()

        QTimer.singleShot(10, inspect)
        self.window.review_button.click()

    def test_open_reload_and_discard_never_write_even_after_the_old_debounce(self):
        self.assertEqual(len(self.inputs), 24)
        self.assertAlmostEqual(float(self.inputs[0].text()), 13.123, places=3)
        self.assertAlmostEqual(float(self.inputs[CHANNEL_SIZE].text()), 27.755, places=3)
        self.assertFalse(self.inputs[BOOST].isChecked())
        self.assertTrue(self.inputs[BOOST + CHANNEL_SIZE].isChecked())
        self.assertEqual(self.inputs[GAIN].value(), -51)
        self.assertEqual(self.inputs[CHANNEL_SIZE + GAIN].value(), 82)
        self.assertEqual(self.window.percentages[TONE].text(), "12.5%")
        self.assertFalse(self.window.review_button.isEnabled())
        snapshot(self.window, "adjustments")
        self.window.tabs.setCurrentIndex(1)
        self.app.processEvents()
        snapshot(self.window, "audiogram")
        self.inputs[0].setText("21.3")
        self.inputs[TONE].setValue(46)
        self.window.revert_button.click()
        self.window.read_button.click()
        self.wait()
        QTest.qWait(300)
        self.assertEqual(self.peer.operations, [(ADDRESS, None)] * 2)
        self.assertNotIn(get_ident(), self.peer.thread_ids)
        self.assertEqual(self.peer.current, sample())
        self.assertFalse(self.window.review_button.isEnabled())
        self.assertEqual(self.window.percentages[TONE].text(), "12.5%")

    def test_full_editor_uses_read_only_packets_until_approved_and_blocks_failed_readback(self):
        self.window.close()
        self.window.deleteLater()
        initial = sample()
        edited = initial.edit({0: 7.5})
        load = Peer(response(initial))
        failed = Peer(response(initial), ACK, response(initial))
        refresh = Peer(response(edited))
        with patch("hearing_profile.socket.socket", side_effect=[load, failed, refresh]) as sockets:
            self.window = ui.HearingAidApp(ADDRESS)
            self.window.show()
            self.wait()
            self.assertEqual(load.sent, [READ])
            self.window.inputs[0].setText("7.5")
            QTest.qWait(180)
            self.open_review(QDialogButtonBox.Cancel)
            self.assertEqual(sockets.call_count, 1)
            self.open_review(QDialogButtonBox.Save)
            self.wait()
            self.assertEqual(failed.sent, [READ, WRITE + edited.raw, READ])
            self.assertIn("verify", self.window.status.text())
            self.assertFalse(self.window.review_button.isEnabled())
            self.window.read_button.click()
            self.wait()
            self.assertEqual(refresh.sent, [READ])
            self.assertTrue(load.closed and failed.closed and refresh.closed)
            self.assertEqual(self.window.inputs[0].text(), "7.5")
            self.assertFalse(self.window.review_button.isEnabled())

    def test_incomplete_initial_read_never_enables_a_default_profile(self):
        self.window.close()
        self.window.deleteLater()
        first = Peer(b"\x0b" + sample().raw[:103])
        second = Peer(response(sample()))
        with patch("hearing_profile.socket.socket", side_effect=[first, second]) as sockets:
            self.window = ui.HearingAidApp(ADDRESS)
            self.window.show()
            self.wait()
            self.assertIsNone(self.window.profile)
            self.assertFalse(self.window.tabs.isEnabled())
            self.assertFalse(self.window.review_button.isEnabled())
            self.window.review()
            self.assertEqual(sockets.call_count, 1)
            self.window.read_button.click()
            self.wait()
            self.assertEqual(sockets.call_count, 2)
            self.assertEqual(first.sent, second.sent)
            self.assertEqual(first.sent, [READ])
            self.assertTrue(self.window.tabs.isEnabled())

    def test_invalid_partial_and_cancelled_changes_never_leave_the_editor(self):
        self.inputs[TONE].setValue(0)
        for text in ("", "-", "2,", "-0.1", "100.1", "inf", "abc"):
            self.inputs[0].setText(text)
            self.assertFalse(self.window.review_button.isEnabled())
            self.assertIn("Left", self.window.status.text())
        self.inputs[0].setText("19,25")
        self.assertTrue(self.window.review_button.isEnabled())
        self.open_review(QDialogButtonBox.Cancel)
        self.open_review("enter")
        self.assertEqual(len(self.dialogs), 2)
        self.assertEqual(self.peer.operations, [(ADDRESS, None)])
        self.assertEqual(self.inputs[0].text(), "19,25")
        with patch.object(QMessageBox, "question", return_value=QMessageBox.Cancel):
            self.window.read_button.click()
            self.window.close()
        self.assertTrue(self.window.isVisible())
        self.assertEqual(self.peer.operations, [(ADDRESS, None)])

    def test_confirm_only_the_fields_shown_and_keep_the_other_ear_byte_exact(self):
        self.inputs[BOOST].click()
        self.inputs[REDUCTION].setValue(12)
        self.inputs[0].setText("8,5")
        self.open_review(QDialogButtonBox.Save)
        self.wait()
        self.assertEqual(len(self.peer.operations), 2)
        self.assertEqual(self.peer.operations[-1][1].fields, (0, BOOST, REDUCTION))
        self.assertEqual(self.dialogs, [[
            ["Left · 250 Hz", "13.123 dB HL", "8.5 dB HL"],
            ["Left · Conversation boost", "Off", "On"],
            ["Left · Noise reduction", "50%", "12%"],
        ]])
        self.assertEqual(self.peer.current.raw[52:], sample().raw[52:])
        self.assertEqual(self.peer.current.raw[8:44], sample().raw[8:44])
        self.assertFalse(self.window.review_button.isEnabled())
        self.assertIn("returned", self.window.status.text())

    def test_changed_or_uncertain_results_block_another_save_until_fresh_read(self):
        for error in (ProfileChanged(), UnverifiedWrite(), OSError("private"), ValueError("private")):
            self.inputs[CHANNEL_SIZE + TONE].setValue(-25)
            self.peer.failure = error
            with patch.object(ui, "review_changes", return_value=True):
                self.window.review_button.click()
            self.wait()
            self.assertFalse(self.window.review_button.isEnabled())
            self.assertFalse(self.window.tabs.isEnabled())
            self.assertTrue(self.window.read_button.isEnabled())
            self.assertNotIn("private", self.window.status.text())
            self.assertNotIn("you saved", self.window.status.text())
            self.peer.failure = None
            self.window.read_button.click()
            self.wait()
            self.assertTrue(self.window.tabs.isEnabled())
            self.assertEqual(self.peer.current, sample())

    def test_rapid_submissions_close_and_reload_cannot_start_overlapping_workers(self):
        self.peer.gate.clear()
        self.inputs[CHANNEL_SIZE].setText("18")
        with patch.object(ui, "review_changes", return_value=True):
            self.window.review_button.click()
            self.assertFalse(self.window.tabs.isEnabled())
            for _ in range(30):
                self.window.review()
                self.window.reload()
        self.window.close()
        self.assertTrue(self.window.isVisible())
        self.peer.gate.set()
        self.wait()
        self.assertFalse(self.window.isVisible())
        self.assertEqual(len(self.peer.operations), 2)
        self.assertEqual(self.peer.operations[1][1].fields, (CHANNEL_SIZE,))


if __name__ == "__main__":
    unittest.main()
