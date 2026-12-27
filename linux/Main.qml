pragma ComponentBehavior: Bound

import QtQuick 2.15
import QtQuick.Controls 2.15
import QtQuick.Layouts 1.15
import QtQuick.Window 2.15

ApplicationWindow {
    id: mainWindow
    visible: !airPodsTrayApp.hideOnStart
    width: 400
    height: 424
    minimumWidth: 320
    minimumHeight: 220
    title: "LibrePods"
    objectName: "mainWindowObject"

    onClosing: {
        if (airPodsTrayApp.trayEnabled)
            mainWindow.visible = false
    }

    function reopen(pageToLoad) {
        if (pageToLoad == "settings")
        {
            if (stackView.depth == 1)
            {
                stackView.push(settingsPage)
            }
        }
        else
        {
            if (stackView.depth > 1)
            {
                stackView.pop()
            }
        }

        if (!mainWindow.visible) {
            mainWindow.visible = true
        }
        raise()
        requestActivate()
    }

    // Mouse area for handling back/forward navigation
    MouseArea {
        anchors.fill: parent
        acceptedButtons: Qt.BackButton | Qt.ForwardButton
        onClicked: (mouse) => {
            if (mouse.button === Qt.BackButton && stackView.depth > 1) {
                stackView.pop()
            } else if (mouse.button === Qt.ForwardButton) {
                console.log("Forward button pressed")
            }
        }
    }

    StackView {
        id: stackView
        objectName: "pages"
        anchors.fill: parent
        initialItem: mainPage
    }

    FontLoader {
        id: iconFont
        source: "qrc:/icons/assets/fonts/SF-Symbols-6.ttf"
    }

    component PageScroll: ScrollView {
        id: view
        anchors.fill: parent
        clip: true
        contentWidth: availableWidth
        leftPadding: 16
        rightPadding: 16
        topPadding: 8
        bottomPadding: 14

        // ScrollView doesn't follow Tab focus on every desktop style.
        function revealFocus() {
            const item = mainWindow.activeFocusItem
            if (!visible || !item || !item.visible || item.focusReason === Qt.MouseFocusReason)
                return
            let ancestor = item.parent
            while (ancestor && ancestor !== contentItem)
                ancestor = ancestor.parent
            if (!ancestor)
                return
            // Keep the explanation visible with its control where possible.
            // At very large type, start at the switch so it remains operable.
            const area = ("focusGroup" in item && item.focusGroup) || item
            const top = area.mapToItem(contentItem, 0, 0).y
            const bottom = top + Math.min(area.height, contentItem.height)
            if (top < 0)
                contentItem.contentY = Math.max(0, contentItem.contentY + top)
            else if (bottom > contentItem.height)
                contentItem.contentY += bottom - contentItem.height
        }
        Connections {
            target: mainWindow
            function onActiveFocusItemChanged() { Qt.callLater(view.revealFocus) }
        }
        Connections {
            target: view.contentItem
            function onHeightChanged() { Qt.callLater(view.revealFocus) }
            function onContentHeightChanged() { Qt.callLater(view.revealFocus) }
        }
    }

    // Keep the platform switch and let translated labels take a second line.
    component OptionSwitch: Switch {
        id: toggle
        property Item focusGroup: null
        width: parent.width
        contentItem: Label {
            text: toggle.text
            textFormat: Text.PlainText
            font: toggle.font
            wrapMode: Text.Wrap
            verticalAlignment: Text.AlignVCenter
            leftPadding: !toggle.mirrored && toggle.indicator ? toggle.indicator.width + toggle.spacing : 0
            rightPadding: toggle.mirrored && toggle.indicator ? toggle.indicator.width + toggle.spacing : 0
        }
    }

    Component {
        id: mainPage
        Page {
            id: home
            readonly property var targets: airPodsTrayApp.accessoryControls
            readonly property bool multiple: targets.names.length > 1
            readonly property bool needsChoice: targets.needsChoice
            readonly property string choiceHint: qsTr("Switching controls leaves your audio output unchanged.")
            readonly property bool connected: airPodsTrayApp.airpodsConnected
            readonly property bool hasReport: !needsChoice && airPodsTrayApp.deviceInfo.batteryStatus.length > 0
            readonly property bool showHistory: !needsChoice && !connected && !hasReport
                                                && airPodsTrayApp.batteryHistory.readings.length > 0
            // A tall controls page can leave a short report scrolled past its end.
            function showTop() {
                homeScroll.contentItem.cancelFlick()
                homeScroll.contentItem.contentY = 0
            }
            onConnectedChanged: Qt.callLater(showTop)
            onNeedsChoiceChanged: Qt.callLater(showTop)
            onShowHistoryChanged: Qt.callLater(showTop)

            header: Item {
                implicitHeight: Math.max(60, titleBlock.implicitHeight + 16)
                RowLayout {
                    anchors.fill: parent
                    anchors.leftMargin: 18
                    anchors.rightMargin: 12
                    spacing: 12
                    ColumnLayout {
                        id: titleBlock
                        Layout.fillWidth: true
                        spacing: 3

                        Label {
                            id: deviceTitle
                            objectName: "deviceTitle"
                            visible: !home.multiple
                            Layout.fillWidth: true
                            text: airPodsTrayApp.deviceInfo.deviceName || home.targets.names[0] || "LibrePods"
                            textFormat: Text.PlainText
                            font.pointSize: mainWindow.font.pointSize + 3
                            font.weight: Font.DemiBold
                            elide: Text.ElideRight
                        }
                        ComboBox {
                            id: controlPicker
                            objectName: "controlPicker"
                            visible: home.multiple
                            Layout.fillWidth: true
                            Layout.minimumWidth: 0
                            model: home.targets.names
                            currentIndex: home.targets.currentIndex
                            displayText: currentIndex < 0 ? qsTr("Choose headphones") : currentText
                            // The suffix distinguishes otherwise identical Bluetooth aliases.
                            contentItem: Label {
                                objectName: "currentTargetName"
                                text: controlPicker.displayText
                                textFormat: Text.PlainText
                                elide: Text.ElideMiddle
                                verticalAlignment: Text.AlignVCenter
                                leftPadding: controlPicker.mirrored ? 0 : 8
                                rightPadding: controlPicker.mirrored ? 8 : 0
                                color: deviceTitle.color
                                font: controlPicker.font
                            }
                            delegate: ItemDelegate {
                                id: choice
                                required property int index
                                required property string modelData
                                width: controlPicker.popup.availableWidth
                                text: modelData
                                highlighted: controlPicker.highlightedIndex === index
                                // Some styles paint the popup through a shader that
                                // isn't available with software rendering.
                                background: Rectangle {
                                    color: deviceTitle.color.hslLightness > 0.5 ? "#27272a" : "white"
                                    Rectangle {
                                        anchors.fill: parent
                                        color: choice.palette.highlight
                                        opacity: choice.highlighted ? 0.2 : 0
                                    }
                                    Rectangle {
                                        visible: choice.highlighted
                                        width: 3
                                        height: parent.height
                                        x: choice.mirrored ? parent.width - width : 0
                                        color: choice.palette.highlight
                                    }
                                }
                                contentItem: Label {
                                    objectName: "targetOption" + choice.index
                                    text: choice.text
                                    textFormat: Text.PlainText
                                    elide: Text.ElideMiddle
                                    verticalAlignment: Text.AlignVCenter
                                    color: deviceTitle.color
                                    font: choice.font
                                }
                            }
                            Accessible.name: qsTranslate("TrayIconManager", "Control headphones")
                            Accessible.description: home.choiceHint
                            ToolTip.text: home.choiceHint
                            ToolTip.visible: hovered && !popup.visible
                            ToolTip.delay: 600
                            property int menuRevision: -1
                            Connections {
                                target: controlPicker.popup
                                function onAboutToShow() {
                                    controlPicker.menuRevision = home.targets.revision
                                }
                            }
                            Connections {
                                target: home.targets
                                function onChoicesChanged() {
                                    controlPicker.popup.close()
                                }
                            }
                            onActivated: index => {
                                const generation = popup.visible ? menuRevision : home.targets.revision
                                home.targets.choose(index, generation)
                            }
                        }
                        RowLayout {
                            Layout.fillWidth: true
                            spacing: 6
                            Rectangle {
                                implicitWidth: 8
                                implicitHeight: 8
                                radius: 4
                                color: home.connected ? "#249A56"
                                     : home.targets.opening || home.needsChoice ? "#C78322" : "#DB6454"
                            }
                            Label {
                                objectName: "controlStatus"
                                Layout.fillWidth: true
                                wrapMode: Text.Wrap
                                text: home.connected ? qsTr("Connected")
                                    : home.targets.opening ? qsTr("Opening controls…")
                                    : home.targets.canRetry ? qsTr("Controls unavailable")
                                    : home.needsChoice ? qsTr("Bluetooth connected")
                                    : qsTr("Disconnected")
                            }
                        }
                    }

                    RoundButton {
                        objectName: "settingsButton"
                        font.family: iconFont.name
                        font.pixelSize: 18
                        text: "\uf958"
                        Accessible.name: qsTr("Settings")
                        ToolTip.text: Accessible.name
                        ToolTip.visible: hovered
                        ToolTip.delay: 600
                        onClicked: stackView.push(settingsPage)
                    }
                }
            }

            PageScroll {
                id: homeScroll
                objectName: "homeScroll"
                readonly property bool compactRetry: home.targets.canRetry && height < 180
                topPadding: compactRetry ? 4 : 8
                bottomPadding: compactRetry ? 6 : 14

                Column {
                    width: homeScroll.availableWidth
                    spacing: homeScroll.compactRetry ? 4 : 12

                    Button {
                        objectName: "retryControls"
                        width: parent.width
                        visible: home.targets.canRetry
                        text: qsTranslate("TrayIconManager", "Retry controls")
                        onClicked: home.targets.retry()
                    }

                    BatteryHistoryCard {
                        objectName: "batteryHistoryCard"
                        visible: home.showHistory
                        width: parent.width
                        readings: visible ? airPodsTrayApp.batteryHistory.readings : []
                    }

                    Column {
                        objectName: "emptyBattery"
                        visible: !home.connected && !home.hasReport && !home.showHistory
                        width: parent.width
                        spacing: 10
                        topPadding: homeScroll.availableHeight < 200 ? 0 : 18

                        Image {
                            visible: homeScroll.availableHeight >= (home.targets.canRetry ? 290 : 225)
                            anchors.horizontalCenter: parent.horizontalCenter
                            width: 112
                            height: 112
                            source: visible ? "qrc:/icons/assets/airpods.png" : ""
                            fillMode: Image.PreserveAspectFit
                            mipmap: true
                        }

                        Label {
                            objectName: "controlHelp"
                            anchors.horizontalCenter: parent.horizontalCenter
                            width: Math.min(parent.width, 290)
                            text: home.needsChoice ? home.choiceHint
                                : home.targets.opening ? qsTr("Waiting for the headphones to respond…")
                                : home.targets.canRetry ? qsTr("Audio output stays the same.")
                                : airPodsTrayApp.deviceInfo.hasPairingKeys
                                ? qsTr("Open the case nearby or connect your AirPods to refresh battery levels.")
                                : qsTr("Connect your AirPods in Bluetooth settings to see battery levels and controls.")
                            horizontalAlignment: Text.AlignHCenter
                            wrapMode: Text.Wrap
                        }
                    }

                    Label {
                        visible: home.connected && !home.hasReport
                        width: parent.width
                        text: qsTr("Waiting for a battery report…")
                        horizontalAlignment: Text.AlignHCenter
                        wrapMode: Text.Wrap
                    }

                    // Battery Indicator Row
                    Row {
                        objectName: "liveBattery"
                        readonly property real columnWidth: Math.min(100, Math.floor((parent.width - 2 * spacing) / 3))
                        visible: home.hasReport
                        anchors.horizontalCenter: parent.horizontalCenter
                        spacing: 8

                        PodColumn {
                            width: parent.columnWidth
                            partName: qsTranslate("BatteryHistory", "Left earbud")
                            visible: airPodsTrayApp.deviceInfo.battery.leftPodAvailable
                            inEar: airPodsTrayApp.deviceInfo.leftPodInEar
                            iconSource: "qrc:/icons/assets/" + airPodsTrayApp.deviceInfo.podIcon
                            batteryLevel: airPodsTrayApp.deviceInfo.battery.leftPodLevel
                            isCharging: airPodsTrayApp.deviceInfo.battery.leftPodCharging
                            indicator: "L"
                        }

                        PodColumn {
                            width: parent.columnWidth
                            partName: qsTranslate("BatteryHistory", "Right earbud")
                            visible: airPodsTrayApp.deviceInfo.battery.rightPodAvailable
                            inEar: airPodsTrayApp.deviceInfo.rightPodInEar
                            iconSource: "qrc:/icons/assets/" + airPodsTrayApp.deviceInfo.podIcon
                            batteryLevel: airPodsTrayApp.deviceInfo.battery.rightPodLevel
                            isCharging: airPodsTrayApp.deviceInfo.battery.rightPodCharging
                            indicator: "R"
                        }

                        PodColumn {
                            width: parent.columnWidth
                            partName: qsTranslate("BatteryHistory", "Charging case")
                            visible: airPodsTrayApp.deviceInfo.battery.caseAvailable && airPodsTrayApp.deviceInfo.caseIcon.length > 0
                            inEar: true
                            iconSource: visible ? "qrc:/icons/assets/" + airPodsTrayApp.deviceInfo.caseIcon : ""
                            batteryLevel: airPodsTrayApp.deviceInfo.battery.caseLevel
                            isCharging: airPodsTrayApp.deviceInfo.battery.caseCharging
                        }

                        PodColumn {
                            width: parent.columnWidth
                            partName: qsTranslate("BatteryHistory", "Headphones")
                            visible: airPodsTrayApp.deviceInfo.battery.headsetAvailable
                            inEar: true
                            iconSource: "qrc:/icons/assets/" + airPodsTrayApp.deviceInfo.podIcon
                            batteryLevel: airPodsTrayApp.deviceInfo.battery.headsetLevel
                            isCharging: airPodsTrayApp.deviceInfo.battery.headsetCharging
                        }
                    }

                    Label {
                        visible: !home.connected && home.hasReport
                        width: parent.width
                        text: qsTr("Recent Bluetooth broadcast")
                        horizontalAlignment: Text.AlignHCenter
                        wrapMode: Text.Wrap
                    }

                    SegmentedControl {
                        objectName: "noiseModes"
                        foreground: deviceTitle.color
                        width: parent.width
                        model: airPodsTrayApp.deviceInfo.supportsAdaptiveAudio
                               ? [qsTr("Off"), qsTr("Noise Cancellation"), qsTr("Transparency"), qsTr("Adaptive")]
                               : [qsTr("Off"), qsTr("Noise Cancellation"), qsTr("Transparency")]
                        currentIndex: airPodsTrayApp.deviceInfo.reportedNoiseModeIndex
                        firstSelectable: airPodsTrayApp.deviceInfo.offAllowed ? 0 : 1
                        onActivated: index => airPodsTrayApp.setNoiseControlModeInt(index)
                        visible: home.connected && airPodsTrayApp.deviceInfo.supportsNoiseControl
                    }

                    Column {
                        width: parent.width
                        visible: home.connected && airPodsTrayApp.deviceInfo.supportsAdaptiveAudio
                                 && airPodsTrayApp.deviceInfo.adaptiveModeActive

                        RowLayout {
                            width: parent.width
                            spacing: 10
                            Label {
                                id: levelLabel
                                text: qsTr("Adaptive noise level")
                                Layout.fillWidth: true
                                wrapMode: Text.Wrap
                            }
                            Label {
                                objectName: "adaptiveLevelValue"
                                text: {
                                    const level = Math.round(noiseLevel.value).toString()
                                    if (noiseLevel.editing)
                                        return level
                                    if (noiseLevel.device.adaptiveLevelPending)
                                        return level + "…"
                                    return noiseLevel.device.hasAdaptiveLevel ? level : "—"
                                }
                                font.weight: Font.DemiBold
                            }
                        }
                        Slider {
                            id: noiseLevel
                            objectName: "noiseLevel"
                            readonly property var device: airPodsTrayApp.deviceInfo
                            property bool editing: false
                            width: parent.width
                            from: 0
                            to: 100
                            stepSize: 1
                            Accessible.name: levelLabel.text
                            Accessible.description: device.adaptiveLevelPending
                                ? qsTr("Waiting for the headphones to confirm the level")
                                : !device.hasAdaptiveLevel ? qsTr("No level reported yet") : ""
                            ToolTip.visible: hovered && !pressed && Accessible.description.length > 0
                            ToolTip.text: Accessible.description
                            Binding on value {
                                when: !noiseLevel.editing
                                value: noiseLevel.device.adaptiveNoiseLevel
                                restoreMode: Binding.RestoreNone
                            }
                            function commitLevel() {
                                if (!visible || !home.connected || !device.adaptiveModeActive)
                                    return
                                const target = Math.round(value)
                                if (target !== device.adaptiveNoiseLevel
                                    || (!device.hasAdaptiveLevel && !device.adaptiveLevelPending))
                                    airPodsTrayApp.setAdaptiveNoiseLevel(target)
                                // A failed write leaves the previous value authoritative.
                                value = device.adaptiveNoiseLevel
                            }
                            onVisibleChanged: {
                                if (!visible)
                                    editing = false
                            }
                            onPressedChanged: {
                                if (pressed) {
                                    editing = visible
                                } else if (editing) {
                                    commitLevel()
                                    editing = false
                                }
                            }
                            onMoved: {
                                if (!pressed && !editing)
                                    commitLevel()
                            }
                        }
                    }

                    OptionSwitch {
                        objectName: "conversationSwitch"
                        visible: home.connected && airPodsTrayApp.deviceInfo.supportsAdaptiveAudio
                        text: qsTr("Conversational Awareness")
                        checked: airPodsTrayApp.deviceInfo.conversationalAwareness
                        onToggled: airPodsTrayApp.setConversationalAwareness(checked)
                    }

                    OptionSwitch {
                        objectName: "hearingSwitch"
                        visible: home.connected && airPodsTrayApp.deviceInfo.supportsHearingAid
                        text: qsTr("Hearing Aid")
                        checked: airPodsTrayApp.deviceInfo.hearingAidEnabled
                        onToggled: airPodsTrayApp.setHearingAidEnabled(checked)
                    }
                }
            }
        }
    }

    Component {
        id: settingsPage
        Page {
            id: settingsPageItem
            title: qsTr("Settings")
            onVisibleChanged: if (!visible) keysQrDialog.close()

            // On Qt 6.8 a window shortcut can also match its modal child.
            // Leave Escape to the pairing window until it has closed.
            Shortcut {
                sequence: "Escape"
                enabled: stackView.currentItem === settingsPageItem && !keysQrDialog.visible
                onActivated: stackView.pop()
            }

            header: Item {
                implicitHeight: Math.max(60, settingsTitle.implicitHeight + 16)

                RowLayout {
                    anchors.fill: parent
                    anchors.leftMargin: 12
                    anchors.rightMargin: 16
                    spacing: 12

                    RoundButton {
                        objectName: "backButton"
                        font.family: iconFont.name
                        font.pixelSize: 18
                        text: "\uecb1"
                        Accessible.name: qsTr("Back")
                        onClicked: stackView.pop()
                    }

                    Label {
                        id: settingsTitle
                        Layout.fillWidth: true
                        text: settingsPageItem.title
                        font.pointSize: mainWindow.font.pointSize + 3
                        font.weight: Font.DemiBold
                        wrapMode: Text.Wrap
                    }
                }
            }

            PageScroll {
                id: settingsScroll
                objectName: "settingsScroll"

                Column {
                    width: settingsScroll.availableWidth
                    spacing: 12

                    Column {
                        width: parent.width
                        spacing: 6

                        Label {
                            width: parent.width
                            wrapMode: Text.Wrap
                            text: qsTr("Pause when removing AirPods")
                        }

                        ComboBox {
                            width: parent.width
                            model: [qsTr("One Removed"), qsTr("Both Removed"), qsTr("Never")]
                            currentIndex: airPodsTrayApp.earDetectionBehavior
                            onActivated: airPodsTrayApp.earDetectionBehavior = currentIndex
                        }
                    }

                    OptionSwitch {
                        text: qsTr("Cross-Device Connectivity with Android")
                        checked: airPodsTrayApp.crossDeviceEnabled
                        onToggled: airPodsTrayApp.setCrossDeviceEnabled(checked)
                    }

                    OptionSwitch {
                        text: qsTr("Auto-Start on Login")
                        checked: airPodsTrayApp.autoStartManager.autoStartEnabled
                        onToggled: airPodsTrayApp.autoStartManager.autoStartEnabled = checked
                    }

                    OptionSwitch {
                        visible: airPodsTrayApp.trayEnabled
                        text: qsTr("Start Hidden (Tray Only)")
                        checked: airPodsTrayApp.startHidden
                        onToggled: airPodsTrayApp.startHidden = checked
                    }

                    Column {
                        width: parent.width
                        spacing: 6
                        Label {
                            width: parent.width
                            wrapMode: Text.Wrap
                            text: qsTr("Preferred audio codec")
                        }
                        ComboBox {
                            width: parent.width
                            model: [qsTr("Automatic"), "AAC", "SBC-XQ", "SBC"]
                            currentIndex: airPodsTrayApp.preferredCodec
                            onActivated: airPodsTrayApp.preferredCodec = currentIndex
                        }
                    }

                    OptionSwitch {
                        text: qsTr("Share battery level with BlueZ")
                        checked: airPodsTrayApp.shareBattery
                        onToggled: airPodsTrayApp.shareBattery = checked
                    }

                    Column {
                        width: parent.width
                        spacing: 4
                        OptionSwitch {
                            objectName: "sharePanelBattery"
                            focusGroup: parent
                            text: qsTr("Share battery levels with desktop panels")
                            checked: airPodsTrayApp.sharePanelBattery
                            Accessible.description: panelHint.text
                            onToggled: airPodsTrayApp.sharePanelBattery = checked
                        }
                        Label {
                            id: panelHint
                            objectName: "panelSharingHint"
                            width: parent.width
                            leftPadding: 6
                            rightPadding: 6
                            wrapMode: Text.Wrap
                            opacity: 0.8
                            text: airPodsTrayApp.sharePanelBattery && !airPodsTrayApp.panelBatteryActive
                                ? qsTr("Panel sharing is unavailable. Check your session bus, then switch this off and back on.")
                                : qsTr("Apps in this desktop session can read current and nearby battery levels, charging and connection status.")
                        }
                    }

                    Column {
                        width: parent.width
                        spacing: 4

                        OptionSwitch {
                            objectName: "rememberBattery"
                            focusGroup: parent
                            text: qsTr("Remember battery levels for 7 days")
                            checked: airPodsTrayApp.batteryHistory.enabled
                            Accessible.description: historyHint.text
                            onToggled: airPodsTrayApp.batteryHistory.enabled = checked
                        }
                        Label {
                            id: historyHint
                            width: parent.width
                            leftPadding: 6
                            rightPadding: 6
                            wrapMode: Text.Wrap
                            opacity: 0.8
                            text: qsTr("Only the latest level and time for each part are saved on this computer. Turn this off to clear them.")
                        }
                    }

                    OptionSwitch {
                        visible: airPodsTrayApp.trayEnabled
                        text: qsTr("Enable System Notifications")
                        checked: airPodsTrayApp.notificationsEnabled
                        onToggled: airPodsTrayApp.notificationsEnabled = checked
                    }

                    OptionSwitch {
                        visible: airPodsTrayApp.trayEnabled
                        text: qsTr("Use theme color for tray battery")
                        checked: airPodsTrayApp.trayUsesThemeColor
                        onToggled: airPodsTrayApp.trayUsesThemeColor = checked
                    }

                    OptionSwitch {
                        visible: airPodsTrayApp.airpodsConnected && airPodsTrayApp.deviceInfo.supportsOneBudAnc
                        text: qsTr("One Bud ANC Mode")
                        checked: airPodsTrayApp.deviceInfo.oneBudANCMode
                        onToggled: airPodsTrayApp.setOneBudANCMode(checked)

                        ToolTip {
                            visible: parent.hovered
                            text: qsTr("Enable ANC when using one AirPod\n(More noise reduction, but uses more battery)")
                            delay: 500
                        }
                    }

                    RowLayout {
                        width: parent.width
                        spacing: 8

                        Label {
                            id: retriesLabel
                            text: qsTr("Bluetooth retry attempts")
                            Layout.fillWidth: true
                            wrapMode: Text.Wrap
                        }
                        SpinBox {
                            Accessible.name: retriesLabel.text
                            from: 1
                            to: 10
                            value: airPodsTrayApp.retryAttempts
                            onValueModified: airPodsTrayApp.retryAttempts = value
                        }
                    }

                    RowLayout {
                        width: parent.width
                        spacing: 10
                        visible: airPodsTrayApp.airpodsConnected

                        TextField {
                            id: newNameField
                            Layout.fillWidth: true
                            Layout.minimumWidth: 70
                            Accessible.name: qsTr("Rename")
                            placeholderText: airPodsTrayApp.deviceInfo.deviceName
                            maximumLength: 32
                            onAccepted: if (renameButton.enabled) renameButton.clicked()
                        }

                        Button {
                            id: renameButton
                            text: qsTr("Rename")
                            enabled: newNameField.text.trim().length > 0
                            onClicked: airPodsTrayApp.renameAirPods(newNameField.text)
                        }
                    }

                    Column {
                        width: parent.width
                        spacing: 6
                        visible: airPodsTrayApp.airpodsConnected

                        TextField {
                            id: newPhoneMacField
                            width: parent.width
                            Accessible.name: qsTr("Change Phone MAC")
                            placeholderText: PHONE_MAC_ADDRESS || "00:00:00:00:00:00"
                            maximumLength: 32
                        }

                        Button {
                            text: qsTr("Change Phone MAC")
                            onClicked: airPodsTrayApp.setPhoneMac(newPhoneMacField.text)
                        }
                    }

                    Button {
                        id: showCode
                        objectName: "showPairingCode"
                        width: parent.width
                        text: qsTr("Show Magic Cloud Keys QR")
                        contentItem: Label {
                            text: showCode.text
                            font: showCode.font
                            horizontalAlignment: Text.AlignHCenter
                            verticalAlignment: Text.AlignVCenter
                            wrapMode: Text.Wrap
                        }
                        enabled: airPodsTrayApp.deviceInfo.hasPairingKeys && !airPodsTrayApp.accessoryControls.needsChoice
                        onEnabledChanged: if (!enabled) keysQrDialog.close()
                        onClicked: keysQrDialog.showCode()
                    }

                    KeysQRDialog {
                        id: keysQrDialog
                        transientParent: mainWindow
                    }

                    Connections {
                        target: airPodsTrayApp.deviceInfo
                        function onPairingKeysChanged() { keysQrDialog.close() }
                    }
                    Connections {
                        target: mainWindow
                        function onVisibilityChanged() {
                            if (!mainWindow.visible || mainWindow.visibility === Window.Minimized)
                                keysQrDialog.close()
                        }
                    }
                }
            }
        }
    }
}
