import QtQuick 2.15

Column {
    id: root
    property bool inEar: true
    required property string partName
    required property string iconSource
    required property int batteryLevel
    required property bool isCharging
    property string indicator: ""

    spacing: 5

    Image {
        source: root.iconSource
        width: Math.min(root.width, root.indicator ? 72 : 92)
        height: 72
        fillMode: Image.PreserveAspectFit
        mipmap: true
        mirror: root.indicator === "R"
        opacity: root.inEar ? 1 : 0.5
        anchors.horizontalCenter: parent.horizontalCenter
    }

    BatteryIndicator {
        width: root.width
        partName: root.partName
        batteryLevel: root.batteryLevel
        isCharging: root.isCharging
        indicator: root.indicator
    }
}
