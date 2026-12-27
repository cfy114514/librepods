#include "bluetoothattempt.hpp"

#include <QBuffer>
#include <QCoreApplication>
#include <QtTest>

class BluetoothAttemptTest : public QObject
{
    Q_OBJECT
private slots:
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
