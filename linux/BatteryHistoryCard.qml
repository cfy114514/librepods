pragma ComponentBehavior: Bound

import QtQuick 2.15
import QtQuick.Controls 2.15
import QtQuick.Layouts 1.15

Control {
    id: card
    required property var readings
    readonly property color foreground: heading.color
    padding: 16
    implicitHeight: contentItem.implicitHeight + topPadding + bottomPadding

    background: Rectangle {
        color: Qt.rgba(card.foreground.r, card.foreground.g, card.foreground.b, 0.04)
        radius: 14
        border.color: Qt.rgba(card.foreground.r, card.foreground.g, card.foreground.b, 0.16)
    }

    contentItem: ColumnLayout {
        spacing: 12

        Label {
            id: heading
            Layout.fillWidth: true
            text: qsTr("Last reported battery")
            font.weight: Font.DemiBold
            font.pointSize: card.font.pointSize + 2
            wrapMode: Text.Wrap
        }

        Repeater {
            model: card.readings
            delegate: ColumnLayout {
                id: row
                required property var modelData
                required property int index
                objectName: "savedRow" + index
                Layout.fillWidth: true
                spacing: 10

                Rectangle {
                    Layout.fillWidth: true
                    implicitHeight: 1
                    color: card.foreground
                    opacity: 0.12
                }

                RowLayout {
                    Layout.fillWidth: true
                    spacing: 12

                    ColumnLayout {
                        Layout.fillWidth: true
                        spacing: 2

                        Label {
                            Layout.fillWidth: true
                            text: row.modelData.label
                            textFormat: Text.PlainText
                            font.weight: Font.Medium
                            wrapMode: Text.Wrap
                        }

                        Label {
                            objectName: "savedTime" + row.index
                            Layout.fillWidth: true
                            text: Qt.formatDateTime(row.modelData.reportedAt, card.locale, Locale.ShortFormat)
                            wrapMode: Text.Wrap
                            opacity: 0.78
                        }
                    }

                    Label {
                        objectName: "savedLevel" + row.index
                        text: row.modelData.level + "%"
                        font.pointSize: card.font.pointSize + 3
                        font.weight: Font.DemiBold
                    }
                }
            }
        }
    }
}
