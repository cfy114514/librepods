#include "batteryhistory.hpp"
#include "accessorycontrols.hpp"
#include "translations.hpp"
#include <QQmlApplicationEngine>
#include <QQmlContext>
#include <QQmlPropertyMap>
#include <QQuickImageProvider>
#include <QQuickItem>
#include <QQuickWindow>
#include <QtTest>
#include <cmath>

Q_LOGGING_CATEGORY(librepods, "librepods")

namespace {
double luminance(const QColor &color)
{
    auto linear = [](double v) {
        return v <= 0.04045 ? v / 12.92 : std::pow((v + 0.055) / 1.055, 2.4);
    };
    return 0.2126 * linear(color.redF()) + 0.7152 * linear(color.greenF()) + 0.0722 * linear(color.blueF());
}

// Exercise the dialog lifecycle without generating or capturing pairing data.
class SampleImage final : public QQuickImageProvider
{
public:
    SampleImage() : QQuickImageProvider(Image) {}
    QStringList requests;

    QImage requestImage(const QString &id, QSize *size, const QSize &) override
    {
        requests.append(id);
        QImage image(180, 180, QImage::Format_RGB32);
        image.fill(QColor(43, 97, 168));
        if (size)
            *size = image.size();
        return image;
    }
};

class Controls final : public QQmlPropertyMap
{
    Q_OBJECT
public:
    explicit Controls(DeviceInfo &device) : QQmlPropertyMap(this, nullptr), device(device) {}
    Q_INVOKABLE void setNoiseControlModeInt(int mode)
    {
        selected.append(mode);
        device.receiveNoiseControlMode(static_cast<NoiseControlMode>(mode));
    }
    Q_INVOKABLE void setAdaptiveNoiseLevel(int value)
    {
        levels.append(value);
        if (writeSucceeds)
            device.adaptiveLevelQueued(value);
    }

    bool writeSucceeds = true;
    DeviceInfo &device;
    QList<int> selected;
    QList<int> levels;
};

class Desktop
{
public:
    QTemporaryDir profile;
    QSettings settings{profile.filePath("desktop.ini"), QSettings::IniFormat};
    DeviceInfo device;
    AccessoryControls targets;
    qint64 now = 1'792'569'600'000;
    BatteryHistory history{settings, device, nullptr, [this] { return now; }};
    Controls app{device};
    QStringList warnings;
    QQmlApplicationEngine engine;
    QQuickWindow *window = nullptr;

    Desktop()
    {
        device.prepareConnection("02:00:00:00:00:01");
        device.setDeviceName("Studio AirPods");
        device.setModel(AirPodsModel::AirPodsPro3);
        app.insert("deviceInfo", QVariant::fromValue(&device));
        app.insert("accessoryControls", QVariant::fromValue(&targets));
        app.insert("batteryHistory", QVariant::fromValue(&history));
        app.insert("autoStartManager", QVariantMap{{"autoStartEnabled", false}});
        for (auto key : {"hideOnStart", "startHidden", "crossDeviceEnabled", "shareBattery", "sharePanelBattery", "panelBatteryActive",
                         "trayUsesThemeColor", "airpodsConnected"})
            app.insert(key, false);
        app.insert("notificationsEnabled", true);
        app.insert("trayEnabled", true);
        app.insert("retryAttempts", 3);
        app.insert("preferredCodec", 0);
        app.insert("earDetectionBehavior", 1);
        engine.rootContext()->setContextProperty("airPodsTrayApp", &app);
        engine.rootContext()->setContextProperty("PHONE_MAC_ADDRESS", QString());
        QObject::connect(&engine, &QQmlEngine::warnings, &engine, [this](const QList<QQmlError> &errors) {
            for (const auto &error : errors)
                warnings.append(error.toString());
        });
    }

    void report()
    {
        history.setEnabled(true);
        device.getBattery()->parsePacket(AirPodsPackets::Parse::BATTERY_STATUS
            + QByteArray::fromHex("03040100010102014802010801640201"));
        now += 125'000;
        device.getBattery()->parsePacket(AirPodsPackets::Parse::BATTERY_STATUS
            + QByteArray::fromHex("010201480201"));
        device.getEarDetection()->overrideEarDetectionStatus(true, true);
        device.receiveNoiseControlMode(NoiseControlMode::Adaptive);
        app.insert("airpodsConnected", true);
    }

    void disconnect()
    {
        device.resetConnection();
        app.insert("airpodsConnected", false);
    }

    bool open()
    {
        engine.load(QUrl("qrc:/linux/Main.qml"));
        window = qobject_cast<QQuickWindow *>(engine.rootObjects().value(0));
        return window && QTest::qWaitForWindowExposed(window);
    }

    QQuickItem *item(const QString &name, QQuickItem *parent = nullptr) const
    {
        if (!parent)
            parent = window->contentItem();
        for (auto *child : parent->childItems()) {
            if (child->objectName() == name)
                return child;
            if (auto *match = item(name, child))
                return match;
        }
        return nullptr;
    }

    bool visible(const QString &name) const
    {
        auto *target = item(name);
        return target && target->isVisible() && target->width() > 0 && target->height() > 0;
    }

    QRectF bounds(const QString &name) const
    {
        const auto *target = item(name);
        return target ? target->mapRectToScene(target->boundingRect()) : QRectF();
    }

    bool onScreen(const QString &name) const
    {
        if (!visible(name))
            return false;
        const auto rect = bounds(name);
        for (auto *parent = item(name)->parentItem(); parent; parent = parent->parentItem()) {
            if (parent->clip() || parent == window->contentItem()) {
                const auto viewport = parent->mapRectToScene(parent->boundingRect());
                if (!viewport.adjusted(-1, -1, 1, 1).contains(rect))
                    return false;
            }
        }
        return true;
    }

    bool reveal(const QString &view, const QString &name)
    {
        if (!visible(view) || !visible(name))
            return false;
        auto *content = item(view)->property("contentItem").value<QQuickItem *>();
        if (!content)
            return false;
        const auto delta = bounds(name).center().y() - bounds(view).center().y();
        const auto maximum = content->property("contentHeight").toReal() - content->height();
        return content->setProperty("contentY", qBound(0., content->property("contentY").toReal() + delta,
                                                        qMax(0., maximum)));
    }

    void click(const QString &name)
    {
        QTest::mouseClick(window, Qt::LeftButton, Qt::NoModifier, bounds(name).center().toPoint());
    }

    bool capture(const QString &name, QQuickWindow *target = nullptr)
    {
        const auto directory = qEnvironmentVariable("LIBREPODS_TEST_IMAGE_DIR");
        if (directory.isEmpty())
            return true;
        QTest::qWait(350);
        return (target ? target : window)->grabWindow().save(QDir(directory).filePath(name + ".png"));
    }
};
}

class DesktopTest : public QObject
{
    Q_OBJECT
private slots:
    void pairingCodeOnlyWhileRequested()
    {
        Desktop d;
        auto *sample = new SampleImage;
        d.engine.addImageProvider("qrcode", sample);
        const auto dialog = []() -> QQuickWindow * {
            for (auto *window : QGuiApplication::topLevelWindows())
                if (window->objectName() == "pairingDialog" && window->isVisible())
                    return qobject_cast<QQuickWindow *>(window);
            return nullptr;
        };
        d.report();
        QVERIFY(d.open());
        d.click("settingsButton");
        QTRY_VERIFY(d.onScreen("backButton"));
        QTRY_VERIFY(!d.item("pages")->property("busy").toBool());
        QTRY_VERIFY(d.reveal("settingsScroll", "showPairingCode") && d.onScreen("showPairingCode"));
        QVERIFY(!d.item("showPairingCode")->isEnabled());
        d.click("showPairingCode");
        d.device.setPairingKeys(QByteArray(16, 'a'), QByteArray(16, 'b'));
        QTRY_VERIFY(d.item("showPairingCode")->isEnabled());
        QVERIFY(!dialog());
        QVERIFY(sample->requests.isEmpty());
        QSignalSpy opened(d.item("showPairingCode"), SIGNAL(clicked()));
        d.click("showPairingCode");
        QCOMPARE(opened.count(), 1);
        QTRY_VERIFY_WITH_TIMEOUT(dialog(), 2000);
        QPointer<QQuickItem> image = d.item("pairingImage", dialog()->contentItem());
        QVERIFY(image);
        QCOMPARE(image->property("source").toUrl(), QUrl("image://qrcode/current"));
        QVERIFY(!image->property("cache").toBool());
        QCOMPARE(sample->requests, QStringList({"current"}));
        d.window->hide();
        QTRY_VERIFY_WITH_TIMEOUT(!dialog(), 2000);
        QVERIFY(!image || image->property("source").toUrl().isEmpty());
        d.window->show();
        QVERIFY(QTest::qWaitForWindowExposed(d.window));
        QVERIFY(!dialog());
        d.click("showPairingCode");
        QCOMPARE(opened.count(), 2);
        QTRY_VERIFY_WITH_TIMEOUT(dialog(), 2000);
        QVERIFY(QTest::qWaitForWindowExposed(dialog()));
        image = d.item("pairingImage", dialog()->contentItem());
        QVERIFY(image && image->width() > 0 && image->height() == image->width());
        QVERIFY(image->parentItem()->width() > image->width());
        QVERIFY(d.capture("pairing-sample", dialog()));
        const auto *notice = d.item("pairingNotice", dialog()->contentItem());
        QVERIFY(notice);
        QVERIFY(notice->mapToScene(QPointF()).x() >= 16);
        const auto *closeButton = d.item("closePairing", dialog()->contentItem());
        QVERIFY(closeButton && closeButton->isVisible());
        QVERIFY(closeButton->height() >= 40);
        QVERIFY(closeButton->mapToScene(QPointF()).y() + closeButton->height() <= dialog()->height() + 1);
        const auto ink = notice->property("color").value<QColor>();
        QVERIFY(ink.isValid());
        const auto screen = dialog()->grabWindow();
        QVERIFY(!screen.isNull());
        const auto paper = screen.pixelColor(5, 5);
        const auto foreground = luminance(ink);
        const auto background = luminance(paper);
        QVERIFY2((qMax(foreground, background) + 0.05) / (qMin(foreground, background) + 0.05) >= 4.5,
                 qPrintable(ink.name() + " on " + paper.name()));
        d.device.setPairingKeys(QByteArray(16, 'c'), QByteArray(16, 'd'));
        QTRY_VERIFY_WITH_TIMEOUT(!dialog(), 2000);
        QVERIFY(!image || image->property("source").toUrl().isEmpty());
        QTRY_VERIFY(!QGuiApplication::modalWindow());
        QCOMPARE(sample->requests.size(), 2);
        d.click("showPairingCode");
        QCOMPARE(opened.count(), 3);
        QTRY_VERIFY_WITH_TIMEOUT(dialog(), 2000);
        QVERIFY(QTest::qWaitForWindowExposed(dialog()));
        QTRY_COMPARE(QGuiApplication::focusWindow(), dialog());
        image = d.item("pairingImage", dialog()->contentItem());
        QVERIFY(image);
        QCOMPARE(sample->requests.size(), 3);
        QTest::keyClick(dialog(), Qt::Key_Escape);
        QTRY_VERIFY_WITH_TIMEOUT(!dialog(), 2000);
        QVERIFY(!image || image->property("source").toUrl().isEmpty());
        QCOMPARE(d.item("pages")->property("depth").toInt(), 2);

        // Old keys can still exist while choosing between two other pairs.
        QTRY_VERIFY(!QGuiApplication::modalWindow());
        d.disconnect();
        d.window->requestActivate();
        QTRY_COMPARE(QGuiApplication::focusWindow(), d.window);
        QTRY_VERIFY_WITH_TIMEOUT(d.reveal("settingsScroll", "showPairingCode") && d.onScreen("showPairingCode"), 600);
        QVERIFY(d.item("showPairingCode")->isEnabled());
        d.click("showPairingCode");
        QCOMPARE(opened.count(), 4);
        QTRY_VERIFY_WITH_TIMEOUT(dialog(), 2000);
        image = d.item("pairingImage", dialog()->contentItem());
        QVERIFY(image);
        d.targets.update({{"a", {"Desk"}}, {"b", {"Train"}}}, d.device.lastAddress());
        QTRY_VERIFY_WITH_TIMEOUT(!dialog(), 500);
        QVERIFY(!image || image->property("source").toUrl().isEmpty());
        QVERIFY(!d.item("showPairingCode")->isEnabled());
        d.targets.update({}, d.device.lastAddress());
        QTRY_VERIFY(d.item("showPairingCode")->isEnabled());
        QVERIFY(!dialog());
        QCOMPARE(sample->requests.size(), 4);
        QVERIFY2(d.warnings.isEmpty(), qPrintable(d.warnings.join('\n')));
    }

    void liveReportsReplaceHistoryAndDisableErasesIt()
    {
        Desktop d;
        d.report();
        QVERIFY(d.open());
        QTRY_VERIFY(d.onScreen("liveBattery"));
        QTRY_VERIFY(d.onScreen("noiseModes"));
        QVERIFY(!d.visible("batteryHistoryCard"));
        QVERIFY(d.capture("live"));
        QVERIFY(d.visible("hearingSwitch"));
        if (!d.onScreen("hearingSwitch")) {
            d.item("hearingSwitch")->forceActiveFocus(Qt::TabFocusReason);
            QTRY_VERIFY_WITH_TIMEOUT(d.onScreen("hearingSwitch"), 500);
        }

        d.disconnect();
        QTRY_VERIFY(d.onScreen("savedLevel2"));
        QVERIFY(!d.visible("liveBattery"));
        QVERIFY(!d.visible("noiseModes"));
        QVERIFY(!d.visible("hearingSwitch"));
        QCOMPARE(d.item("savedLevel0")->property("text").toString(), "0%");
        QCOMPARE(d.item("savedLevel1")->property("text").toString(), "72%");
        QCOMPARE(d.item("savedLevel2")->property("text").toString(), "100%");
        const auto last = QDateTime::fromMSecsSinceEpoch(d.now);
        QCOMPARE(d.item("savedTime1")->property("text").toString(), QLocale().toString(last, QLocale::ShortFormat));
        QVERIFY(d.capture("history"));

        QByteArray payload(16, char(0xff));
        payload[1] = 53;
        QVERIFY(d.device.getBattery()->parseEncryptedPacket(payload, true, false, false));
        QTRY_VERIFY(d.onScreen("liveBattery"));
        QVERIFY(!d.visible("batteryHistoryCard"));
        QVERIFY(!d.visible("noiseModes"));
        d.device.getBattery()->reset();
        QTRY_VERIFY(d.onScreen("savedLevel0"));
        QCOMPARE(d.item("savedLevel0")->property("text").toString(), "53%");

        d.click("settingsButton");
        QTRY_VERIFY(d.onScreen("backButton"));
        QTRY_VERIFY(d.reveal("settingsScroll", "rememberBattery") && d.onScreen("rememberBattery"));
        QVERIFY(d.item("rememberBattery")->property("checked").toBool());
        QVERIFY(d.capture("remember-setting"));
        d.click("rememberBattery");
        QTRY_VERIFY(!d.history.enabled());
        QVERIFY(d.history.readings().isEmpty());
        QVERIFY(d.onScreen("backButton"));
        QTest::keyClick(d.window, Qt::Key_Escape);
        QTRY_VERIFY(d.onScreen("emptyBattery"));
        QVERIFY(!d.visible("batteryHistoryCard"));
        QVERIFY(d.capture("disconnected"));
        QVERIFY2(d.warnings.isEmpty(), qPrintable(d.warnings.join('\n')));
    }

    void controlPickerStartsWithoutAnArbitrarySelectionAndRejectsStaleChoices()
    {
        Desktop d;
        // A saved pair with nearby readings must not stand in for these two.
        d.report();
        d.app.insert("airpodsConnected", false);
        ConnectedAccessories devices{{"a", {"Desk"}}, {"b", {"Desk"}}};
        QSignalSpy requests(&d.targets, &AccessoryControls::openRequested);
        d.targets.update(devices, "elsewhere");
        QVERIFY(d.open());
        QTRY_VERIFY(d.onScreen("controlPicker") && d.visible("emptyBattery"));
        auto *picker = d.item("controlPicker");
        QCOMPARE(picker->property("currentIndex").toInt(), -1);
        QCOMPARE(picker->property("displayText").toString(), QStringLiteral("Choose headphones"));
        QVERIFY(!d.visible("liveBattery") && !d.visible("batteryHistoryCard"));
        QVERIFY(d.capture("control-choice"));
        auto *popup = picker->property("popup").value<QObject *>();
        QVERIFY(popup);
        d.click("controlPicker");
        QTRY_VERIFY(popup->property("visible").toBool());
        devices["c"] = {"Train"};
        d.targets.update(devices, {});
        QTRY_VERIFY(!popup->property("visible").toBool());
        QVERIFY(requests.isEmpty());
        picker->forceActiveFocus();
        QTest::keyClick(d.window, Qt::Key_End);
        QTRY_COMPARE_WITH_TIMEOUT(requests.size(), 1, 800);
        QCOMPARE(d.targets.target(), "c");
        QCOMPARE(picker->property("displayText").toString(), QStringLiteral("Train"));
        d.targets.ready("c");
        d.report();
        QTRY_VERIFY(d.onScreen("liveBattery"));
        QVERIFY(d.capture("control-selected"));
        d.click("controlPicker");
        QTRY_VERIFY(popup->property("visible").toBool());
        QTest::keyClick(d.window, Qt::Key_Up);
        QTest::keyClick(d.window, Qt::Key_Return);
        QTRY_COMPARE_WITH_TIMEOUT(requests.size(), 2, 800);
        QCOMPARE(d.targets.target(), "b");
        QCOMPARE(picker->property("displayText").toString(), QStringLiteral("Desk #2"));
        devices.remove("a");
        d.targets.update(devices, "b");
        QTRY_COMPARE(picker->property("currentIndex").toInt(), 0);
        QCOMPARE(picker->property("displayText").toString(), QStringLiteral("Desk"));
        devices.remove("c");
        d.targets.update(devices, "b");
        QVERIFY(!d.visible("controlPicker") && d.visible("deviceTitle"));
        QCOMPARE(requests.size(), 2);
        QVERIFY2(d.warnings.isEmpty(), qPrintable(d.warnings.join('\n')));
    }

    void retryControlsInNarrowWindow_data() { narrowWindow_data(); }

    void retryControlsInNarrowWindow()
    {
        QFETCH(QString, language);
        const QLocale locale(language);
        QTranslator translator;
        QVERIFY(Translations::load(translator, locale));
        QVERIFY(QCoreApplication::installTranslator(&translator));
        Desktop d;
        const QString alias = QStringLiteral("<b>Studio</b> & a very long device name in the Bluetooth settings");
        d.targets.update({{"a", {alias}}, {"b", {alias}}}, "a");
        d.targets.failed("a");
        QVERIFY(d.open());
        d.window->resize(320, 220);
        QFont font = QGuiApplication::font();
        font.setPointSize(14);
        QVERIFY(d.window->setProperty("font", font));
        QVERIFY(d.window->setProperty("locale", locale));
        QTRY_VERIFY(d.onScreen("controlPicker"));
        QTRY_VERIFY(d.onScreen("controlStatus"));
        QTRY_VERIFY(d.onScreen("retryControls"));
        QVERIFY(!d.bounds("settingsButton").intersects(d.bounds("controlPicker")));
        QVERIFY(!d.bounds("settingsButton").intersects(d.bounds("controlStatus")));
        QVERIFY(!d.item("controlPicker")->property("displayText").toString().contains("<b>"));
        QVERIFY(!d.item("controlStatus")->property("text").toString().contains("unavailable"));
        auto *current = d.item("currentTargetName");
        QVERIFY(current);
        QCOMPARE(current->property("elide").toInt(), int(Qt::ElideMiddle));
        QVERIFY(current->property("text").toString().endsWith("#1"));
        QVERIFY(d.capture(language + "-controls-retry"));
        const auto ink = d.item("deviceTitle")->property("color").value<QColor>();
        QVERIFY(ink.isValid());
        QCOMPARE(current->property("color").value<QColor>(), ink);
        QTRY_VERIFY_WITH_TIMEOUT(d.onScreen("controlHelp"), 250);
        auto *popup = d.item("controlPicker")->property("popup").value<QObject *>();
        QVERIFY(popup);
        d.click("controlPicker");
        QTRY_VERIFY_WITH_TIMEOUT(d.visible("targetOption0") && d.visible("targetOption1"), 1200);
        QTRY_VERIFY_WITH_TIMEOUT(popup->property("opened").toBool(), 1200);
        const auto menu = d.window->grabWindow();
        QVERIFY(!menu.isNull());
        for (int i = 0; i < 2; ++i) {
            auto *label = d.item(QStringLiteral("targetOption%1").arg(i));
            QVERIFY(label);
            QCOMPARE(label->property("color").value<QColor>(), ink);
            // Sample the actual delegate including the style's highlight tint.
            const auto point = label->mapToScene(QPointF(4, 2)) * menu.devicePixelRatio();
            QVERIFY(menu.rect().contains(point.toPoint()));
            const auto paper = menu.pixelColor(point.toPoint());
            const auto fg = luminance(ink) + 0.05;
            const auto bg = luminance(paper) + 0.05;
            QVERIFY2(qMax(fg, bg) / qMin(fg, bg) >= 4.5, qPrintable(ink.name() + " on " + paper.name()));
            QCOMPARE(label->property("elide").toInt(), int(Qt::ElideMiddle));
            QVERIFY(label->property("text").toString().endsWith(QStringLiteral("#%1").arg(i + 1)));
        }
        QVERIFY(d.capture(language + "-control-options"));
        QTest::keyClick(d.window, Qt::Key_Escape);
        QTRY_VERIFY(!popup->property("visible").toBool());
        QSignalSpy reopened(&d.targets, &AccessoryControls::openRequested);
        d.click("retryControls");
        QCOMPARE(reopened.size(), 1);
        QCOMPARE(reopened.first()[0].toString(), "a");
        QVERIFY(!d.visible("retryControls"));
        QTRY_VERIFY(d.onScreen("controlStatus"));
        QTRY_VERIFY(d.onScreen("settingsButton"));
        d.targets.ready("a");
        d.report();
        QTRY_VERIFY(d.onScreen("controlStatus") && d.visible("noiseModes"));
        QVERIFY2(d.warnings.isEmpty(), qPrintable(d.warnings.join('\n')));
    }

    void narrowWindow_data()
    {
        QTest::addColumn<QString>("language");
        QTest::newRow("Italian") << QStringLiteral("it_IT");
        QTest::newRow("Turkish") << QStringLiteral("tr_TR");
        QTest::newRow("Korean") << QStringLiteral("ko_KR");
        QTest::newRow("Simplified Chinese") << QStringLiteral("zh_CN");
        QTest::newRow("Traditional Chinese") << QStringLiteral("zh_TW");
    }

    void narrowWindow()
    {
        QFETCH(QString, language);
        const QLocale locale(language);
        QTranslator translator;
        QVERIFY(Translations::load(translator, locale));
        QVERIFY(QCoreApplication::installTranslator(&translator));
        Desktop d;
        d.report();
        const auto status = d.device.batteryStatus();
        QVERIFY2(!status.contains("Left:") && !status.contains("Right:") && !status.contains("Case:"),
                 qPrintable(status));
        QCOMPARE(status.count('%'), 3);
        QVERIFY(status.contains("100") && status.contains("72"));
        if (locale.language() == QLocale::Turkish)
            QCOMPARE(status, QStringLiteral("Sol: %0, Sağ: %72, Kutu: %100"));
        if (language == "zh_CN")
            QCOMPARE(status, QStringLiteral("左耳 0%, 右耳 72%, 充电盒 100%"));
        d.device.setDeviceName("<b>Studio</b> & a very long device name");
        QVERIFY(d.open());
        d.window->resize(320, 300);
        QFont font = QGuiApplication::font();
        font.setPointSize(14);
        QVERIFY(d.window->setProperty("font", font));
        QVERIFY(d.window->setProperty("locale", locale));
        QTRY_VERIFY(d.onScreen("liveBattery"));
        // The four short Chinese labels may still fit in a single row. Check
        // the real layout here and force the two-row keyboard case separately.
        QTRY_VERIFY(d.visible("noiseMode3") && d.bounds("noiseModes").width() <= 288);
        QCOMPARE(d.item("deviceTitle")->property("textFormat").toInt(), int(Qt::PlainText));
        QVERIFY(!d.bounds("settingsButton").intersects(d.bounds("deviceTitle")));
        const auto modes = d.bounds("noiseModes");
        for (int i = 0; i < 4; ++i) {
            const auto name = QStringLiteral("noiseMode%1").arg(i);
            const auto r = d.bounds(name);
            QVERIFY2(!r.isEmpty() && modes.contains(r), qPrintable(name));
            const auto *text = d.item(name)->property("contentItem").value<QQuickItem *>();
            QVERIFY(text);
            QTRY_VERIFY(text->height() + 1 >= text->implicitHeight());
            QVERIFY(!text->property("truncated").toBool());
            for (int j = 0; j < i; ++j)
                QVERIFY(!r.intersects(d.bounds(QStringLiteral("noiseMode%1").arg(j))));
        }
        QVERIFY(d.capture(language + "-controls"));
        d.item("hearingSwitch")->forceActiveFocus(Qt::TabFocusReason);
        QTRY_VERIFY(d.onScreen("hearingSwitch"));
        QVERIFY(d.onScreen("settingsButton"));
        QVERIFY(d.capture(language + "-switches"));
        QVERIFY(d.onScreen("hearingSwitch"));

        d.disconnect();
        QTRY_VERIFY(d.onScreen("savedLevel0") && d.visible("savedLevel2"));
        QVERIFY(d.capture(language + "-history"));
        QVERIFY(d.onScreen("savedLevel0"));
        QTRY_VERIFY(d.reveal("homeScroll", "savedLevel2") && d.onScreen("savedLevel2"));
        for (int i = 0; i < 3; ++i) {
            const auto bounds = d.bounds(QStringLiteral("savedRow%1").arg(i));
            const auto time = d.bounds(QStringLiteral("savedTime%1").arg(i));
            const auto level = d.bounds(QStringLiteral("savedLevel%1").arg(i));
            QVERIFY(bounds.contains(time));
            QVERIFY(bounds.contains(level));
            QVERIFY(!time.intersects(level));
        }
        QCOMPARE(d.item("savedTime1")->property("text").toString(),
                 locale.toString(QDateTime::fromMSecsSinceEpoch(d.now), QLocale::ShortFormat));
        QVERIFY(d.capture(language + "-history-bottom"));
        QVERIFY(d.onScreen("savedLevel2"));
        d.click("settingsButton");
        QTRY_VERIFY(d.onScreen("backButton"));
        QTRY_VERIFY(d.reveal("settingsScroll", "rememberBattery") && d.onScreen("rememberBattery"));
        auto *label = d.item("rememberBattery")->property("contentItem").value<QQuickItem *>();
        QVERIFY(label);
        QVERIFY(label->height() >= label->implicitHeight() - 1);
        QVERIFY(!label->property("truncated").toBool());
        QVERIFY(d.capture(language + "-settings"));
        auto *panel = d.item("sharePanelBattery");
        QVERIFY(panel);
        auto *scroll = d.item("settingsScroll")->property("contentItem").value<QQuickItem *>();
        QVERIFY(scroll && scroll->setProperty("contentY", 0.0));
        panel->forceActiveFocus(Qt::TabFocusReason);
        QTRY_VERIFY(d.onScreen("sharePanelBattery"));
        auto *panelText = panel->property("contentItem").value<QQuickItem *>();
        auto *hint = d.item("panelSharingHint");
        QVERIFY(panelText && hint);
        QVERIFY(panelText->height() >= panelText->implicitHeight() - 1);
        QVERIFY(!panelText->property("truncated").toBool());
        QVERIFY(!panel->property("checked").toBool());
        const auto detail = hint->property("text");
        QVERIFY(!detail.toString().isEmpty());
        const auto viewport = scroll->mapRectToScene(scroll->boundingRect());
        auto hintVisible = [&] {
            return panel->parentItem()->height() <= viewport.height()
                ? viewport.adjusted(-1, -1, 1, 1).contains(d.bounds("panelSharingHint"))
                : qAbs(d.bounds("sharePanelBattery").top() - viewport.top()) <= 1;
        };
        QTRY_VERIFY_WITH_TIMEOUT(hintVisible(), 500);
        QVERIFY(d.capture(language + "-panel-setting"));
        d.click("sharePanelBattery");
        QTRY_VERIFY(d.app.value("sharePanelBattery").toBool());
        QTRY_VERIFY(hint->property("text") != detail);
        d.app.insert("panelBatteryActive", true);
        QTRY_COMPARE(hint->property("text"), detail);
        panel->forceActiveFocus();
        QTest::keyClick(d.window, Qt::Key_Space);
        QTRY_VERIFY(!d.app.value("sharePanelBattery").toBool());
        QVERIFY(!d.app.value("shareBattery").toBool() && d.history.enabled());
        d.item("rememberBattery")->forceActiveFocus();
        QTest::keyClick(d.window, Qt::Key_Space);
        QTRY_VERIFY(!d.history.enabled());
        QVERIFY2(d.warnings.isEmpty(), qPrintable(d.warnings.join('\n')));
    }

    void verticalKeysInTwoRowLayout()
    {
        Desktop d;
        d.report();
        QVERIFY(d.open());
        auto *modes = d.item("noiseModes");
        QVERIFY(modes);
        const QString phrase = QStringLiteral("A deliberately long translated listening mode");
        QVERIFY(modes->setProperty("model", QStringList{phrase, phrase, phrase, phrase}));
        QTRY_VERIFY(d.visible("noiseMode3") && d.bounds("noiseMode3").top() > d.bounds("noiseMode1").bottom());
        modes->forceActiveFocus();
        QTest::keyClick(d.window, Qt::Key_Up);
        QCOMPARE(d.app.selected, QList<int>({1}));
        QTest::keyClick(d.window, Qt::Key_Down);
        QCOMPARE(d.app.selected, QList<int>({1, 3}));
        QVERIFY2(d.warnings.isEmpty(), qPrintable(d.warnings.join('\n')));
    }

    void keyboardChangesSendOnlyUserRequests()
    {
        Desktop d;
        d.report();
        QVERIFY(d.open());
        QTRY_VERIFY(d.onScreen("noiseLevel"));
        QVERIFY(d.app.levels.isEmpty());
        QVERIFY(d.app.selected.isEmpty());
        d.item("noiseLevel")->forceActiveFocus();
        QTest::keyClick(d.window, Qt::Key_Right);
        QCOMPARE(d.app.levels, QList<int>({51}));
        d.item("noiseModes")->forceActiveFocus();
        QTest::keyClick(d.window, Qt::Key_Left);
        QCOMPARE(d.app.selected, QList<int>({2}));
        QTest::keyClick(d.window, Qt::Key_Home);
        QTest::keyClick(d.window, Qt::Key_4);
        QTest::keyClick(d.window, Qt::Key_4);
        QTest::keyClick(d.window, Qt::Key_End);
        QCOMPARE(d.app.selected, QList<int>({2, 0, 3}));
        d.device.receiveAdaptiveLevel(39);
        d.disconnect();
        QCOMPARE(d.app.levels.size(), 1);
        QCOMPARE(d.app.selected.size(), 3);
        QVERIFY2(d.warnings.isEmpty(), qPrintable(d.warnings.join('\n')));
    }

    void tabLeavesNoFocusedSwitchBelowTheViewport()
    {
        Desktop d;
        d.report();
        QVERIFY(d.open());
        d.window->resize(320, 220);
        QTRY_VERIFY(d.visible("hearingSwitch") && !d.onScreen("hearingSwitch"));
        d.item("conversationSwitch")->forceActiveFocus(Qt::TabFocusReason);
        QTest::keyClick(d.window, Qt::Key_Tab);
        QTRY_COMPARE_WITH_TIMEOUT(d.window->activeFocusItem(), d.item("hearingSwitch"), 500);
        QTRY_VERIFY_WITH_TIMEOUT(d.onScreen("hearingSwitch"), 500);
        QVERIFY(d.onScreen("settingsButton"));
        QTest::keyClick(d.window, Qt::Key_Backtab);
        QTRY_VERIFY(d.onScreen("conversationSwitch"));
        QVERIFY2(d.warnings.isEmpty(), qPrintable(d.warnings.join('\n')));
    }

    void themeForegroundIsLegible()
    {
        Desktop d;
        d.report();
        QVERIFY(d.open());
        QTRY_VERIFY(d.visible("noiseMode0"));
        const auto foreground = d.item("deviceTitle")->property("color").value<QColor>();
        QVERIFY(foreground.isValid());
        const auto *level = d.item("podLevelL");
        QVERIFY(level);
        QCOMPARE(level->property("text").toString(), "0%");
        QCOMPARE(level->opacity(), 1.);
        QCOMPARE(level->property("color").value<QColor>(), foreground);
        d.device.getEarDetection()->overrideEarDetectionStatus(false, false);
        for (const auto *item = level; item; item = item->parentItem())
            QCOMPARE(item->opacity(), 1.);
        for (const auto *control : {"noiseMode0", "hearingSwitch", "conversationSwitch"}) {
            auto *label = d.item(control)->property("contentItem").value<QQuickItem *>();
            QVERIFY(label);
            const auto color = label->property("color").value<QColor>();
            QVERIFY2(qAbs(color.lightness() - foreground.lightness()) < 50, control);
        }
        QVERIFY2(d.warnings.isEmpty(), qPrintable(d.warnings.join('\n')));
    }

    void offRestrictionAppliesToMouseKeyboardAndNewConnections()
    {
        Desktop d;
        d.app.insert("airpodsConnected", true);
        d.device.setOffAllowed(false);
        QVERIFY(d.open());
        QTRY_VERIFY(d.onScreen("noiseMode0"));
        auto *modes = d.item("noiseModes");
        auto *off = d.item("noiseMode0");
        QVERIFY(!off->isEnabled());
        d.click("noiseMode0");
        modes->forceActiveFocus();
        QTest::keyClick(d.window, Qt::Key_1);
        QVERIFY(d.app.selected.isEmpty());
        QTest::keyClick(d.window, Qt::Key_Right);
        QCOMPARE(d.app.selected, QList<int>{1});
        QTest::keyClick(d.window, Qt::Key_Left);
        QCOMPARE(d.app.selected, QList<int>{1});
        d.device.receiveNoiseControlMode(NoiseControlMode::Off);
        QCOMPARE(modes->property("currentIndex").toInt(), 0);
        QVERIFY(off->property("selected").toBool());
        QVERIFY(!off->isEnabled());
        QTest::keyClick(d.window, Qt::Key_Home);
        QCOMPARE(d.app.selected, QList<int>({1, 1}));
        d.device.prepareConnection(d.device.bluetoothAddress());
        QTRY_VERIFY(off->isEnabled());
        d.click("noiseMode0");
        QCOMPARE(d.app.selected, QList<int>({1, 1, 0}));
        QVERIFY2(d.warnings.isEmpty(), qPrintable(d.warnings.join('\n')));
    }

    void newConnectionStartsUnselected()
    {
        Desktop d;
        d.app.insert("airpodsConnected", true);
        QVERIFY(d.open());
        QTRY_VERIFY(d.onScreen("noiseModes"));
        auto *modes = d.item("noiseModes");
        QCOMPARE(modes->property("currentIndex").toInt(), -1);
        QVERIFY(!d.visible("noiseLevel"));
        d.click("noiseMode0");
        QCOMPARE(d.app.selected, QList<int>({0}));
        QCOMPARE(modes->property("currentIndex").toInt(), 0);
        d.device.receiveNoiseControlMode(NoiseControlMode::Adaptive);
        QTRY_VERIFY(d.onScreen("noiseLevel"));
        d.device.prepareConnection(d.device.bluetoothAddress());
        QCOMPARE(modes->property("currentIndex").toInt(), -1);
        QVERIFY(!d.visible("noiseLevel"));
        modes->forceActiveFocus();
        QTest::keyClick(d.window, Qt::Key_Right);
        QCOMPARE(d.app.selected, QList<int>({0, 0}));
        QVERIFY2(d.warnings.isEmpty(), qPrintable(d.warnings.join('\n')));
    }

    void midpointIsSelectableBeforeTheHeadphonesReportALevel()
    {
        Desktop d;
        d.report();
        QVERIFY(d.open());
        QTRY_VERIFY(d.onScreen("noiseLevel"));
        auto *label = d.item("adaptiveLevelValue");
        QVERIFY(label);
        QCOMPARE(label->property("text").toString(), QStringLiteral("—"));
        d.click("noiseLevel");
        QCOMPARE(d.app.levels, QList<int>{50});
        QCOMPARE(label->property("text").toString(), QStringLiteral("50…"));
        d.click("noiseLevel");
        QCOMPARE(d.app.levels, QList<int>{50});
        d.device.receiveAdaptiveLevel(50);
        QCOMPARE(label->property("text").toString(), QStringLiteral("50"));
        d.click("noiseLevel");
        QCOMPARE(d.app.levels, QList<int>{50});
        d.device.prepareConnection(d.device.bluetoothAddress());
        d.device.receiveNoiseControlMode(NoiseControlMode::Adaptive);
        QTRY_COMPARE(label->property("text").toString(), QStringLiteral("—"));
        QVERIFY2(d.warnings.isEmpty(), qPrintable(d.warnings.join('\n')));
    }

    void reportedLevelChangesNeverTriggerWritesAndFailedWritesRevert()
    {
        Desktop d;
        d.report();
        d.device.receiveAdaptiveLevel(17);
        d.app.writeSucceeds = false;
        QVERIFY(d.open());
        QTRY_VERIFY(d.onScreen("noiseLevel"));
        auto *slider = d.item("noiseLevel");
        auto *label = d.item("adaptiveLevelValue");
        QVERIFY(slider && label);
        QCOMPARE(slider->property("value").toReal(), 17.);
        d.device.receiveAdaptiveLevel(0);
        QCOMPARE(label->property("text").toString(), QStringLiteral("0"));
        d.device.receiveAdaptiveLevel(100);
        QCOMPARE(slider->property("value").toReal(), 100.);
        QVERIFY(d.app.levels.isEmpty());
        slider->forceActiveFocus();
        QTest::keyClick(d.window, Qt::Key_Left);
        QCOMPARE(d.app.levels, QList<int>{99});
        QCOMPARE(slider->property("value").toReal(), 100.);
        QCOMPARE(label->property("text").toString(), QStringLiteral("100"));
        d.device.receiveAdaptiveLevel(35);
        QCOMPARE(slider->property("value").toReal(), 35.);
        QCOMPARE(d.app.levels, QList<int>{99});
        QVERIFY2(d.warnings.isEmpty(), qPrintable(d.warnings.join('\n')));
    }

    void switchingModesMidDragCancelsThePreviousGesture()
    {
        Desktop d;
        d.report();
        d.device.receiveAdaptiveLevel(50);
        QVERIFY(d.open());
        QTRY_VERIFY(d.onScreen("noiseLevel"));
        const auto strip = d.bounds("noiseLevel");
        const auto start = strip.center().toPoint();
        const auto end = start + QPoint(qRound(strip.width() * .3), 0);
        QTest::mousePress(d.window, Qt::LeftButton, Qt::NoModifier, start);
        QTest::mouseMove(d.window, end);
        QVERIFY(d.item("noiseLevel")->property("value").toReal() > 70);
        d.device.receiveNoiseControlMode(NoiseControlMode::Transparency);
        QVERIFY(!d.visible("noiseLevel"));
        d.device.receiveAdaptiveLevel(24);
        d.device.receiveNoiseControlMode(NoiseControlMode::Adaptive);
        QTest::mouseRelease(d.window, Qt::LeftButton, Qt::NoModifier, end);
        QTRY_VERIFY(d.onScreen("noiseLevel"));
        QCOMPARE(d.item("noiseLevel")->property("value").toReal(), 24.);
        QVERIFY(d.app.levels.isEmpty());
        QVERIFY2(d.warnings.isEmpty(), qPrintable(d.warnings.join('\n')));
    }

    void dragCommitsOnceAndDisconnectCancels()
    {
        Desktop d;
        d.report();
        d.device.receiveAdaptiveLevel(50);
        QVERIFY(d.open());
        QTRY_VERIFY(d.onScreen("noiseLevel"));
        const auto slider = d.bounds("noiseLevel");
        const QPoint center = slider.center().toPoint();
        const QPoint eightTenths = center + QPoint(qRound(slider.width() * .3), 0);
        QTest::mouseClick(d.window, Qt::LeftButton, Qt::NoModifier, center);
        QVERIFY(d.app.levels.isEmpty());
        QTest::mousePress(d.window, Qt::LeftButton, Qt::NoModifier, center);
        QTest::mouseMove(d.window, eightTenths);
        QVERIFY(d.item("noiseLevel")->property("value").toReal() > 70);
        d.device.receiveAdaptiveLevel(28);
        QVERIFY(d.item("noiseLevel")->property("value").toReal() > 70);
        QVERIFY(d.app.levels.isEmpty());
        QTest::mouseRelease(d.window, Qt::LeftButton, Qt::NoModifier, eightTenths);
        QCOMPARE(d.app.levels.size(), 1);
        QVERIFY(d.app.levels.first() > 70);
        QVERIFY(d.device.adaptiveLevelPending());
        d.device.receiveAdaptiveLevel(d.app.levels.first());
        QCOMPARE(d.item("adaptiveLevelValue")->property("text").toString().toInt(), d.app.levels.first());

        QTest::mousePress(d.window, Qt::LeftButton, Qt::NoModifier, eightTenths);
        QTest::mouseMove(d.window, center);
        d.disconnect();
        QTest::mouseRelease(d.window, Qt::LeftButton, Qt::NoModifier, center);
        QCOMPARE(d.app.levels.size(), 1);
        QVERIFY2(d.warnings.isEmpty(), qPrintable(d.warnings.join('\n')));
    }
};

QTEST_MAIN(DesktopTest)
#include "desktop_test.moc"
