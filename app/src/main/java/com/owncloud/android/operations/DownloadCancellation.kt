/*
 * Nextcloud - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.owncloud.android.operations

import com.owncloud.android.lib.common.operations.OperationCancelledException
import com.owncloud.android.lib.common.operations.RemoteOperationResult
import com.owncloud.android.lib.resources.files.DownloadFileRemoteOperation

internal class DownloadCancellation {
    @Volatile
    var isCancelled = false
        private set

    private var activeDownload: DownloadFileRemoteOperation? = null

    fun execute(
        operation: DownloadFileRemoteOperation,
        download: () -> RemoteOperationResult<Unit>
    ): RemoteOperationResult<Unit> {
        synchronized(this) {
            if (isCancelled) return RemoteOperationResult(OperationCancelledException())
            activeDownload = operation
        }
        return try {
            download()
        } finally {
            synchronized(this) { activeDownload = null }
        }
    }

    @Synchronized
    fun cancel() {
        isCancelled = true
        activeDownload?.cancel()
    }
}
