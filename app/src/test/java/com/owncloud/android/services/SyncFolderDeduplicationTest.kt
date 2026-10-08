/*
 * Nextcloud - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.owncloud.android.services

import android.accounts.Account
import com.nextcloud.client.jobs.download.FileDownloadEventBroadcaster
import com.owncloud.android.files.services.IndexedForest
import com.owncloud.android.operations.SynchronizeFolderOperation
import org.junit.Assert.assertSame
import org.junit.Test
import org.mockito.Mockito.CALLS_REAL_METHODS
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

class SyncFolderDeduplicationTest {
    @Test
    fun manualSyncRechecksTheSelectedFolderEvenWhenAChildRequestWasAlreadyQueued() {
        val pending = IndexedForest<SynchronizeFolderOperation>()
        val childRequest = request(asChild = true)
        val selectedFolder = request(asChild = false)
        val descendant = request(asChild = true)
        pending.putIfAbsent(ACCOUNT, PATH, childRequest)
        pending.putIfAbsent(ACCOUNT, PATH + "child/", descendant)
        handler(pending).add(account(), PATH, selectedFolder)
        pending.removePayload(ACCOUNT, PATH, childRequest)
        assertSame(selectedFolder, pending.get(ACCOUNT, PATH))
        assertSame(descendant, pending.get(ACCOUNT, PATH + "child/"))
    }

    @Test
    fun duplicateRequestsKeepThePendingManualSync() {
        val pending = IndexedForest<SynchronizeFolderOperation>()
        val selectedFolder = request(asChild = false)
        pending.putIfAbsent(ACCOUNT, PATH, selectedFolder)
        handler(pending).add(account(), PATH, request(asChild = false))
        handler(pending).add(account(), PATH, request(asChild = true))
        assertSame(selectedFolder, pending.get(ACCOUNT, PATH))
    }

    private fun handler(pending: IndexedForest<SynchronizeFolderOperation>): SyncFolderHandler =
        mock<SyncFolderHandler>(defaultAnswer = CALLS_REAL_METHODS).also {
            setField(it, "mPendingOperations", pending)
            setField(it, "mService", mock<OperationsService>())
            setField(it, "fileDownloadEventBroadcaster", mock<FileDownloadEventBroadcaster>())
        }

    private fun setField(handler: SyncFolderHandler, name: String, value: Any) {
        SyncFolderHandler::class.java.getDeclaredField(name).apply {
            isAccessible = true
            set(handler, value)
        }
    }

    private fun request(asChild: Boolean): SynchronizeFolderOperation = mock<SynchronizeFolderOperation>().also {
        whenever(it.isRecursiveChild).thenReturn(asChild)
    }

    private fun account(): Account = mock<Account>().also {
        Account::class.java.getDeclaredField("name").apply {
            isAccessible = true
            set(it, ACCOUNT)
        }
    }

    companion object {
        private const val ACCOUNT = "account"
        private const val PATH = "/Books/Nested/"
    }
}
