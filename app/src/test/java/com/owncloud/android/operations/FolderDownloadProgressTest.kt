/*
 * Nextcloud - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.owncloud.android.operations

import android.content.Context
import androidx.work.Data
import androidx.work.ListenableWorker
import androidx.work.WorkerParameters
import com.google.common.util.concurrent.ListenableFuture
import com.nextcloud.client.account.User
import com.nextcloud.client.jobs.download.FileDownloadHelper
import com.nextcloud.client.jobs.folderDownload.FolderDownloadWorker
import com.nextcloud.client.jobs.folderDownload.FolderDownloadWorkerNotificationManager
import com.owncloud.android.datamodel.FileDataStorageManager
import com.owncloud.android.datamodel.OCFile
import com.owncloud.android.lib.common.OwnCloudClient
import com.owncloud.android.lib.common.OwnCloudClientManager
import com.owncloud.android.lib.common.OwnCloudClientManagerFactory
import com.owncloud.android.lib.common.operations.RemoteOperationResult
import com.owncloud.android.lib.common.utils.Log_OC
import com.owncloud.android.utils.FileStorageUtils
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.Mockito.mockConstruction
import org.mockito.Mockito.mockStatic
import org.mockito.kotlin.any
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.mock
import org.mockito.kotlin.spy
import org.mockito.kotlin.whenever
import java.util.function.BooleanSupplier

@Suppress("DEPRECATION")
class FolderDownloadProgressTest {
    private val context = mock<Context>()
    private val user = mock<User>()
    private val folder = mock<OCFile> { on { fileName }.thenReturn("folder") }
    private val client = mock<OwnCloudClient>()
    private val manager = mock<OwnCloudClientManager>()
    private val storage = mock<FileDataStorageManager>()
    private val helper = mock<FileDownloadHelper>()
    private val mocks = mutableListOf<AutoCloseable>()
    private val helperField = FileDownloadHelper::class.java.getDeclaredField("instance").apply { isAccessible = true }
    private var previousHelper: Any? = null

    @Before
    fun setUp() {
        previousHelper = helperField.get(null)
        helperField.set(null, helper)
        mocks.add(mockStatic(Log_OC::class.java))
        val factory = mockStatic(OwnCloudClientManagerFactory::class.java).also(mocks::add)
        factory.`when`<OwnCloudClientManager> { OwnCloudClientManagerFactory.getDefaultSingleton() }.thenReturn(manager)
        whenever(manager.getClientFor(user.toOwnCloudAccount(), context)).thenReturn(client)
        val fileUtils = mockStatic(FileStorageUtils::class.java).also(mocks::add)
        fileUtils.`when`<Boolean> { FileStorageUtils.checkIfEnoughSpace(folder) }.thenReturn(true)
        mocks.add(mockConstruction(FolderDownloadWorkerNotificationManager::class.java))
        mocks.add(
            mockConstruction(DownloadFileOperation::class.java) { operation, construction ->
                whenever(operation.file).thenReturn(construction.arguments()[1] as OCFile)
                whenever(operation.downloadType).thenReturn(DownloadType.DOWNLOAD)
                whenever(operation.execute(client)).thenReturn(
                    RemoteOperationResult(RemoteOperationResult.ResultCode.OK)
                )
            }
        )
    }

    @After
    fun tearDown() {
        mocks.asReversed().forEach { it.close() }
        helperField.set(null, previousHelper)
    }

    @Test
    fun progressRefreshesPreviousFilesOnlyAfterTheirDownloadStateIsSaved() {
        val files = List(FILE_COUNT) { index ->
            mock<OCFile> {
                on { fileId }.thenReturn(index.toLong())
                on { fileName }.thenReturn("$index")
                on { remotePath }.thenReturn("/folder/$index")
            }
        }
        val saved = mutableSetOf<Long>()
        val progress = mutableListOf<Data>()
        whenever(storage.getFolderContent(folder, false)).thenReturn(files)
        files.forEach { whenever(storage.getFileById(it.fileId)).thenReturn(it) }
        doAnswer {
            saved.add(it.getArgument<OCFile>(0).fileId)
            null
        }.whenever(helper).saveFile(any(), any(), any())
        val worker = spy(FolderDownloadWorker(mock(), context, mock(), mock<WorkerParameters>()))
        doAnswer { call ->
            val data = call.getArgument<Data>(0)
            data.keyValueMap[FolderDownloadWorker.PREVIOUS_FILE_ID]?.let { previousId ->
                assertTrue("Previous file must be saved before refreshing it", previousId in saved)
            }
            progress.add(data)
            mock<ListenableFuture<Void>>()
        }.whenever(worker).setProgressAsync(any())
        FolderDownloadWorker::class.java.getDeclaredField("storageManager").apply {
            isAccessible = true
            set(worker, storage)
        }
        val downloadFiles = FolderDownloadWorker::class.java.getDeclaredMethod(
            "downloadFiles",
            User::class.java,
            OCFile::class.java,
            BooleanSupplier::class.java
        ).apply { isAccessible = true }

        assertEquals(
            ListenableWorker.Result.success(),
            downloadFiles.invoke(worker, user, folder, BooleanSupplier { false })
        )
        assertEquals(files.map { it.fileId }, progress.map { it.getLong(FolderDownloadWorker.FILE_ID, -1L) })
        assertEquals(
            files.dropLast(1).map { it.fileId },
            progress.drop(1).map { it.getLong(FolderDownloadWorker.PREVIOUS_FILE_ID, -1L) }
        )
        assertEquals(files.map { it.fileId }.toSet(), saved)
    }

    companion object {
        private const val FILE_COUNT = 6
    }
}
