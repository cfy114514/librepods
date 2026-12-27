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
        QTest::newRow("Traditional Chinese") << QStringLiteral("zh_TW") << QStringLiteral("已連線");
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
        QVERIFY(!translator.translate("BatteryHistoryCard", "Last reported battery").isEmpty());
        for (const auto *part : {"Left earbud", "Right earbud", "Charging case", "Headphones"})
            QVERIFY(!translator.translate("BatteryHistory", part).isEmpty());
        QVERIFY(!translator.translate("Main", "Use theme color for tray battery").isEmpty());
        QVERIFY(!translator.translate("TrayIconManager", "Quit").isEmpty());
        QVERIFY(!translator.translate("TrayIconManager", "Charging").isEmpty());
        QVERIFY(!translator.translate("AirPodsTrayApp", "AirPods Disconnected").isEmpty());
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
