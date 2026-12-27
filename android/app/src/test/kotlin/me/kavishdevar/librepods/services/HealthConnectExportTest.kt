package me.kavishdevar.librepods.services

import androidx.health.connect.client.records.metadata.Device
import androidx.health.connect.client.records.metadata.Metadata
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.time.toJavaInstant
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.runTest
import me.kavishdevar.librepods.core.data.heartrate.HeartRateSample
import org.junit.Assert.*
import org.junit.Test

class HealthConnectExportTest {
    private var checks = 0
    private var failures = 0
    private var allowed = true
    private var permissionChangedAt = Long.MIN_VALUE
    private val batches = mutableListOf<List<HeartRateWrite>>()

    private fun item(time: Long, bpm: Int = 75) = HeartRateWrite(
        HeartRateSample(bpm, Instant.fromEpochMilliseconds(1_700_000_000_000L + time), time), 1.seconds
    )

    private fun exporter(
        now: () -> Long,
        check: suspend () -> Boolean = { allowed },
        write: suspend (List<HeartRateWrite>) -> Unit = { batches += it }
    ) = HealthConnectExport(
        canWrite = { checks++; check() }, write = write, unavailable = { failures++ },
        now = now, permissionChangedAt = { permissionChangedAt }
    )

    @Test fun oneHourOfSteadyReportsKeepsAllTimestampsAndChecksAccessAtBothEndsOfEachBatch() = runTest {
        val all = List(3600) { item(it * 1000L, 65 + it % 30) }
        exporter({ testScheduler.currentTime }).collect(flow {
            for (reading in all) {
                emit(reading)
                delay(1_000)
            }
        })
        assertEquals(all, batches.flatten())
        assertEquals(240, batches.size)
        assertEquals(480, checks)
        assertEquals(0, failures)
    }

    @Test fun aDeniedHourDoesNotKeepAskingForEveryReading() = runTest {
        allowed = false
        exporter({ testScheduler.currentTime }).collect(flow {
            repeat(3600) {
                emit(item(testScheduler.currentTime))
                delay(1_000)
            }
        })
        assertEquals(60, checks)
        assertTrue(batches.isEmpty())
        assertEquals(0, failures)
    }

    @Test fun changingPermissionDiscardsOldBatchesAndMakesANewGrantEffectiveImmediately() = runTest {
        val export = exporter({ testScheduler.currentTime })
        export.collect(flow {
            emit(item(0))
            delay(1000)
            allowed = false
            permissionChangedAt = testScheduler.currentTime
            emit(item(1_000))
            delay(1000)
            emit(item(2_000))
            delay(1000)
            allowed = true
            permissionChangedAt = testScheduler.currentTime
            emit(item(2999))
            delay(1000)
            emit(item(4_000))
            emit(null)
        })
        assertEquals(listOf(listOf(item(4_000))), batches)
    }

    @Test fun healthRecordsKeepTheMeasurementInstantAndBothOffsetsAcrossAClockChange() {
        val observed = Instant.parse("2026-03-29T01:00:00Z")
        val reading = HeartRateWrite(HeartRateSample(90, observed, 0), 1.seconds)
        val record = reading.toHealthRecord(ZoneId.of("Europe/Berlin"))
        assertEquals(ZoneOffset.ofHours(1), record.startZoneOffset)
        assertEquals(ZoneOffset.ofHours(2), record.endZoneOffset)
        assertEquals(observed.toJavaInstant(), record.samples.single().time)
        assertEquals(90L, record.samples.single().beatsPerMinute)
        assertEquals(record.startTime.plusSeconds(1), record.endTime)
        assertEquals(record.samples.single().time.plusMillis(1), record.endTime)
        assertEquals(Device.TYPE_HEARABLE, record.metadata.device?.type)
        assertEquals(Metadata.RECORDING_METHOD_AUTOMATICALLY_RECORDED, record.metadata.recordingMethod)
        val shortest = reading.copy(interval = 0.seconds).toHealthRecord(ZoneOffset.UTC)
        assertEquals(shortest.startTime.plusMillis(1), shortest.endTime)
    }

    @Test fun stopSilenceAndAReadingAtTheDeadlineEachFinishTheRightBatch() = runTest {
        exporter({ testScheduler.currentTime }).collect(flow {
            emit(null)
            delay(80_000)
            assertEquals(0, checks)
            emit(item(80_000))
            delay(15_000)
            emit(item(95_000))
            delay(1)
            assertEquals(listOf(listOf(item(80_000))), batches)
            emit(null)
            delay(1)
            assertEquals(2, batches.size)
            emit(item(95_002))
            delay(15_001)
            assertEquals(3, batches.size)
            emit(item(110_003))
        })
        assertEquals(listOf(80_000L, 95_000L, 95_002L, 110_003L).map { listOf(item(it)) }, batches)
    }

    @Test fun revocationBetweenReadsDropsTheUncommittedTailWithoutAnyActivityCallback() = runTest {
        exporter({ testScheduler.currentTime }).collect(flow {
            emit(item(0))
            delay(1000)
            allowed = false
            emit(null)
            delay(1)
            allowed = true
            emit(item(1001))
            delay(60_000)
            emit(item(61_001))
        })
        assertEquals(listOf(listOf(item(61_001))), batches)
        assertEquals(4, checks)
    }

    @Test fun aGrantDuringTheProviderCheckCannotAuthorizeAnEarlierReading() = runTest {
        exporter({ testScheduler.currentTime }, check = {
            if (checks == 1) delay(2000)
            true
        }).collect(flow {
            emit(item(0))
            delay(1000)
            permissionChangedAt = testScheduler.currentTime
            delay(5)
            emit(item(1_005))
        })
        assertEquals(listOf(listOf(item(1_005))), batches)
    }

    @Test fun aTimedOutProviderDoesNotReplaySamplesOrStarveTheSource() = runTest {
        var attempts = 0
        val source = mutableListOf<Long>()
        exporter({ testScheduler.currentTime }, write = {
            attempts++
            if (attempts == 1) awaitCancellation()
            batches += it
        }).collect(flow {
            repeat(81) {
                source += testScheduler.currentTime
                emit(item(testScheduler.currentTime))
                delay(1000)
            }
        })
        assertEquals(List(81) { it * 1000L }, source)
        assertEquals(1, failures)
        assertEquals(5, attempts)
        assertEquals((24..80).map { item(it * 1000L) }, batches.flatten())
    }

    @Test fun aProviderFailureNeverReplaysTheBatchOrRepeatsTheFailureForEveryReading() = runTest {
        var attempts = 0
        exporter({ testScheduler.currentTime }, write = {
            batches += it
            attempts++
            if (attempts == 1) throw SecurityException()
        }).collect(flow {
            repeat(75) {
                emit(item(testScheduler.currentTime))
                delay(1000)
            }
        })
        assertEquals(1, failures)
        assertEquals((0..74).filterNot { it in 15..18 }.map { item(it * 1000L) }, batches.flatten())
    }

    @Test fun persistentProviderFailuresBackOffAndNeverRunWithoutNewMeasurements() = runTest {
        val attempts = mutableListOf<Long>()
        exporter({ testScheduler.currentTime }, check = {
            attempts += testScheduler.currentTime
            throw IllegalStateException("Unavailable")
        }).collect(flow {
            repeat(141) {
                emit(item(testScheduler.currentTime))
                delay(1000)
            }
            delay(300_000)
        })
        assertEquals(listOf(0L, 5000L, 15_000L, 35_000L, 75_000L, 135_000L), attempts)
        assertEquals(attempts.size, failures)
        assertTrue(batches.isEmpty())
    }

    @Test fun anIndependentlyCancelledProviderCallDoesNotEndFutureExports() = runTest {
        exporter({ testScheduler.currentTime }, check = {
            if (checks == 1) throw kotlinx.coroutines.CancellationException("Provider cancelled")
            true
        }).collect(flow {
            emit(item(0))
            delay(5000)
            emit(item(5000))
        })
        assertEquals(1, failures)
        assertEquals(listOf(item(5000)), batches.single())
    }

    @Test fun aRestoredHistoryRowAndAnImpossibleReceiptTimeAreNotExported() = runTest {
        val history = item(0)
        exporter({ testScheduler.currentTime }).collect(flow {
            emit(history.copy(sample = history.sample.copy(receivedElapsedMillis = null)))
            emit(item(1000))
            emit(null)
        })
        assertTrue(batches.isEmpty())
        assertEquals(0, checks)
    }

    @Test fun retiringTheOwnerDropsPendingDataAndCancelsTheTimer() = runTest {
        val job = launch {
            exporter({ testScheduler.currentTime }).collect(flow {
                emit(item(0))
                awaitCancellation()
            })
        }
        runCurrent()
        assertEquals(1, checks)
        job.cancelAndJoin()
        advanceTimeBy(50_000)
        assertTrue(batches.isEmpty())
        assertEquals(0, failures)
    }
}
