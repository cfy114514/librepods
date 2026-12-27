#include "bluetoothattempt.hpp"
#include "accessorycontrols.hpp"

#include <QBuffer>
#include <QCoreApplication>
#include <QtTest>

class BluetoothAttemptTest : public QObject
{
    Q_OBJECT
private slots:
    void onlyConnectionChangesCanSelectAnOwner()
    {
        AccessoryControls controls;
        QSignalSpy opens(&controls, &AccessoryControls::openRequested);
        QSignalSpy lost(&controls, &AccessoryControls::targetLost);
        QSignalSpy choices(&controls, &AccessoryControls::choicesChanged);
        ConnectedAccessories devices{{"b", {"Desk", 0}}};
        controls.update(devices, {});
        QCOMPARE(controls.target(), "b");
        QVERIFY(controls.manageAudioProfile() && controls.opening());
        controls.ready("b");
        QVERIFY(!controls.opening() && !controls.canRetry());
        devices["a"] = {"Desk", 5};
        controls.update(devices, "a");
        QCOMPARE(controls.currentIndex(), 1);
        QCOMPARE(controls.names(), QStringList({"Desk #1", "Desk #2"}));
        for (int i = 0; i <= 100; ++i) {
            devices["a"].systemBattery = i;
            controls.update(devices, "a");
        }
        QCOMPARE(choices.size(), 2);
        QCOMPARE(opens.size(), 1);
        QCOMPARE(lost.size(), 0);
        const auto revision = controls.revision();
        devices["a"].name = "Train";
        controls.update(devices, {});
        QCOMPARE(controls.names(), QStringList({"Train", "Desk"}));
        QVERIFY(!controls.choose(0, revision));
        QVERIFY(!controls.choose(-1, controls.revision()));
        QVERIFY(!controls.choose(2, controls.revision()));
        QVERIFY(!controls.choose(1, controls.revision()));
        QCOMPARE(controls.target(), "b");
        QVERIFY(controls.choose(0, controls.revision()));
        QCOMPARE(opens.size(), 2);
        QCOMPARE(controls.target(), "a");
        QVERIFY(!controls.manageAudioProfile() && controls.opening());
        controls.failed("b");
        QVERIFY(!controls.canRetry() && !controls.retry());
        controls.ready("a");
        devices.remove("a");
        controls.update(devices, "a");
        QCOMPARE(lost.size(), 1);
        QCOMPARE(lost.first()[0].toString(), "a");
        QCOMPARE(opens.size(), 3);
        QCOMPARE(controls.target(), "b");
        QVERIFY(!controls.manageAudioProfile());
        controls.update({}, "b");
        QCOMPARE(lost.size(), 2);
        QCOMPARE(controls.currentIndex(), -1);
        QVERIFY(controls.names().isEmpty() && !controls.opening() && !controls.canRetry());
        QVERIFY(!controls.retry());
        controls.update(devices, {});
        QVERIFY(controls.manageAudioProfile());
    }

    void multipleAtLaunchNeedASavedOrExplicitChoice()
    {
        const ConnectedAccessories devices{{"a", {"<b>Headphones</b>\nDesk\u202e"}},
                                            {"b", {"AA:BB:CC:DD:EE:FF"}}, {"c", {"Studio"}}};
        AccessoryControls controls;
        QSignalSpy opens(&controls, &AccessoryControls::openRequested);
        controls.update(devices, "absent");
        QVERIFY(controls.needsChoice());
        QVERIFY(opens.isEmpty());
        QCOMPARE(controls.currentIndex(), -1);
        for (const auto &name : controls.names()) {
            QVERIFY(!name.contains("AA:BB"));
            QVERIFY(!name.contains('<') && !name.contains('\n') && !name.contains(QChar(0x202e)));
        }
        const auto old = controls.revision();
        QVERIFY(controls.choose(1, old));
        QVERIFY(!controls.needsChoice());
        QCOMPARE(controls.target(), "b");
        auto remaining = devices;
        remaining.remove("b");
        controls.update(remaining, "b");
        QVERIFY(controls.target().isEmpty());
        QVERIFY(controls.needsChoice());
        QVERIFY(!controls.choose(1, old));
        QCOMPARE(opens.size(), 1);
        remaining.remove("a");
        controls.update(remaining, "b");
        QVERIFY(!controls.needsChoice());
        QCOMPARE(controls.target(), "c");
        QVERIFY(!controls.manageAudioProfile());

        AccessoryControls saved;
        saved.update(devices, "c");
        QVERIFY(!saved.needsChoice());
        QCOMPARE(saved.target(), "c");
        QVERIFY(!saved.manageAudioProfile());
    }

    void exhaustedRetriesAreManualAndScopedToTheSelectedPair()
    {
        AccessoryControls controls;
        ConnectedAccessories devices{{"a", {"Desk"}}};
        QSignalSpy opens(&controls, &AccessoryControls::openRequested);
        controls.update(devices, {});
        QVERIFY(!controls.retry());
        controls.failed("a");
        QVERIFY(controls.canRetry() && !controls.opening());
        devices["b"] = {"Train"};
        controls.update(devices, "b");
        QCOMPARE(opens.size(), 1);
        QVERIFY(controls.retry());
        QVERIFY(!controls.retry());
        QCOMPARE(opens.size(), 2);
        QCOMPARE(controls.target(), "a");
        QVERIFY(!controls.manageAudioProfile());
        controls.ready("a");
        QVERIFY(!controls.canRetry() && !controls.opening());
        controls.retrying("a");
        QVERIFY(controls.opening());
        controls.failed("a");
        QVERIFY(controls.choose(0, controls.revision()));
        QCOMPARE(opens.size(), 3);
        controls.update({}, {});
        controls.failed("a");
        QVERIFY(!controls.retry() && !controls.canRetry());
    }

    void openingDeadlineIsCancelledOnSuccessFailureOrRetirement()
    {
        int timeouts = 0;
        int retries = 0;
        const auto timedOut = [&] { ++timeouts; };
        BluetoothAttempt connected(this), retired(this), failed(this), retrying(this), stalled(this);
        for (auto *attempt : {&connected, &retired, &failed, &retrying}) {
            attempt->watchOpening(0, timedOut);
            QVERIFY(!attempt->pending());
        }
        connected.connected();
        retired.retire();
        QVERIFY(!failed.retry(0, [](int) {}));
        QVERIFY(retrying.retry(2, [&](int) { ++retries; }, 0));
        retrying.watchOpening(0, timedOut);
        retrying.disconnected();
        QVERIFY(retrying.pending());
        stalled.watchOpening(0, [&] {
            ++timeouts;
            stalled.disconnected();
            QVERIFY(stalled.retry(2, [&](int n) { retries += n; }, 0));
            QVERIFY(!stalled.retry(2, [&](int) { retries += 100; }, 0));
        });
        QTRY_COMPARE_WITH_TIMEOUT(retries, 2, 500);
        QCOMPARE(timeouts, 1);
        QCOMPARE(stalled.retries(), 1);
        QVERIFY(!stalled.pending());
    }

    void writesRequireAnActiveConnectionAndTheWholePacket()
    {
        BluetoothAttempt attempt(this);
        QBuffer channel;
        QVERIFY(!attempt.write(channel, "command"));
        QVERIFY(channel.open(QIODevice::WriteOnly));
        QVERIFY(!attempt.write(channel, {}));
        QVERIFY(attempt.write(channel, "command"));
        class PartialWrite final : public QBuffer
        {
            qint64 writeData(const char *, qint64 length) override { return length - 1; }
        } shortChannel;
        QVERIFY(shortChannel.open(QIODevice::WriteOnly));
        QVERIFY(!attempt.write(shortChannel, "command"));
        attempt.retire();
        QVERIFY(!attempt.write(channel, "stale"));
        QCOMPARE(channel.data(), QByteArray("command"));
    }

    void retryBackoffResetsOnSuccess()
    {
        BluetoothAttempt attempt(this);
        for (int n = 1; n <= 5; ++n) {
            QCOMPARE(attempt.retryDelayMs(), qMin(n, 4) * 1500);
            QVERIFY(attempt.retry(5, [](int) {}, 0));
            QTRY_COMPARE(attempt.retries(), n);
        }
        QVERIFY(!attempt.retry(5, [](int) {}));
        attempt.connected();
        QCOMPARE(attempt.retryDelayMs(), 1500);
        QCOMPARE(attempt.retries(), 0);
    }

    void linkCleanupBelongsOnlyToOneEstablishedSocket()
    {
        BluetoothAttempt attempt(this);
        int calls = 0;
        attempt.disconnected();
        attempt.connected([&]() {
            ++calls;
            attempt.disconnected(); // Immediate follow-up signal from close().
        });
        attempt.disconnected();
        QCOMPARE(calls, 1);
        attempt.disconnected();
        attempt.retire();
        QCOMPARE(calls, 1);

        BluetoothAttempt replacement(this);
        replacement.connected([&]() { ++calls; });
        attempt.disconnected();
        QCOMPARE(calls, 1);
        replacement.retire(); // Local handoff, no disconnect signal required.
        replacement.disconnected();
        QCOMPARE(calls, 2);
    }

    void duplicateErrorsQueueOnlyOneRetry()
    {
        BluetoothAttempt attempt(this);
        QList<int> retries;
        const auto retry = [&retries](int number) { retries.append(number); };
        QVERIFY(attempt.retry(2, retry, 0));
        QVERIFY(!attempt.retry(2, retry, 0));
        QCOMPARE(attempt.retries(), 0);
        QTRY_COMPARE(retries.size(), 1);
        QCOMPARE(retries.first(), 1);
        QVERIFY(!attempt.pending());
    }

    void exhaustionPersistsUntilConnectionSuccess()
    {
        BluetoothAttempt attempt(this, 2);
        int number = -1;
        const auto count = [&number](int retry) { number = retry; };
        QVERIFY(!attempt.retry(2, count, 0));
        QVERIFY(!attempt.retry(2, count, 0));
        QVERIFY(attempt.retry(3, count, 0));
        QTRY_COMPARE(number, 3);
        QVERIFY(!attempt.retry(3, count, 0));
        attempt.connected();
        QCOMPARE(attempt.retries(), 0);
        QVERIFY(attempt.retry(3, count, 0));
        QTRY_COMPARE(number, 1);
    }

    void recoveryBeforeTimeoutCancelsOnlyTheRetry()
    {
        BluetoothAttempt attempt(this, 1);
        int calls = 0;
        QVERIFY(attempt.retry(3, [&calls](int) { calls += 100; }, 0));
        attempt.later(0, [&calls]() { ++calls; });
        attempt.connected();
        QVERIFY(!attempt.pending());
        QTRY_COMPARE(calls, 1);
        QCOMPARE(attempt.retries(), 0);
    }

    void retirePreventsQueuedPacketsAndRetriesBeforeDeferredDeletion()
    {
        BluetoothAttempt previous(this);
        QList<int> events;
        previous.later(0, [&events]() { events.append(1); });
        QVERIFY(previous.retry(2, [&events](int) { events.append(2); }, 0));
        previous.retire();
        QVERIFY(!previous.retry(2, [&events](int) { events.append(3); }, 0));
        BluetoothAttempt replacement(this);
        replacement.later(0, [&events]() { events.append(4); });
        replacement.later(0, [&events]() { events.append(5); });
        QTRY_COMPARE(events.size(), 2);
        QCOMPARE(events, QList<int>({4, 5}));
    }

    void destroyingTheSocketCancelsItsWork()
    {
        bool called = false;
        {
            QObject socket;
            auto *attempt = new BluetoothAttempt(&socket);
            attempt->later(0, [&called]() { called = true; });
            QVERIFY(attempt->retry(1, [&called](int) { called = true; }, 0));
        }
        QCoreApplication::processEvents();
        QVERIFY(!called);
    }
};

QTEST_GUILESS_MAIN(BluetoothAttemptTest)
#include "bluetoothattempt_test.moc"
