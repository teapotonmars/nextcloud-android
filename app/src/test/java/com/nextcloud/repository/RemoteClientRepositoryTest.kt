/*
 * Nextcloud - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.repository

import android.content.Context
import android.net.Uri
import com.nextcloud.client.account.User
import com.nextcloud.client.account.UserAccountManager
import com.nextcloud.common.NextcloudClient
import com.owncloud.android.lib.common.OwnCloudAccount
import com.owncloud.android.lib.common.OwnCloudClient
import com.owncloud.android.lib.common.OwnCloudClientManager
import com.owncloud.android.lib.common.OwnCloudClientManagerFactory
import com.owncloud.android.lib.common.OwnCloudCredentials
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Test
import org.mockito.Mockito.mockConstruction
import org.mockito.Mockito.mockStatic
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.mockito.kotlin.verifyNoInteractions
import org.mockito.kotlin.whenever

@Suppress("DEPRECATION")
class RemoteClientRepositoryTest {
    @Test
    fun downloadsReuseTheAccountTransportWithIndependentCurrentCredentialsAndRedirects() {
        val context = mock<Context>()
        val accountManager = mock<UserAccountManager>()
        val manager = mock<OwnCloudClientManager>()
        val account = mock<OwnCloudAccount>()
        val user = mock<User> { on { toOwnCloudAccount() }.thenReturn(account) }
        val uri = mock<Uri>()
        val credentials = mock<OwnCloudCredentials>()
        val legacy = mock<OwnCloudClient> {
            on { baseUri }.thenReturn(uri)
            on { userId }.thenReturn("download-user")
            on { getCredentials() }.thenReturn(credentials)
            on { isFollowRedirects }.thenReturn(false)
        }
        val transport = OkHttpClient()
        val cached = mock<NextcloudClient> { on { client }.thenReturn(transport) }
        whenever(manager.getNextcloudClientFor(account, context)).thenReturn(cached)
        whenever(credentials.toOkHttpCredentials()).thenReturn("first-credentials", "updated-credentials")
        mockStatic(OwnCloudClientManagerFactory::class.java).use { factory ->
            factory.`when`<OwnCloudClientManager> { OwnCloudClientManagerFactory.getDefaultSingleton() }
                .thenReturn(manager)
            val repository = RemoteClientRepository(context, accountManager, CoroutineScope(Dispatchers.Unconfined))
            mockConstruction(NextcloudClient::class.java) { _, construction ->
                val args = construction.arguments()
                assertSame(uri, args[0])
                assertEquals("download-user", args[1])
                assertEquals(if (construction.count == 1) "first-credentials" else "updated-credentials", args[2])
                assertSame(transport, args[3])
                assertSame(context, args[4])
            }.use {
                val first = repository.getNextcloudClient(user, legacy)
                whenever(legacy.isFollowRedirects).thenReturn(true)
                val second = repository.getNextcloudClient(user, legacy)
                assertNotSame(first, second)
                verify(first).followRedirects = false
                verify(second).followRedirects = true
            }
        }
        verifyNoInteractions(accountManager)
    }
}
