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
