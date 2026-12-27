"""Explicitly review hearing profile changes on a paired device."""

import signal
import sys

from PyQt5.QtCore import Qt, QThread, QTimer, pyqtSlot
from PyQt5.QtWidgets import (
    QAbstractItemView, QApplication, QCheckBox, QDialog, QDialogButtonBox,
    QGridLayout, QHBoxLayout, QHeaderView, QLabel, QLineEdit, QMessageBox,
    QPushButton, QScrollArea, QSlider, QTabWidget, QTableWidget,
    QTableWidgetItem, QVBoxLayout, QWidget,
)

from hearing_profile import (
    BOOST, CHANNEL_SIZE, FREQUENCIES, GAIN, REDUCTION, TONE, Change,
    ProfileChanged, UnverifiedWrite, device_address, display_number, exchange, parse_band,
)


SIDES = ("Left", "Right")
NAMES = tuple(f"{hz:,} Hz" for hz in FREQUENCIES) + (
    "Amplification", "Tone", "Conversation boost", "Noise reduction",
)


def field_label(index):
    side, kind = divmod(index, CHANNEL_SIZE)
    return f"{SIDES[side]} · {NAMES[kind]}"


def format_value(index, value):
    kind = index % CHANNEL_SIZE
    if kind < GAIN:
        return f"{display_number(value)} dB HL"
    if kind == BOOST:
        return "On" if value else "Off"
    return f"{display_number(value, 100)}%"


class ProfileRequest(QThread):
    """One bounded exchange off the GUI thread. Only the finished signal updates the form."""

    def __init__(self, parent, operation, address, change):
        super().__init__(parent)
        self.operation = operation
        self.address = address
        self.change = change
        self.profile = None
        self.message = "Read the device again before editing."

    def run(self):
        try:
            self.profile = self.operation(self.address, self.change)
        except ProfileChanged:
            self.message = "The profile changed on the device. Nothing was sent. Read it again."
        except UnverifiedWrite:
            self.message = "Could not verify the write. Read the device again to check what changed."
        except ValueError:
            self.message = "Unsupported or incomplete profile. No changes were sent."
        except (OSError, AttributeError):
            self.message = "Could not read the device. Check the connection and try again."
        else:
            self.message = (
                "The device returned the changes you saved."
                if self.change else "Profile loaded. Edits stay here until you review and save them."
            )


def review_changes(parent, change, device):
    dialog = QDialog(parent)
    dialog.setWindowTitle("Review changes")
    layout = QVBoxLayout(dialog)
    notice = QLabel(
        f"Save these changes to the headphones ending in {device}? "
        "This replaces the values shown below. Check both ears before saving."
    )
    notice.setWordWrap(True)
    layout.addWidget(notice)

    table = QTableWidget(len(change.fields), 3)
    table.setHorizontalHeaderLabels(["Setting", "On device", "New value"])
    table.verticalHeader().hide()
    table.setEditTriggers(QAbstractItemView.NoEditTriggers)
    for row, index in enumerate(change.fields):
        items = (
            field_label(index),
            format_value(index, change.original.values[index]),
            format_value(index, change.proposed.values[index]),
        )
        for column, text in enumerate(items):
            table.setItem(row, column, QTableWidgetItem(text))
    table.horizontalHeader().setSectionResizeMode(QHeaderView.Stretch)
    table.horizontalHeader().setSectionResizeMode(0, QHeaderView.ResizeToContents)
    table.setAlternatingRowColors(True)
    table.setSelectionBehavior(QAbstractItemView.SelectRows)
    table.setShowGrid(False)
    layout.addWidget(table)
    buttons = QDialogButtonBox(QDialogButtonBox.Save | QDialogButtonBox.Cancel)
    buttons.button(QDialogButtonBox.Save).setText("Save to device")
    buttons.button(QDialogButtonBox.Save).setAutoDefault(False)
    buttons.button(QDialogButtonBox.Cancel).setDefault(True)
    buttons.button(QDialogButtonBox.Cancel).setFocus()
    buttons.rejected.connect(dialog.reject)
    buttons.accepted.connect(dialog.accept)
    layout.addWidget(buttons)
    dialog.resize(600, min(490, 168 + 32 * len(change.fields)))
    try:
        return dialog.exec() == QDialog.Accepted
    finally:
        dialog.deleteLater()


class HearingAidApp(QWidget):
    def __init__(self, address, operation=exchange):
        super().__init__()
        self.address = device_address(address)
        self.device = self.address[-5:]
        self.operation = operation
        self.profile = None
        self.inputs = {}
        self.percentages = {}
        self.original = {}
        self.pending = None
        self.closing = False
        self._setup()
        self._request()

    def _setup(self):
        self.setWindowTitle("LibrePods · Hearing aid adjustments")
        self.resize(650, min(632, self.screen().availableGeometry().height() - 70))
        layout = QVBoxLayout(self)
        layout.setContentsMargins(18, 16, 18, 16)
        layout.setSpacing(12)
        heading = QHBoxLayout()
        title = QLabel("Hearing aid adjustments")
        font = title.font()
        font.setBold(True)
        font.setPointSizeF(font.pointSizeF() * 1.35)
        title.setFont(font)
        heading.addWidget(title)
        heading.addStretch()
        heading.addWidget(QLabel(f"Device ending in {self.device}"))
        layout.addLayout(heading)
        self.tabs = QTabWidget()
        self._tab("Adjustments", [GAIN, TONE, REDUCTION, BOOST],
                  "Adjust left and right amplification separately to change the balance.")
        self._tab("Audiogram", range(8),
                  "Enter existing test results in dB HL from 0 to 100. This tool does not test your hearing.")
        layout.addWidget(self.tabs, 1)

        self.status = QLabel()
        self.status.setWordWrap(True)
        self.status.setMinimumHeight(self.fontMetrics().lineSpacing() * 2)
        self.status.setTextFormat(Qt.PlainText)
        layout.addWidget(self.status)

        actions = QHBoxLayout()
        self.read_button = QPushButton("Read again")
        self.read_button.clicked.connect(self.reload)
        self.revert_button = QPushButton("Discard edits")
        self.revert_button.clicked.connect(self.revert)
        self.review_button = QPushButton("Review changes…")
        self.review_button.clicked.connect(self.review)
        for button in (self.read_button, self.revert_button, self.review_button):
            button.setMinimumHeight(self.fontMetrics().height() + 16)
            button.setMinimumWidth(button.sizeHint().width() + 16)
        actions.addWidget(self.read_button)
        actions.addStretch()
        actions.addWidget(self.revert_button)
        actions.addWidget(self.review_button)
        layout.addLayout(actions)

    def _tab(self, title, kinds, description):
        content = QWidget()
        page = QVBoxLayout(content)
        page.setContentsMargins(16, 12, 16, 12)
        page.setSpacing(12)
        hint = QLabel(description)
        hint.setWordWrap(True)
        page.addWidget(hint)
        grid = QGridLayout()
        grid.setHorizontalSpacing(20)
        grid.setVerticalSpacing(8 if len(kinds) == 8 else 20)
        for side, name in enumerate(SIDES):
            label = QLabel(name)
            font = label.font()
            font.setBold(True)
            label.setFont(font)
            grid.addWidget(label, 0, side + 1)
            grid.setColumnStretch(side + 1, 1)
        for row, kind in enumerate(kinds, 1):
            grid.addWidget(QLabel(NAMES[kind]), row, 0)
            for side in range(2):
                index = kind + side * CHANNEL_SIZE
                if kind < GAIN:
                    control = QLineEdit()
                    control.setMaxLength(24)
                    control.textChanged.connect(self.edited)
                    grid.addWidget(control, row, side + 1)
                elif kind == BOOST:
                    control = QCheckBox("Enabled")
                    control.toggled.connect(self.edited)
                    grid.addWidget(control, row, side + 1)
                else:
                    control = QSlider(Qt.Horizontal)
                    control.setRange(0 if kind == REDUCTION else -100, 100)
                    number = self.percentages[index] = QLabel()
                    number.setAlignment(Qt.AlignRight | Qt.AlignVCenter)
                    number.setMinimumWidth(self.fontMetrics().horizontalAdvance("−100.0%"))
                    control.valueChanged.connect(lambda value, output=number: output.setText(f"{value}%"))
                    number.setText("0%")
                    control.valueChanged.connect(self.edited)
                    pair = QHBoxLayout()
                    pair.addWidget(control, 1)
                    pair.addWidget(number)
                    grid.addLayout(pair, row, side + 1)
                control.setAccessibleName(field_label(index))
                self.inputs[index] = control
        page.addLayout(grid)
        page.addStretch()
        scroll = QScrollArea()
        scroll.setWidgetResizable(True)
        scroll.setWidget(content)
        self.tabs.addTab(scroll, title)


    def _request(self, change=None):
        if self.pending is not None:
            return
        self.pending = ProfileRequest(self, self.operation, self.address, change)
        self.pending.finished.connect(self._finished)
        self._enable(False)
        self.status.setText("Checking and saving changes…" if change else "Reading the device…")
        self.pending.start()

    def _enable(self, ready):
        self.read_button.setEnabled(self.pending is None)
        self.tabs.setEnabled(ready)
        self.revert_button.setEnabled(False)
        self.review_button.setEnabled(False)

    @pyqtSlot()
    def _finished(self):
        done = self.pending
        self.pending = None
        done.deleteLater()
        self._enable(done.profile is not None)
        self.profile = done.profile
        if self.profile is not None:
            self.revert()
        self.status.setText(done.message)
        if self.closing:
            self.closing = False
            if not done.change or done.profile is not None:
                self.close()

    @staticmethod
    def _value(control):
        if isinstance(control, QLineEdit):
            return control.text().strip()
        if isinstance(control, QCheckBox):
            return control.isChecked()
        return control.value()

    def revert(self):
        if self.profile is None or self.pending is not None:
            return
        # Ignore the same signals that user edits would emit. No widget
        # callback ever starts an exchange.
        self.original.clear()
        for index, control in self.inputs.items():
            value = self.profile.values[index]
            if isinstance(control, QLineEdit):
                control.setText(display_number(value))
            elif isinstance(control, QCheckBox):
                control.setChecked(bool(value))
            else:
                control.setValue(round(value * 100))
                self.percentages[index].setText(format_value(index, value))
        self.original = {i: self._value(widget) for i, widget in self.inputs.items()}
        self.edited()

    def _patch(self):
        changes = {}
        for index, control in self.inputs.items():
            value = self._value(control)
            if value == self.original[index]:
                continue
            if isinstance(control, QLineEdit):
                try:
                    value = parse_band(value)
                except ValueError as error:
                    raise ValueError(f"{field_label(index)}. {error}") from error
            elif isinstance(control, QSlider):
                value /= 100
            changes[index] = value
        return changes

    def _change(self):
        patch = self._patch()
        self.revert_button.setEnabled(bool(patch))
        updated = self.profile.edit(patch)
        return Change(self.profile, updated) if updated != self.profile else None

    @pyqtSlot()
    def edited(self):
        if not self.original or self.profile is None or self.pending is not None:
            return
        for index, number in self.percentages.items():
            if self.inputs[index].value() == self.original[index]:
                number.setText(format_value(index, self.profile.values[index]))
        self.review_button.setEnabled(False)
        try:
            change = self._change()
        except ValueError as error:
            self.revert_button.setEnabled(True)
            self.status.setText(str(error))
            return
        if change is None:
            self.status.setText("No changes to save.")
        else:
            count = len(change.fields)
            self.status.setText("1 unsaved change." if count == 1 else f"{count} unsaved changes.")
            self.review_button.setEnabled(True)

    def _discard(self):
        return not self.revert_button.isEnabled() or QMessageBox.question(
            self, "Discard edits?", "This will discard your unsaved changes.",
            QMessageBox.Discard | QMessageBox.Cancel, QMessageBox.Cancel,
        ) == QMessageBox.Discard

    def reload(self):
        if self.pending is None and self._discard():
            self._request()

    def review(self):
        if self.pending is not None or not self.review_button.isEnabled():
            return
        try:
            change = self._change()
        except ValueError:
            self.edited()
            return
        if change and review_changes(self, change, self.device):
            self._request(change)

    def closeEvent(self, event):
        if self.pending is not None:
            # The bounded exchange must finish before destroying its QThread.
            self.closing = True
            self.status.setText("Closing when the current request finishes…")
            event.ignore()
        elif self._discard():
            event.accept()
        else:
            event.ignore()


def main(argv):
    if len(argv) != 2:
        print("Usage: python3 hearing-aid-adjustments.py <MAC_ADDRESS>", file=sys.stderr)
        return 1
    try:
        address = device_address(argv[1])
    except ValueError as error:
        print(error, file=sys.stderr)
        return 1

    app = QApplication(argv[:1])
    window = HearingAidApp(address)
    signal.signal(signal.SIGINT, lambda *_: window.close())
    # Give Python a turn to handle Ctrl+C even when no widget is active.
    timer = QTimer()
    timer.timeout.connect(lambda: None)
    timer.start(500)
    window.show()
    return app.exec()


if __name__ == "__main__":
    sys.exit(main(sys.argv))
