import QtQuick
import QtQuick.Controls
import Quickshell.Io

// Drop LibrePods {} into a Quickshell bar. Override executable if needed.
ToolButton {
    id: root
    property string executable: "librepods-ctl"
    property var status: ({})
    readonly property bool nearby: status["class"] === "nearby"

    text: status.text ? (nearby ? "≈ " : "") + status.text : ""
    visible: text.length > 0
    hoverEnabled: true
    Accessible.name: status.tooltip || text
    ToolTip.text: status.tooltip || ""
    ToolTip.visible: visible && (hovered || visualFocus)
    onClicked: openWindow.running = true

    Process {
        id: stream
        command: [root.executable, "status", "--waybar", "--watch"]
        running: true
        stdout: SplitParser {
            onRead: data => {
                try {
                    root.status = JSON.parse(data) || {}
                } catch (error) {
                    root.status = {}
                }
            }
        }
        onExited: {
            root.status = {}
            retry.restart()
        }
    }

    Timer {
        id: retry
        interval: 5000
        onTriggered: stream.running = true
    }

    Process {
        id: openWindow
        command: [root.executable, "show"]
    }
}
