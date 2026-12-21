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
import com.infomaniak.core.twofactorauth.back.TwoFactorAuthManager
import com.infomaniak.core.twofactorauth.back.notifications.TwoFactorAuthNotifications
import io.mockk.confirmVerified
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.test.runTest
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
    fun secondaryAccountApprovalReachesManagerWithOrWithoutCurrentAccount() = runTest {
        val users = mapOf(42 to user(isTemporary = false))

        listOf(true, false).forEach { hasCurrentAccount ->
            val manager = approvalManager()
            val handlers = mockk<RemotePushHandlers>()
            val push = approvalPush(userId = "42")

            dispatch(push, hasCurrentAccount, manager, handlers) { users[it] }

            verify(exactly = 1) {
                manager.onApprovalChallengePushed(
                    remoteMessageData = push,
                    remoteMessageSentTimeUtcMillis = SENT_TIME,
                    remoteMessageTimeToLiveSeconds = TTL,
                )
            }
            confirmVerified(handlers)
        }
    }

    @Test
    fun ineligibleApprovalDoesNotReachManager() = runTest {
        val users = mapOf(42 to user(isTemporary = true))

        listOf("42" to false, "41" to true).forEach { (userId, hasCurrentAccount) ->
            val manager = approvalManager()
            val handlers = mockk<RemotePushHandlers>(relaxed = true)

            dispatch(approvalPush(userId), hasCurrentAccount, manager, handlers) { users[it] }

            verify(exactly = 0) { manager.onApprovalChallengePushed(any(), any(), any()) }
            verify(exactly = 1) { handlers.onIgnoredApproval() }
            verify(exactly = 0) { handlers.onNoCurrentAccount() }
        }
    }

    @Test
    fun otherPushTypesKeepCurrentAccountGate() = runTest {
        val emailPush = mapOf("type" to "mail_app_new_email")

        listOf(false, true).forEach { hasCurrentAccount ->
            val manager = approvalManager()
            val handlers = mockk<RemotePushHandlers>(relaxed = true)

            dispatch(emailPush, hasCurrentAccount, manager, handlers) { error("Unexpected user lookup") }

            verify(exactly = if (hasCurrentAccount) 0 else 1) { handlers.onNoCurrentAccount() }
            verify(exactly = if (hasCurrentAccount) 1 else 0) { handlers.onNewEmail() }
            verify(exactly = 0) { manager.onApprovalChallengePushed(any(), any(), any()) }
        }
    }

    private suspend fun dispatch(
        data: Map<String, String>,
        hasCurrentAccount: Boolean,
        manager: TwoFactorAuthManager,
        handlers: RemotePushHandlers,
        findUser: suspend (Int) -> User?,
    ) = dispatchRemotePush(data, SENT_TIME, TTL, hasCurrentAccount, findUser, manager, handlers)

    private fun approvalManager(): TwoFactorAuthManager = mockk(relaxUnitFun = true)

    private fun approvalPush(userId: String) = mapOf("type" to TwoFactorAuthNotifications.TYPE, "user_id" to userId)

    private fun user(isTemporary: Boolean): User = mockk {
        every { apiToken.isTemporary } returns isTemporary
    }

    private companion object {
        const val SENT_TIME = 1_000L
        const val TTL = 60
    }
}
