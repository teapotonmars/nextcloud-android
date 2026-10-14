/*
 * Nextcloud - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.owncloud.android.operations

import com.owncloud.android.lib.common.operations.RemoteOperationResult
import com.owncloud.android.lib.resources.files.DownloadFileRemoteOperation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.mockito.kotlin.verifyNoInteractions

class DownloadCancellationTest {
    @Test
    fun cancellationDuringDownloadAbortsTheActiveRemoteRequest() {
        val cancellation = DownloadCancellation()
        val operation = mock<DownloadFileRemoteOperation>()
        cancellation.execute(operation) {
            cancellation.cancel()
            RemoteOperationResult(RemoteOperationResult.ResultCode.CANCELLED)
        }
        verify(operation).cancel()
        assertTrue(cancellation.isCancelled)
    }

    @Test
    fun cancelledTransfersNeverStartNetworkRequests() {
        val cancellation = DownloadCancellation()
        val operation = mock<DownloadFileRemoteOperation>()
        cancellation.cancel()
        val result = cancellation.execute(operation) { throw AssertionError("download started after cancellation") }
        assertEquals(RemoteOperationResult.ResultCode.CANCELLED, result.code)
        verifyNoInteractions(operation)
    }
}
