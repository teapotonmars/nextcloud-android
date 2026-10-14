/*
 * Nextcloud - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.owncloud.android.operations.synchronize

import android.content.Context
import com.nextcloud.client.account.User
import com.nextcloud.client.di.AppComponent
import com.owncloud.android.MainApp
import com.owncloud.android.datamodel.FileDataStorageManager
import com.owncloud.android.datamodel.OCFile
import com.owncloud.android.lib.common.OwnCloudClient
import com.owncloud.android.lib.common.operations.RemoteOperationResult
import com.owncloud.android.operations.CreateFolderOperation
import com.owncloud.android.operations.SynchronizeFolderOperation
import io.mockk.every
import io.mockk.mockkObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.mockito.Mockito.mockConstruction
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.verifyNoInteractions
import org.mockito.kotlin.whenever
import java.util.function.BooleanSupplier
import java.util.function.Consumer

class TwoWaySyncOperationTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()
    private val context = mock<Context>()
    private val user = mock<User>()
    private val storage = mock<FileDataStorageManager>()
    private val client = mock<OwnCloudClient>()
    private val scheduled = mutableListOf<String>()

    @Test
    fun workerConstraintCancellationPreventsUploadingNewLocalFiles() = withOperation({ true }) { operation ->
        temporaryFolder.newFile("new.txt")
        operation.uploadFileOperationFactory = mock()

        operation.uploadNewLocalEntries(folder(), client)

        verifyNoInteractions(operation.uploadFileOperationFactory, client)
        assertTrue(scheduled.isEmpty())
    }

    @Test
    fun newlyCreatedFoldersUseTheParentsTraversalQueue() = withOperation({ false }) { operation ->
        temporaryFolder.newFolder("new")
        val result = mock<RemoteOperationResult<Any>>()
        whenever(result.isSuccess).thenReturn(true)
        mockConstruction(CreateFolderOperation::class.java) { create, _ ->
            whenever(create.execute(client)).thenReturn(result)
        }.use {
            mockConstruction(SynchronizeFolderOperation::class.java).use { nested ->
                operation.uploadNewLocalEntries(folder(), client)

                assertEquals(listOf("/root/new/"), scheduled)
                assertTrue(nested.constructed().isEmpty())
            }
        }
    }

    private fun withOperation(cancelled: () -> Boolean, test: (TwoWaySyncOperation) -> Unit) {
        mockkObject(MainApp) {
            val component = mock<AppComponent>()
            every { MainApp.getAppComponent() } returns component
            whenever(storage.getFolderContent(any(), any())).thenReturn(emptyList())
            val operation = TwoWaySyncOperation(
                context,
                user,
                storage,
                BooleanSupplier(cancelled),
                Consumer { scheduled.add(it) }
            )
            test(operation)
        }
    }

    private fun folder() = OCFile("/root/").apply {
        mimeType = "httpd/unix-directory"
        storagePath = temporaryFolder.root.path
    }
}
