pragma ComponentBehavior: Bound

import QtQuick 2.15
import QtQuick.Controls 2.15
import QtQuick.Layouts 1.15

Control {
    id: root
    required property var model
    required property color foreground
    property int currentIndex: 0
    // Keep the reported selection and number shortcuts in their original slots.
    property int firstSelectable: 0
    signal activated(int index)

    // Some platform palettes use black on a dark blue highlight. Respect
    // the theme when it meets the 4.5:1 contrast target for small text.
    function luminance(c: color): real {
        function linear(x) {
            return x <= 0.04045 ? x / 12.92 : Math.pow((x + 0.055) / 1.055, 2.4)
        }
        return 0.2126 * linear(c.r) + 0.7152 * linear(c.g) + 0.0722 * linear(c.b)
    }
    readonly property color selectedText: {
        const fg = luminance(palette.highlightedText) + 0.05
        const bg = luminance(palette.highlight) + 0.05
        if (Math.max(fg, bg) / Math.min(fg, bg) >= 4.5)
            return palette.highlightedText
        return (1.05 / bg > bg / 0.05) ? "white" : "black"
    }

    FontMetrics { id: metrics; font: root.font }
    readonly property bool singleRow: {
        let width = (model.length - 1) * 4
        for (let item of model)
            width += Math.ceil(metrics.advanceWidth(item)) + 20
        return width <= availableWidth
    }

    padding: 4
    implicitHeight: implicitContentHeight + topPadding + bottomPadding
    focusPolicy: Qt.StrongFocus
    activeFocusOnTab: true
    Accessible.role: Accessible.Grouping
    Accessible.name: currentIndex >= 0 && currentIndex < model.length ? model[currentIndex] : ""

    background: Rectangle {
        radius: root.singleRow ? height / 2 : 14
        color: Qt.rgba(root.foreground.r, root.foreground.g, root.foreground.b, 0.08)
        border.width: root.activeFocus ? 1 : 0
        border.color: root.palette.highlight
    }

    contentItem: GridLayout {
        id: grid
        columns: root.singleRow ? root.model.length : root.model.length === 4 ? 2 : 1
        columnSpacing: 4
        rowSpacing: 4

        Repeater {
            model: root.model
            delegate: Button {
                id: segment
                required property int index
                required property string modelData
                readonly property bool selected: root.currentIndex === index
                enabled: index >= root.firstSelectable
                opacity: enabled || selected ? 1 : 0.5
                text: modelData
                objectName: "noiseMode" + index
                focusPolicy: Qt.NoFocus
                font: root.font
                Accessible.role: Accessible.RadioButton
                Accessible.checked: selected
                padding: 4
                topInset: 0
                bottomInset: 0
                Layout.fillWidth: true
                Layout.fillHeight: true
                Layout.minimumWidth: 0
                Layout.preferredWidth: root.singleRow ? Math.ceil(metrics.advanceWidth(text)) + 20 : 1
                implicitHeight: Math.max(30, implicitContentHeight + topPadding + bottomPadding)

                contentItem: Text {
                    text: segment.text
                    font: root.font
                    color: segment.selected ? root.selectedText : root.foreground
                    horizontalAlignment: Text.AlignHCenter
                    verticalAlignment: Text.AlignVCenter
                    wrapMode: Text.Wrap
                }

                background: Rectangle {
                    radius: root.singleRow ? height / 2 : 10
                    color: segment.selected ? root.palette.highlight
                         : segment.hovered ? Qt.rgba(root.foreground.r, root.foreground.g, root.foreground.b, 0.1)
                         : "transparent"
                }

                onClicked: {
                    root.forceActiveFocus(Qt.MouseFocusReason)
                    if (enabled && !selected)
                        root.activated(index)
                }
            }
        }
    }

    Keys.onPressed: event => {
        const key = event.key
        let target
        if (key === Qt.Key_Left || key === Qt.Key_Right) {
            const forward = (key === Qt.Key_Right) !== root.mirrored
            target = root.currentIndex < 0 ? (forward ? root.firstSelectable : root.model.length - 1)
                                         : root.currentIndex + (forward ? 1 : -1)
        } else if (!root.singleRow && (key === Qt.Key_Up || key === Qt.Key_Down)) {
            const down = key === Qt.Key_Down
            target = root.currentIndex < 0 ? (down ? root.firstSelectable : root.model.length - 1)
                                         : root.currentIndex + (down ? grid.columns : -grid.columns)
        } else if (key === Qt.Key_Home || key === Qt.Key_End) {
            target = key === Qt.Key_Home ? root.firstSelectable : root.model.length - 1
        } else if (key >= Qt.Key_1 && key <= Qt.Key_9) {
            target = key - Qt.Key_1
        } else {
            return
        }
        if (target >= 0 && target < root.model.length) {
            event.accepted = true
            if (target >= root.firstSelectable && target !== root.currentIndex)
                root.activated(target)
        }
    }
}
