/*
 * Nextcloud - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.owncloud.android.operations

import com.nextcloud.client.di.AppComponent
import com.owncloud.android.MainApp
import io.mockk.every
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.mockito.kotlin.mock

internal class FolderSyncInjectionMock : AutoCloseable {
    init {
        val component = mock<AppComponent>()
        mockkObject(MainApp)
        every { MainApp.getAppComponent() } returns component
    }

    override fun close() = unmockkObject(MainApp)
}
