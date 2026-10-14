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
import java.util.ArrayDeque
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.function.BiConsumer
import java.util.function.BooleanSupplier
import java.util.function.Function

@Suppress("DEPRECATION")
class FolderDownloadBatch(
    private val client: OwnCloudClient,
    private val cancelled: BooleanSupplier,
    private val operationFactory: Function<OCFile, DownloadFileOperation>
) : AutoCloseable {
    private val executor = lazy { Executors.newFixedThreadPool(MAX_CONCURRENT_DOWNLOADS) }
    private val pending = ArrayDeque<PendingFolderDownload>()
    private val submittedPaths = mutableSetOf<String>()

    fun hasDownload(remotePath: String): Boolean = remotePath in submittedPaths

    @Throws(OperationCancelledException::class)
    fun download(file: OCFile, onCompleted: BiConsumer<DownloadFileOperation, RemoteOperationResult<Unit>>) {
        checkCancellation()
        if (!submittedPaths.add(file.remotePath)) return

        // Decryption also uses the legacy client and database, so encrypted transfers cannot overlap.
        if (file.isEncrypted) finish()
        if (pending.size == MAX_CONCURRENT_DOWNLOADS) completeNext()
        val operation = operationFactory.apply(file)
        val result = executor.value.submit(
            Callable {
                checkCancellation()
                operation.execute(client) ?: RemoteOperationResult(RemoteOperationResult.ResultCode.UNKNOWN_ERROR)
            }
        )
        pending.addLast(PendingFolderDownload(operation, result, onCompleted))
        if (file.isEncrypted) finish()
    }

    @Throws(OperationCancelledException::class)
    fun finish() {
        while (pending.isNotEmpty()) completeNext()
        checkCancellation()
    }

    private fun completeNext() {
        checkCancellation()
        val download = pending.first
        val result = await(download)
        checkCancellation()
        pending.removeFirst()
        download.onCompleted.accept(download.operation, result)
    }

    private fun await(download: PendingFolderDownload): RemoteOperationResult<Unit> {
        while (true) {
            checkCancellation()
            try {
                return download.result.get(CANCELLATION_CHECK_INTERVAL_MS, TimeUnit.MILLISECONDS)
            } catch (_: TimeoutException) {
                continue
            } catch (exception: InterruptedException) {
                Thread.currentThread().interrupt()
                throw OperationCancelledException()
            } catch (exception: ExecutionException) {
                val cause = exception.cause
                if (cause is Error) throw cause
                return RemoteOperationResult(cause as? Exception ?: exception)
            }
        }
    }

    private fun checkCancellation() {
        if (cancelled.asBoolean || Thread.currentThread().isInterrupted) throw OperationCancelledException()
    }

    override fun close() {
        pending.forEach {
            it.operation.cancel()
            it.result.cancel(false)
        }
        if (!executor.isInitialized()) return
        val pool = executor.value
        pool.shutdownNow()
        var interrupted = Thread.interrupted()
        // Keep the folder's execution lock until every transfer has stopped touching local files.
        while (!pool.isTerminated) {
            try {
                pool.awaitTermination(CANCELLATION_CHECK_INTERVAL_MS, TimeUnit.MILLISECONDS)
            } catch (_: InterruptedException) {
                interrupted = true
            }
        }
        pending.clear()
        if (interrupted) Thread.currentThread().interrupt()
    }

    companion object {
        private const val MAX_CONCURRENT_DOWNLOADS = 4
        private const val CANCELLATION_CHECK_INTERVAL_MS = 100L
    }
}
