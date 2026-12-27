#include "translations.hpp"

#include <QtTest>

class TranslationsTest : public QObject
{
    Q_OBJECT

private slots:
    void bundledLanguages_data()
    {
        QTest::addColumn<QString>("locale");
        QTest::addColumn<QString>("connected");
        QTest::newRow("Italian") << QStringLiteral("it_IT") << QStringLiteral("Connesso");
        QTest::newRow("Turkish") << QStringLiteral("tr_TR") << QStringLiteral("Bağlı");
        QTest::newRow("Korean") << QStringLiteral("ko_KR") << QStringLiteral("연결됨");
        QTest::newRow("Simplified Chinese") << QStringLiteral("zh_CN") << QStringLiteral("已连接");
        QTest::newRow("Traditional Chinese") << QStringLiteral("zh_TW") << QStringLiteral("已連線");
        QTest::newRow("Singapore") << QStringLiteral("zh_SG") << QStringLiteral("已连接");
        QTest::newRow("Hong Kong") << QStringLiteral("zh_HK") << QStringLiteral("已連線");
        QTest::newRow("Macao") << QStringLiteral("zh_MO") << QStringLiteral("已連線");
        QTest::newRow("Explicit script") << QStringLiteral("zh_Hant_CN") << QStringLiteral("已連線");
        QTest::newRow("Simplified script") << QStringLiteral("zh_Hans_TW") << QStringLiteral("已连接");
    }

    void bundledLanguages()
    {
        QFETCH(QString, locale);
        QFETCH(QString, connected);
        QTranslator translator;
        QVERIFY(Translations::load(translator, QLocale(locale)));
        QCOMPARE(translator.translate("Main", "Connected"), connected);
        QVERIFY(!translator.translate("Main", "Start Hidden (Tray Only)").isEmpty());
        QVERIFY(!translator.translate("Main", "Preferred audio codec").isEmpty());
        QVERIFY(!translator.translate("Main", "Share battery level with BlueZ").isEmpty());
        QVERIFY(!translator.translate("Main", "Adaptive noise level").isEmpty());
        QVERIFY(!translator.translate("Main", "Pause when removing AirPods").isEmpty());
        QVERIFY(!translator.translate("Main", "Bluetooth retry attempts").isEmpty());
        QVERIFY(!translator.translate("Main", "Only the latest level and time for each part are saved on this computer. Turn this off to clear them.").isEmpty());
        QVERIFY(!translator.translate("Main", "Remember battery levels for 7 days").isEmpty());
        QVERIFY(!translator.translate("Main", "Back").isEmpty());
        QVERIFY(!translator.translate("KeysQRDialog", "Magic Cloud Keys QR Code").isEmpty());
        QVERIFY(!translator.translate("KeysQRDialog", "This code contains private pairing data. Scan it only with a trusted device you own.").isEmpty());
        QVERIFY(!translator.translate("KeysQRDialog", "Could not create the QR code.").isEmpty());
        QVERIFY(!translator.translate("KeysQRDialog", "Close").isEmpty());
        QVERIFY(!translator.translate("BatteryHistoryCard", "Last reported battery").isEmpty());
        for (const auto *part : {"Left earbud", "Right earbud", "Charging case", "Headphones"})
            QVERIFY(!translator.translate("BatteryHistory", part).isEmpty());
        QVERIFY(!translator.translate("Main", "Use theme color for tray battery").isEmpty());
        QVERIFY(!translator.translate("TrayIconManager", "Quit").isEmpty());
        for (const auto *text : {"Control headphones", "Retry controls", "Connect headphones", "Disconnect headphones",
                                 "Connecting headphones…", "Disconnecting headphones…",
                                 "Connect %1", "Disconnect %1", "Could not connect headphones",
                                 "Could not disconnect headphones", "Check Bluetooth settings and try again."})
            QVERIFY2(!translator.translate("TrayIconManager", text).isEmpty(), text);
        for (const auto *text : {"Waiting for the headphones to confirm the level", "No level reported yet",
                                "Share battery levels with desktop panels",
                                "Panel sharing is unavailable. Check your session bus, then switch this off and back on.",
                                "Apps in this desktop session can read current and nearby battery levels, charging and connection status.",
                                "Choose headphones", "Controls unavailable", "Opening controls…", "Bluetooth connected",
                                "Switching controls leaves your audio output unchanged.",
                                "Waiting for the headphones to respond…",
                                "Audio output stays the same."})
            QVERIFY2(!translator.translate("Main", text).isEmpty(), text);
        QVERIFY(!translator.translate("TrayIconManager", "Charging").isEmpty());
        for (const auto *text : {"Active", "Headphones", "No battery report", "Last reported: %1", "System: %1%"}) {
            const auto label = translator.translate("TrayIconManager", text);
            QVERIFY2(!label.isEmpty(), text);
            if (QString::fromLatin1(text).contains("%1"))
                QVERIFY(label.arg(42).contains("42"));
        }
        for (const auto *part : {"Headset: %1%", "Left: %1%", "Right: %1%", "Case: %1%"}) {
            const auto formatted = translator.translate("DeviceInfo", part).arg(42);
            QVERIFY(formatted.contains("42%") || formatted.contains("%42"));
        }
        QVERIFY(!translator.translate("AirPodsTrayApp", "AirPods Disconnected").isEmpty());
    }

    void exactRegionalOverrideWinsOverBundledScriptFallback()
    {
        QTemporaryDir overrides;
        QVERIFY(overrides.isValid());
        // A different existing translation lets us distinguish which file was read.
        QVERIFY(QFile::copy(QStringLiteral(":/i18n/librepods_ko_KR.qm"),
                           overrides.filePath(QStringLiteral("librepods_zh_HK.qm"))));
        QTranslator translator;
        QVERIFY(Translations::load(translator, QLocale("zh_HK"), {overrides.path()}));
        QCOMPARE(translator.translate("Main", "Connected"), QStringLiteral("연결됨"));
        QVERIFY(Translations::load(translator, QLocale("zh_MO"), {overrides.path()}));
        QCOMPARE(translator.translate("Main", "Connected"), QStringLiteral("已連線"));
    }

    void unsupportedLanguageKeepsSourceText()
    {
        QTranslator translator;
        QVERIFY(!Translations::load(translator, QLocale("de_DE")));
        QVERIFY(translator.isEmpty());
    }
};

QTEST_GUILESS_MAIN(TranslationsTest)
#include "translations_test.moc"
