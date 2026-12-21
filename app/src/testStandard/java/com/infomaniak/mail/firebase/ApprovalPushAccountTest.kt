/*
 * Infomaniak Mail - Android
 * Copyright (C) 2026 Infomaniak Network SA
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package com.infomaniak.mail.firebase

import com.infomaniak.core.auth.models.user.User
import com.infomaniak.core.twofactorauth.back.notifications.TwoFactorAuthNotifications
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ApprovalPushAccountTest {

    @Test
    fun acceptsPushForConnectedAccount() = runTest {
        val users = mapOf(42 to user(isTemporary = false))

        assertTrue(mapOf("user_id" to "42").isForConnectedAccount { users[it] })
    }

    @Test
    fun rejectsPushForDisconnectedOrTemporaryAccount() = runTest {
        val users = mapOf(42 to user(isTemporary = true), 43 to user(isTemporary = false))

        assertFalse(mapOf("user_id" to "41").isForConnectedAccount { users[it] })
        assertFalse(mapOf("user_id" to "42").isForConnectedAccount { users[it] })
    }

    @Test
    fun rejectsMissingOrMalformedAccountIdWithoutLookup() = runTest {
        assertFalse(emptyMap<String, String>().isForConnectedAccount { error("Unexpected user lookup") })
        assertFalse(mapOf("user_id" to "invalid").isForConnectedAccount { error("Unexpected user lookup") })
    }

    @Test
    fun routesSecondaryAccountApprovalToManagerWithOrWithoutCurrentAccount() = runTest {
        val users = mapOf(42 to user(isTemporary = false))

        listOf(true, false).forEach { hasCurrentAccount ->
            assertEquals(
                RemotePushRoute.ApprovalChallenge,
                routeRemotePush(approvalPush(userId = "42"), hasCurrentAccount) { users[it] },
            )
        }
    }

    @Test
    fun ignoresIneligibleApprovalWithoutUsingCurrentAccountGate() = runTest {
        val users = mapOf(42 to user(isTemporary = true))

        assertEquals(
            RemotePushRoute.IgnoredApprovalChallenge,
            routeRemotePush(approvalPush(userId = "42"), hasCurrentAccount = false) { users[it] },
        )
        assertEquals(
            RemotePushRoute.IgnoredApprovalChallenge,
            routeRemotePush(approvalPush(userId = "41"), hasCurrentAccount = true) { users[it] },
        )
    }

    @Test
    fun keepsCurrentAccountGateForOtherPushTypes() = runTest {
        val emailPush = mapOf("type" to "mail_app_new_email")

        assertEquals(RemotePushRoute.NoCurrentAccount, routeRemotePush(emailPush, hasCurrentAccount = false) { null })
        assertEquals(RemotePushRoute.NewEmail, routeRemotePush(emailPush, hasCurrentAccount = true) { null })
    }

    private fun approvalPush(userId: String) = mapOf("type" to TwoFactorAuthNotifications.TYPE, "user_id" to userId)

    private fun user(isTemporary: Boolean): User = mockk {
        every { apiToken.isTemporary } returns isTemporary
    }
}
