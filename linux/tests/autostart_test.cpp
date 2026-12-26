#include <QtTest>
#include <QTemporaryDir>
#include "autostartmanager.hpp"

class AutostartTest : public QObject
{
    Q_OBJECT

private slots:
    void initTestCase()
    {
        QVERIFY(profile.isValid());
        QVERIFY(qputenv("XDG_CONFIG_HOME", profile.path().toUtf8()));
        QCoreApplication::setApplicationName("librepods");
    }

    void optInOnly()
    {
        const QString file = profile.filePath("autostart/librepods.desktop");
        AutoStartManager manager;
        QSignalSpy spy(&manager, &AutoStartManager::autoStartEnabledChanged);
        QVERIFY(!manager.autoStartEnabled());
        QVERIFY(!QFile::exists(file));
        manager.setAutoStartEnabled(true);
        QVERIFY(manager.autoStartEnabled());
        QFile entry(file);
        QVERIFY(entry.open(QIODevice::ReadOnly));
        const QString contents = QString::fromUtf8(entry.readAll());
        entry.close();
        QCOMPARE(contents.count("\nExec="), 1);
        QVERIFY(contents.contains("\nExec=" + Autostart::command(QCoreApplication::applicationFilePath()) + "\n"));
        manager.setAutoStartEnabled(true);
        QCOMPARE(spy.size(), 1);
        QCOMPARE(spy.at(0).first().toBool(), true);
        manager.setAutoStartEnabled(false);
        manager.setAutoStartEnabled(false);
        QCOMPARE(spy.size(), 2);
        QCOMPARE(spy.at(1).first().toBool(), false);
        QVERIFY(!QFile::exists(file));
    }

    void failedWriteReportsActualState()
    {
        QTemporaryDir temp;
        QVERIFY(temp.isValid());
        QFile obstruction(temp.filePath("autostart"));
        QVERIFY(obstruction.open(QIODevice::WriteOnly));
        obstruction.close();
        QVERIFY(qputenv("XDG_CONFIG_HOME", temp.path().toUtf8()));
        AutoStartManager manager;
        QVERIFY(qputenv("XDG_CONFIG_HOME", profile.path().toUtf8()));
        QSignalSpy spy(&manager, &AutoStartManager::autoStartEnabledChanged);
        manager.setAutoStartEnabled(true);
        QVERIFY(!manager.autoStartEnabled());
        QCOMPARE(spy.size(), 1);
        QCOMPARE(spy.first().first().toBool(), false);
        QVERIFY(QFileInfo(obstruction).isFile());
    }

    void doesNotFollowBrokenEntryLink()
    {
        QTemporaryDir temp;
        QVERIFY(temp.isValid());
        QVERIFY(QDir(temp.path()).mkdir("autostart"));
        const auto target = temp.filePath("missing.desktop");
        const auto entry = temp.filePath("autostart/librepods.desktop");
        QVERIFY(QFile::link(target, entry));
        QVERIFY(qputenv("XDG_CONFIG_HOME", temp.path().toUtf8()));
        AutoStartManager manager;
        QVERIFY(qputenv("XDG_CONFIG_HOME", profile.path().toUtf8()));
        manager.setAutoStartEnabled(true);
        QVERIFY(!manager.autoStartEnabled());
        QVERIFY(QFileInfo(entry).isSymLink());
        QVERIFY(!QFile::exists(target));
    }

    void launchPath_data()
    {
        QTest::addColumn<QString>("executable");
        QTest::addColumn<bool>("wrapper");
        QTest::addColumn<QString>("expected");
        QTest::newRow("standalone") << "librepods" << false << "librepods";
        QTest::newRow("nix") << ".librepods-wrapped" << true << "librepods";
        QTest::newRow("missing wrapper") << ".librepods-wrapped" << false << ".librepods-wrapped";
        QTest::newRow("custom name") << "my-client" << true << "my-client";
    }

    void launchPath()
    {
        QFETCH(QString, executable);
        QFETCH(bool, wrapper);
        QFETCH(QString, expected);
        QTemporaryDir temp;
        QVERIFY(temp.isValid());
        QDir folder(temp.path());
        QVERIFY(folder.mkdir("Libre Pods"));
        QVERIFY(folder.cd("Libre Pods"));
        const QString binary = folder.filePath(executable);
        if (wrapper) {
            QFile launcher(folder.filePath("librepods"));
            QVERIFY(launcher.open(QIODevice::WriteOnly));
            launcher.close();
            QVERIFY(launcher.setPermissions(QFile::ReadOwner | QFile::ExeOwner));
        }
        QCOMPARE(Autostart::launcher(binary), folder.filePath(expected));
        const auto command = Autostart::command(Autostart::launcher(binary));
        QCOMPARE(command, "\"" + folder.filePath(expected) + "\" --hide");
    }

    void ignoreNonExecutableWrapper()
    {
        QFile launcher(profile.filePath("librepods"));
        QVERIFY(launcher.open(QIODevice::WriteOnly));
        launcher.close();
        const auto binary = profile.filePath(".librepods-wrapped");
        QCOMPARE(Autostart::launcher(binary), binary);
    }

    void wrappedClientRespectsPreviousSetting()
    {
        QTemporaryDir temp;
        QVERIFY(temp.isValid());
        QVERIFY(QDir(temp.path()).mkdir("autostart"));
        QFile previous(temp.filePath("autostart/.librepods-wrapped.desktop"));
        QVERIFY(previous.open(QIODevice::WriteOnly));
        previous.close();
        QVERIFY(qputenv("XDG_CONFIG_HOME", temp.path().toUtf8()));
        QCoreApplication::setApplicationName(".librepods-wrapped");
        AutoStartManager manager;
        QCoreApplication::setApplicationName("librepods");
        QVERIFY(qputenv("XDG_CONFIG_HOME", profile.path().toUtf8()));

        QVERIFY(manager.autoStartEnabled());
        const auto entry = temp.filePath("autostart/librepods.desktop");
        manager.setAutoStartEnabled(true);
        QVERIFY(!QFile::exists(entry));
        manager.setAutoStartEnabled(false);
        QVERIFY(!previous.exists());
        manager.setAutoStartEnabled(true);
        QVERIFY(QFile::exists(entry));
        QVERIFY(!previous.exists());
    }

    void desktopFieldEscapes()
    {
        const QString expected = "/usr/bin/env \"/home/test/100%%/\\\\$x\\\\\"/a\\\\\\\\b\" --hide";
        QCOMPARE(Autostart::command("/home/test/100%/$x\"/a\\b"), expected);
        QVERIFY(Autostart::command("relative").isEmpty());
        QVERIFY(Autostart::command("/tmp/a\nb").isEmpty());
        QVERIFY(Autostart::command("/tmp/a\rb").isEmpty());
        QVERIFY(Autostart::command("/tmp/a=b").isEmpty());
    }

private:
    QTemporaryDir profile;
};

QTEST_GUILESS_MAIN(AutostartTest)
#include "autostart_test.moc"
