/*
 * Nextcloud - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.owncloud.android.operations

import com.owncloud.android.lib.common.operations.RemoteOperationResult
import java.util.concurrent.Future
import java.util.function.BiConsumer

internal class PendingFolderDownload(
    val operation: DownloadFileOperation,
    val result: Future<RemoteOperationResult<Unit>>,
    val onCompleted: BiConsumer<DownloadFileOperation, RemoteOperationResult<Unit>>
)
