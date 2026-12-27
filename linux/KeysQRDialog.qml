import QtQuick 2.15
import QtQuick.Controls 2.15
import QtQuick.Window 2.15

ApplicationWindow {
    id: root
    objectName: "pairingDialog"
    title: qsTr("Magic Cloud Keys QR Code")
    flags: Qt.Dialog
    modality: Qt.WindowModal
    width: Math.min(Screen.desktopAvailableWidth, 340)
    height: Math.min(Screen.desktopAvailableHeight, notice.implicitHeight + 300 + panel.spacing + 32 + footer.height)
    minimumWidth: Math.min(Screen.desktopAvailableWidth, 260)
    minimumHeight: Math.min(Screen.desktopAvailableHeight, 210)

    // Closing and immediately reopening a native window can coalesce visibility
    // notifications. Never reuse the image from a previous pairing.
    function showCode() {
        code.source = ""
        code.source = "image://qrcode/current"
        show()
    }
    onClosing: code.source = ""
    onVisibleChanged: if (!visible) code.source = ""

    footer: Button {
        objectName: "closePairing"
        height: Math.max(40, implicitHeight)
        flat: true
        text: qsTr("Close")
        onClicked: root.close()
        Keys.onEscapePressed: root.close()
    }

    ScrollView {
        id: scroll
        anchors.fill: parent
        anchors.margins: 16
        clip: true
        contentWidth: availableWidth
        focus: true
        Keys.onEscapePressed: root.close()

        Column {
            id: panel
            width: scroll.availableWidth
            spacing: 12

            Label {
                id: notice
                objectName: "pairingNotice"
                width: parent.width
                text: qsTr("This code contains private pairing data. Scan it only with a trusted device you own.")
                wrapMode: Text.Wrap
            }

            Rectangle {
                width: Math.min(parent.width, 300, Math.max(180, scroll.availableHeight - notice.height - panel.spacing))
                anchors.horizontalCenter: parent.horizontalCenter
                height: width
                // Keep a white border around all four sides even on dark desktops.
                color: code.status === Image.Ready ? "white" : "transparent"

                Image {
                    id: code
                    objectName: "pairingImage"
                    anchors.centerIn: parent
                    width: Math.floor(parent.width * 0.84)
                    height: width
                    fillMode: Image.PreserveAspectFit
                    cache: false
                    smooth: false
                    Accessible.name: root.title
                }

                Label {
                    anchors.centerIn: parent
                    width: parent.width - 16
                    horizontalAlignment: Text.AlignHCenter
                    wrapMode: Text.Wrap
                    visible: code.status === Image.Error
                    text: qsTr("Could not create the QR code.")
                }
            }
        }
    }
}
