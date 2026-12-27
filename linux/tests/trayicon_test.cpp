#include "trayiconmanager.h"
#include <QApplication>
#include <QMenu>
#include <QPointer>
#include <QtTest>

namespace {
QRect paintedArea(const QImage &image)
{
    QRect area;
    for (int y = 0; y < image.height(); ++y) {
        for (int x = 0; x < image.width(); ++x) {
            if (image.pixelColor(x, y).alpha() > 0)
                area |= QRect(x, y, 1, 1);
        }
    }
    return area;
}

void saveSample(const QImage &image, const QString &label)
{
    const auto path = qEnvironmentVariable("LIBREPODS_TEST_IMAGE_DIR");
    if (!path.isEmpty())
        QVERIFY(image.save(QDir(path).filePath(label + ".png")));
}

QColor foreground(QSystemTrayIcon *tray)
{
    const auto image = tray->icon().pixmap(64).toImage();
    for (int y = 0; y < image.height(); ++y)
        for (int x = 0; x < image.width(); ++x)
            if (image.pixelColor(x, y).alpha() == 255)
                return image.pixelColor(x, y);
    return {};
}

void changeTheme(const QColor &color)
{
    auto palette = QApplication::palette();
    palette.setColor(QPalette::WindowText, color);
    QApplication::setPalette(palette);
    QCoreApplication::processEvents();
}
}

class TrayIconTest : public QObject
{
    Q_OBJECT
    const QPalette initialPalette = QApplication::palette();
private slots:
    void cleanup() { QApplication::setPalette(initialPalette); }

    void switchingDevicesClearsTheNoiseSelection()
    {
        using AirpodsTrayApp::Enums::NoiseControlMode;
        TrayIconManager manager;
        auto *tray = manager.findChild<QSystemTrayIcon *>();
        QVERIFY(tray && tray->contextMenu());
        const auto actions = tray->contextMenu()->actions();
        auto checkedModes = [&actions] {
            QList<int> result;
            for (const auto *action : actions)
                if (action->isChecked() && action->data().isValid())
                    result.append(action->data().toInt());
            return result;
        };

        manager.updateNoiseControlState(NoiseControlMode::Adaptive);
        QCOMPARE(checkedModes(), QList<int>({3}));
        manager.updateNoiseControlState(std::nullopt);
        QVERIFY(checkedModes().isEmpty());
        manager.updateNoiseControlState(NoiseControlMode::Off);
        QCOMPARE(checkedModes(), QList<int>({0}));
    }

    void themeIsOptInAndRedrawsWithoutAnotherBatteryPacket()
    {
        TrayIconManager manager;
        auto *tray = manager.findChild<QSystemTrayIcon *>();
        QVERIFY(tray);
        QSignalSpy changes(&manager, &TrayIconManager::trayUsesThemeColorChanged);
        QVERIFY(!manager.trayUsesThemeColor());
        manager.updateBatteryStatus("Max 100%", 100);
        const auto key = tray->icon().cacheKey();
        changeTheme(Qt::black);
        QCOMPARE(tray->icon().cacheKey(), key);
        QCOMPARE(foreground(tray), QColor(Qt::white));
        manager.setTrayUsesThemeColor(true);
        manager.setTrayUsesThemeColor(true);
        QCOMPARE(changes.count(), 1);
        QCOMPARE(foreground(tray), QColor(Qt::black));
        saveSample(tray->icon().pixmap(64).toImage(), "theme-100");
        changeTheme(Qt::darkBlue);
        QCOMPARE(foreground(tray), QColor(Qt::darkBlue));
        manager.setTrayUsesThemeColor(false);
        QCOMPARE(changes.count(), 2);
        QCOMPARE(foreground(tray), QColor(Qt::white));
        QVERIFY(tray->toolTip().endsWith("Max 100%"));
    }

    void themeChangeCannotResurrectADisconnectedAccessory()
    {
        TrayIconManager manager;
        auto *tray = manager.findChild<QSystemTrayIcon *>();
        QVERIFY(tray);
        const auto initial = tray->icon().pixmap(32).toImage();
        manager.updateBatteryStatus("Max 42%", 42);
        manager.resetTrayIcon();
        manager.setTrayUsesThemeColor(true);
        changeTheme(Qt::darkGreen);
        QCOMPARE(tray->icon().pixmap(32).toImage(), initial);
        QVERIFY(tray->toolTip().isEmpty());
        manager.updateBatteryStatus("Left 42%", 42);
        QCOMPARE(foreground(tray), QColor(Qt::darkGreen));
    }

    void activationAndContextClicksStaySeparate()
    {
        TrayIconManager manager;
        auto *tray = manager.findChild<QSystemTrayIcon *>();
        QVERIFY(tray);
        QSignalSpy opens(&manager, &TrayIconManager::trayClicked);
        tray->activated(QSystemTrayIcon::Context);
        QCOMPARE(opens.count(), 0);
        tray->activated(QSystemTrayIcon::Trigger);
        QCOMPARE(opens.count(), 1);
    }

    void everyPercentageFitsWithRoomForAntialiasing()
    {
        TrayIconManager manager;
        auto *tray = manager.findChild<QSystemTrayIcon *>();
        QVERIFY(tray);
        int clipped = 0;
        int small = 0;
        for (int value = 0; value <= 100; ++value) {
            // Do not reparse numbers from the localized tooltip to choose what to paint.
            manager.updateBatteryStatus("Case 31% · Headphones 90%", value);
            const QImage image = tray->icon().pixmap(64).toImage();
            if (value == 0 || value == 8 || value == 42 || value == 99 || value == 100)
                saveSample(image, QString("white-%1").arg(value, 3, 10, QChar('0')));
            const QRect area = paintedArea(image);
            QVERIFY(!area.isEmpty());
            if (!image.rect().adjusted(1, 1, -1, -1).contains(area))
                ++clipped;
            if (image.width() < 64 || area.height() < 18)
                ++small;
        }
        QCOMPARE(clipped, 0);
        QCOMPARE(small, 0);
    }

    void everyChargingPercentageFitsAndRemainsVisibleWhenScaled()
    {
        TrayIconManager manager;
        auto *tray = manager.findChild<QSystemTrayIcon *>();
        QVERIFY(tray);
        for (int value = 0; value <= 100; ++value) {
            manager.updateBatteryStatus("Headphones", value, true);
            const auto image = tray->icon().pixmap(64).toImage();
            QVERIFY(image.rect().adjusted(1, 1, -1, -1).contains(paintedArea(image)));
            for (int size : {16, 22, 24, 32}) {
                const auto scaled = tray->icon().pixmap(size).toImage();
                const auto bolt = scaled.copy(0, 0, size, size / 4);
                const auto digits = scaled.copy(0, size / 3, size, size * 2 / 3);
                QVERIFY(!paintedArea(bolt).isEmpty());
                QVERIFY(paintedArea(digits).height() >= size / 4);
            }
            if (value == 100)
                saveSample(image, "charging-100");
        }
    }

    void identicalLevelsOnlyRefreshTheTooltip()
    {
        TrayIconManager manager;
        auto *tray = manager.findChild<QSystemTrayIcon *>();
        QVERIFY(tray);
        manager.updateBatteryStatus("Left 0%", 0);
        const auto key = tray->icon().cacheKey();
        manager.updateBatteryStatus("Right 0%", 0);
        QVERIFY(tray->toolTip().endsWith("Right 0%"));
        QCOMPARE(tray->icon().cacheKey(), key);
        manager.updateBatteryStatus("Right 1%", 1);
        QVERIFY(tray->icon().cacheKey() != key);
    }

    void chargeChangesAtTheSameLevelRemainVisibleWithOrWithoutThemeColors()
    {
        TrayIconManager manager;
        auto *tray = manager.findChild<QSystemTrayIcon *>();
        QVERIFY(tray);
        manager.updateBatteryStatus("Left 42%", 42);
        const auto plain = tray->icon().pixmap(64).toImage();
        manager.updateBatteryStatus("Left 42%", 42, true);
        const auto charged = tray->icon().pixmap(64).toImage();
        QVERIFY(paintedArea(charged).top() < paintedArea(plain).top());
        QCOMPARE(foreground(tray), QColor(Qt::white));
        QVERIFY(tray->toolTip().contains("Charging"));
        const auto key = tray->icon().cacheKey();
        manager.updateBatteryStatus("Left 42%", 42, true);
        QCOMPARE(tray->icon().cacheKey(), key);
        manager.setTrayUsesThemeColor(true);
        auto palette = QApplication::palette();
        palette.setColor(QPalette::WindowText, Qt::black);
        palette.setColor(QPalette::Window, Qt::white);
        QApplication::setPalette(palette);
        QCoreApplication::processEvents();
        const auto darkInk = foreground(tray);
        QVERIFY(darkInk.green() > darkInk.red());
        QVERIFY(darkInk.lightness() < 128);
        saveSample(tray->icon().pixmap(64).toImage(), "charging-light");
        palette.setColor(QPalette::WindowText, Qt::white);
        palette.setColor(QPalette::Window, Qt::black);
        QApplication::setPalette(palette);
        QCoreApplication::processEvents();
        const auto lightInk = foreground(tray);
        QVERIFY(lightInk.green() > lightInk.red());
        QVERIFY(lightInk.lightness() > 128);
        saveSample(tray->icon().pixmap(64).toImage(), "charging-dark");
        manager.updateBatteryStatus("Left 42%", 42, false);
        QCOMPARE(tray->icon().pixmap(64).toImage(), plain);
        QVERIFY(!tray->toolTip().contains("Charging"));
    }

    void invalidReadingsRestoreTheFallbackAndClearTheTooltip()
    {
        TrayIconManager manager;
        auto *tray = manager.findChild<QSystemTrayIcon *>();
        QVERIFY(tray);
        const auto initial = tray->icon().pixmap(32).toImage();
        QVERIFY(!initial.isNull());
        for (int level : {-1, 101, 127, 255}) {
            manager.updateBatteryStatus("Max", 100);
            manager.updateBatteryStatus("Unknown", level);
            QVERIFY(tray->toolTip().isEmpty());
            QCOMPARE(tray->icon().pixmap(32).toImage(), initial);
        }
    }

    void contextMenuCannotOutliveItsManager()
    {
        QPointer<QMenu> menu;
        {
            TrayIconManager manager;
            auto *tray = manager.findChild<QSystemTrayIcon *>();
            QVERIFY(tray);
            menu = tray->contextMenu();
            QVERIFY(menu);
        }
        QVERIFY(menu.isNull());
    }
};

QTEST_MAIN(TrayIconTest)
#include "trayicon_test.moc"
