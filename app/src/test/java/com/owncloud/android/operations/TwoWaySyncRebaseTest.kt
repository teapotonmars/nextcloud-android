/*
 * Nextcloud - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.owncloud.android.operations

import com.owncloud.android.datamodel.OCFile
import com.owncloud.android.operations.synchronize.TwoWaySyncOperation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.Mockito.mockConstruction
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.eq
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

internal class TwoWaySyncRebaseTest : SubtreeSyncTest() {
    @Test
    fun cachedInternalSyncRefreshesLocallyDeletedEntriesBeforeRemovingThemFromTheServer() {
        warmUp()
        val deleted = ROOT + "a/deep/file0"
        whenever(fixture.storage.isPartOfInternalTwoWaySync(any())).thenReturn(true)
        mockConstruction(TwoWaySyncOperation::class.java) { operation, _ ->
            whenever(operation.isDeletedLocally(any<String>(), any<OCFile>())).thenAnswer {
                (it.getArgument<OCFile>(1)).remotePath == deleted
            }
            whenever(operation.isDeletedLocally(any<OCFile>(), anyOrNull())).thenAnswer {
                (it.getArgument<OCFile>(0)).remotePath == deleted
            }
            whenever(operation.deleteRemoteFile(any(), eq(fixture.client))).thenAnswer {
                fixture.remote.remove(deleted)
                fixture.local.remove(deleted)
                true
            }
        }.use {
            fixture.syncTree()
        }

        assertEquals(listOf(ROOT + "a/deep/"), fixture.listings)
        assertFalse(fixture.local.containsKey(deleted))
        assertFalse(fixture.remote.containsKey(deleted))
        assertTrue(fixture.downloads.isEmpty())
    }

    @Test
    fun cachedInternalSyncStillChecksEveryFolderForNewLocalEntries() {
        warmUp()
        whenever(fixture.storage.isPartOfInternalTwoWaySync(any())).thenReturn(true)
        mockConstruction(TwoWaySyncOperation::class.java).use { operations ->
            fixture.syncTree()

            assertEquals(fixture.local.values.count { it.isFolder }, operations.constructed().size)
            operations.constructed().forEach {
                verify(it).uploadNewLocalEntries(any(), eq(fixture.client))
            }
        }
        assertTrue(fixture.listings.isEmpty())
    }

    companion object {
        private const val ROOT = FolderSyncFixture.ROOT
    }
}
