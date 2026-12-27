@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
package app.spectra

import app.spectra.data.RecordReader
import app.spectra.data.Records
import app.spectra.system.processOutput
import app.spectra.system.boundedIo
import app.spectra.system.recoverAttempt
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class RecoveryTest {
    @Test fun slowRecoveryCanFinishAndStopsOnceTheJournalIsClear() = runTest {
        var pending = true
        repeat(5) {
            assertTrue(recoverAttempt({ pending }) { delay(12_000) })
        }
        assertFalse(recoverAttempt({ pending }) { delay(24_000); pending = false })
        assertFalse(recoverAttempt({ pending }) { fail("Unexpected recovery") })
        assertEquals(84_000L,currentTime)
    }

    @Test fun stuckRecoveryReschedulesAndExternalCancellationIsNotSwallowed() = runTest {
        assertTrue(recoverAttempt({ true }) { awaitCancellation() })
        assertEquals(60_000L,currentTime)
        assertTrue(recoverAttempt({ true }) { throw IOException() })
        assertNull(withTimeoutOrNull(1_000) { recoverAttempt({ true }) { awaitCancellation() } })
    }

    @Test(timeout=5000) fun blockedStartReleasesTheQueueAndClosesALateHandle() = runBlocking {
        val release = CountDownLatch(1)
        val closed = CountDownLatch(1)
        val started = CountDownLatch(1)
        try {
            val failure = runCatching {
                boundedIo(300,discard = { _: String -> closed.countDown() }) {
                    started.countDown()
                    release.await(4,TimeUnit.SECONDS)
                    "late"
                }
            }
            assertTrue(failure.exceptionOrNull() is IOException)
            assertEquals(0L,started.count)
            assertEquals("next",boundedIo(1000) { "next" })
        } finally { release.countDown() }
        assertTrue(closed.await(1,TimeUnit.SECONDS))
    }

    @Test fun storageRetriesTransientFailureAndReportsPermanentFailure() = runTest {
        val expected = Records(original=137,ready=true)
        var reads = 0
        val reader = RecordReader(flow {
            if (++reads < 5) throw IOException()
            emit(expected)
        },backgroundScope)
        runCurrent()
        assertTrue(runCatching { reader.ready() }.exceptionOrNull() is IOException)
        advanceTimeBy(6000)
        assertEquals(4,reads)
        assertTrue(reader.state.value.failed)
        reader.retry()
        runCurrent()
        assertEquals(expected,reader.ready())
        assertEquals(5,reads)
    }

    @Test fun storageRetriesDoNotDiscardTheLastGoodRecord() = runTest {
        val expected = Records(original=126,ready=true)
        var attempts = 0
        val reader = RecordReader(flow {
            emit(expected)
            if (++attempts == 1) throw IOException()
        },backgroundScope)
        runCurrent()
        assertTrue(reader.state.value.failed)
        assertEquals(126,reader.state.value.original)
        advanceTimeBy(350)
        assertEquals(expected,reader.ready())
    }

    @Test fun stalledFirstReadIsBounded() = runTest {
        val reader = RecordReader(flow { awaitCancellation() },backgroundScope)
        assertTrue(runCatching { reader.ready() }.exceptionOrNull() is IOException)
        assertTrue(reader.state.value.failed)
        assertTrue(currentTime <= 7000)
    }

    private class HeldPipe : InputStream() {
        val closed = CountDownLatch(1)
        override fun read(): Int {
            closed.await(5,TimeUnit.SECONDS)
            return -1
        }
        override fun close() { closed.countDown() }
    }

    @Test(timeout=5000) fun bothPipesHaveADeadlineEvenAfterSuccessfulExit() = runBlocking {
        val out = HeldPipe()
        val err = HeldPipe()
        val stopped = CountDownLatch(1)
        val failure = runCatching { processOutput(arrayOf("test"),false,150,out,err,stopped::countDown){0} }
        assertTrue(failure.exceptionOrNull() is IOException)
        for (done in listOf(out.closed,err.closed,stopped)) assertTrue(done.await(1,TimeUnit.SECONDS))
        val result = processOutput(arrayOf("test"),false,1500,"ok".byteInputStream(),"".byteInputStream(),{}){0}
        assertEquals("ok",result.trim())
    }
}
