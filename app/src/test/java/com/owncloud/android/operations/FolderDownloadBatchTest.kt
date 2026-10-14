/*
 * Nextcloud - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.owncloud.android.operations

import com.owncloud.android.datamodel.OCFile
import com.owncloud.android.lib.common.OwnCloudClient
import com.owncloud.android.lib.common.operations.OperationCancelledException
import com.owncloud.android.lib.common.operations.RemoteOperationResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import java.io.IOException
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

@Suppress("DEPRECATION")
class FolderDownloadBatchTest {
    private val client = mock<OwnCloudClient>()

    @Test
    fun fourDownloadsOverlapButCallbacksKeepSubmissionOrderOnTheCallerThread() {
        val started = CountDownLatch(PARALLELISM)
        val laterFinished = CountDownLatch(PARALLELISM - 1)
        val gates = List(PARALLELISM) { CountDownLatch(1) }
        val active = AtomicInteger()
        val peak = AtomicInteger()
        val created = AtomicInteger()
        val completed = Collections.synchronizedList(mutableListOf<Int>())
        val executor = Executors.newSingleThreadExecutor()
        try {
            val run = executor.submit {
                val caller = Thread.currentThread()
                FolderDownloadBatch(client, { false }, { file ->
                    val index = created.getAndIncrement()
                    operation(file) {
                        peak.accumulateAndGet(active.incrementAndGet(), ::maxOf)
                        try {
                            started.countDown()
                            gates.getOrNull(index)?.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)
                            if (index in 1 until PARALLELISM) laterFinished.countDown()
                            success()
                        } finally {
                            active.decrementAndGet()
                        }
                    }
                }).use { batch ->
                    repeat(PARALLELISM + 1) { index ->
                        batch.download(file(index)) { _, result ->
                            assertEquals(caller, Thread.currentThread())
                            assertTrue(result.isSuccess)
                            completed.add(index)
                        }
                    }
                    batch.finish()
                }
            }
            await(started)
            gates.drop(1).forEach { it.countDown() }
            await(laterFinished)
            assertTrue(completed.isEmpty())
            assertEquals(PARALLELISM, created.get())
            gates.first().countDown()
            run.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            assertEquals((0..PARALLELISM).toList(), completed)
            assertEquals(PARALLELISM, peak.get())
            assertEquals(0, active.get())
        } finally {
            gates.forEach { it.countDown() }
            executor.shutdownNow()
        }
    }

    @Test
    fun failedTransfersAreReportedWithoutDiscardingOtherResultsOrDownloadingDuplicates() {
        val results = mutableListOf<Boolean>()
        val operations = mutableListOf<DownloadFileOperation>()
        FolderDownloadBatch(client, { false }, { file ->
            operation(file) {
                if (file.remotePath == "/0.txt") throw IOException("network failure")
                success()
            }.also { operations.add(it) }
        }).use { batch ->
            repeat(SAMPLE_FILES) { index ->
                batch.download(file(index)) { _, result -> results.add(result.isSuccess) }
            }
            batch.download(file(0)) { _, _ -> throw AssertionError("duplicate callback") }
            batch.finish()
        }
        assertEquals(listOf(false, true, true), results)
        assertEquals(SAMPLE_FILES, operations.size)
    }

    @Test
    fun cancellingAFullWindowStopsEveryActiveOperationWithoutPublishingOrStartingTheNextFile() {
        val started = CountDownLatch(PARALLELISM)
        val release = CountDownLatch(1)
        val cancelled = AtomicBoolean()
        val active = AtomicInteger()
        val operations = Collections.synchronizedList(mutableListOf<DownloadFileOperation>())
        val callbacks = AtomicInteger()
        val executor = Executors.newSingleThreadExecutor()
        try {
            val run = executor.submit {
                FolderDownloadBatch(client, cancelled::get, { file ->
                    operation(file) {
                        active.incrementAndGet()
                        try {
                            started.countDown()
                            release.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)
                            success()
                        } finally {
                            active.decrementAndGet()
                        }
                    }.also { operation ->
                        operations.add(operation)
                        doAnswer { release.countDown() }.whenever(operation).cancel()
                    }
                }).use { batch ->
                    repeat(PARALLELISM + 1) { batch.download(file(it)) { _, _ -> callbacks.incrementAndGet() } }
                    batch.finish()
                }
            }
            await(started)
            cancelled.set(true)
            val failure = assertThrows(ExecutionException::class.java) {
                run.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            }
            assertTrue(failure.cause is OperationCancelledException)
            assertEquals(PARALLELISM, operations.size)
            assertEquals(0, callbacks.get())
            assertEquals(0, active.get())
            operations.forEach { verify(it).cancel() }
        } finally {
            cancelled.set(true)
            release.countDown()
            executor.shutdownNow()
        }
    }

    @Test
    fun encryptedDownloadsWaitForOtherTransfersAndFinishBeforeTheNextFileStarts() {
        val firstStarted = CountDownLatch(1)
        val encryptedStarted = CountDownLatch(1)
        val releaseFirst = CountDownLatch(1)
        val releaseEncrypted = CountDownLatch(1)
        val active = AtomicInteger()
        val created = AtomicInteger()
        val executor = Executors.newSingleThreadExecutor()
        try {
            val run = executor.submit {
                FolderDownloadBatch(client, { false }, { file ->
                    val index = created.getAndIncrement()
                    operation(file) {
                        assertEquals(0, active.getAndIncrement())
                        try {
                            when (index) {
                                0 -> {
                                    firstStarted.countDown()
                                    releaseFirst.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)
                                }

                                1 -> {
                                    encryptedStarted.countDown()
                                    releaseEncrypted.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)
                                }
                            }
                            success()
                        } finally {
                            active.decrementAndGet()
                        }
                    }
                }).use { batch ->
                    repeat(SAMPLE_FILES) { index ->
                        batch.download(file(index).apply { isEncrypted = index == 1 }) { _, result ->
                            assertTrue(result.isSuccess)
                        }
                    }
                    batch.finish()
                }
            }
            await(firstStarted)
            assertEquals(1, created.get())
            assertFalse(encryptedStarted.count == 0L)
            releaseFirst.countDown()
            await(encryptedStarted)
            assertEquals(2, created.get())
            releaseEncrypted.countDown()
            run.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            assertEquals(SAMPLE_FILES, created.get())
        } finally {
            releaseFirst.countDown()
            releaseEncrypted.countDown()
            executor.shutdownNow()
        }
    }

    private fun operation(file: OCFile, download: () -> RemoteOperationResult<Unit>): DownloadFileOperation = mock {
        on { this.file }.thenReturn(file)
        on { execute(this@FolderDownloadBatchTest.client) }.thenAnswer { download() }
    }

    private fun file(index: Int) = OCFile("/$index.txt")

    private fun success() = RemoteOperationResult<Unit>(RemoteOperationResult.ResultCode.OK)

    private fun await(latch: CountDownLatch) = assertTrue(latch.await(TIMEOUT_SECONDS, TimeUnit.SECONDS))

    companion object {
        private const val PARALLELISM = 4
        private const val SAMPLE_FILES = 3
        private const val TIMEOUT_SECONDS = 10L
    }
}
