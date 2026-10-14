/*
 * Nextcloud - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.owncloud.android.operations;

import com.owncloud.android.datamodel.OCFile;
import com.owncloud.android.lib.common.operations.RemoteOperationResult;
import org.mockito.MockedConstruction;

import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.when;

final class FolderSyncDownloadMock implements AutoCloseable {
    private final MockedConstruction<DownloadFileOperation> downloads;

    FolderSyncDownloadMock(FolderSyncFixture fixture) {
        downloads = mockConstruction(DownloadFileOperation.class, (download, construction) -> {
            OCFile file = (OCFile) construction.arguments().get(1);
            when(download.getFile()).thenReturn(file);
            when(download.execute(fixture.client)).thenAnswer(call -> {
                fixture.downloads.add(file.getRemotePath());
                return new RemoteOperationResult<>(fixture.failedDownloads.contains(file.getRemotePath()) ?
                    RemoteOperationResult.ResultCode.UNKNOWN_ERROR : RemoteOperationResult.ResultCode.OK);
            });
        });
    }

    @Override
    public void close() {
        downloads.close();
    }
}
