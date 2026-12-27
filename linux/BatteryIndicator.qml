import QtQuick 2.15
import QtQuick.Controls 2.15
import QtQuick.Layouts 1.15
import QtQuick.Window 2.15

Column {
    id: root
    required property int batteryLevel
    required property bool isCharging
    required property string partName
    property string indicator: ""
    readonly property color foreground: percentage.color
    readonly property color outline: Qt.rgba(foreground.r, foreground.g, foreground.b, 0.48)
    readonly property color levelColor: isCharging || batteryLevel > 50 ? "#30D158"
                                              : batteryLevel <= 20 ? "#FF453A" : "#FFD60A"
    readonly property bool onScreen: visible && Window.window !== null && Window.window.visible
                                     && Window.window.visibility !== Window.Minimized
    spacing: 7
    Accessible.role: Accessible.StaticText
    Accessible.name: partName + ", " + percentage.text
                     + (isCharging ? ", " + qsTranslate("TrayIconManager", "Charging") : "")

    Item {
        width: 32
        height: 16
        anchors.horizontalCenter: parent.horizontalCenter

        Rectangle {
            id: body
            width: parent.width - 2
            height: parent.height
            radius: 3
            color: "transparent"
            border.width: 1.5
            border.color: root.outline

            Rectangle {
                width: (body.width - 4) * root.batteryLevel / 100
                height: body.height - 4
                anchors.left: parent.left
                anchors.leftMargin: 2
                anchors.verticalCenter: parent.verticalCenter
                radius: 1.5
                color: root.levelColor

                Behavior on width {
                    enabled: root.onScreen
                    NumberAnimation { duration: 240; easing.type: Easing.OutCubic }
                }
            }
        }

        Rectangle {
            width: 2
            height: 8
            radius: 1
            color: root.outline
            anchors.left: body.right
            anchors.verticalCenter: body.verticalCenter
        }

        // Keep charging legible without a permanent animation in the tray.
        Canvas {
            visible: root.isCharging
            width: 14
            height: 14
            anchors.centerIn: body
            property color ink: root.foreground
            onInkChanged: requestPaint()
            onPaint: {
                const ctx = getContext("2d")
                ctx.reset()
                ctx.fillStyle = ink
                ctx.strokeStyle = ink.hslLightness > 0.5 ? "#181818" : "#ffffff"
                ctx.lineWidth = 1.6
                ctx.lineJoin = "round"
                ctx.beginPath()
                ctx.moveTo(7, 1)
                ctx.lineTo(3, 8)
                ctx.lineTo(6, 8)
                ctx.lineTo(5, 13)
                ctx.lineTo(11, 6)
                ctx.lineTo(8, 6)
                ctx.lineTo(9, 1)
                ctx.closePath()
                ctx.stroke()
                ctx.fill()
            }
        }
    }

    RowLayout {
        anchors.horizontalCenter: parent.horizontalCenter
        width: Math.min(implicitWidth, root.width)
        spacing: 4

        Rectangle {
            visible: root.indicator !== ""
            Layout.preferredWidth: Math.max(16, percentage.implicitHeight)
            Layout.preferredHeight: Layout.preferredWidth
            radius: width / 2
            color: root.foreground

            Text {
                anchors.centerIn: parent
                text: root.indicator
                color: root.foreground.hslLightness > 0.5 ? "black" : "white"
                font.pixelSize: Math.round(parent.height * 0.65)
                font.weight: Font.DemiBold
                Accessible.ignored: true
            }
        }

        Label {
            id: percentage
            objectName: root.indicator ? "podLevel" + root.indicator : "accessoryLevel"
            text: root.batteryLevel + "%"
            Layout.fillWidth: true
            Layout.minimumWidth: 0
            fontSizeMode: Text.HorizontalFit
            minimumPixelSize: 10
            Accessible.ignored: true
        }
    }
}
