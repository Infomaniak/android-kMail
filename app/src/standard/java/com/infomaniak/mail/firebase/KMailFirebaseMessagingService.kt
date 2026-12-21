/*
 * Infomaniak Mail - Android
 * Copyright (C) 2023-2026 Infomaniak Network SA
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

import androidx.core.app.NotificationManagerCompat
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.infomaniak.core.auth.models.user.User
import com.infomaniak.core.notifications.registration.NotificationsRegistrationManager
import com.infomaniak.core.sentry.SentryLog
import com.infomaniak.core.twofactorauth.back.notifications.TwoFactorAuthNotifications
import com.infomaniak.mail.MainApplication
import com.infomaniak.mail.data.LocalSettings
import com.infomaniak.mail.data.cache.RealmDatabase
import com.infomaniak.mail.data.cache.mailboxContent.FolderController
import com.infomaniak.mail.data.cache.mailboxInfo.MailboxController
import com.infomaniak.mail.data.models.AppSettings
import com.infomaniak.mail.data.models.FolderRole
import com.infomaniak.mail.data.models.extensions.notificationsIsDisabled
import com.infomaniak.mail.twoFactorAuthManager
import com.infomaniak.mail.utils.AccountUtils
import com.infomaniak.mail.utils.PlayServicesUtils
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.runBlocking
import javax.inject.Inject

@AndroidEntryPoint
class KMailFirebaseMessagingService : FirebaseMessagingService() {

    private val mainApplication by lazy { application as MainApplication }

    @Inject
    lateinit var localSettings: LocalSettings

    @Inject
    lateinit var mailboxController: MailboxController

    @Inject
    lateinit var notificationManagerCompat: NotificationManagerCompat

    @Inject
    lateinit var playServicesUtils: PlayServicesUtils

    @Inject
    lateinit var processMessageNotificationsScheduler: ProcessMessageNotificationsWorker.Scheduler

    override fun onNewToken(token: String) {
        SentryLog.i(TAG, "onNewToken: new token received")
        NotificationsRegistrationManager.onNewToken(token)
    }

    override fun onMessageReceived(message: RemoteMessage) {
        SentryLog.i(TAG, "onMessageReceived: ${message.data}")
        SentryLog.i(TAG, "onMessageReceived: type=${message.data["type"]}")

        val route = runBlocking {
            routeRemotePush(
                data = message.data,
                hasCurrentAccount = AccountUtils.currentUserId != AppSettings.DEFAULT_ID,
                findUser = AccountUtils::getUserById,
            )
        }

        when (route) {
            RemotePushRoute.ApprovalChallenge -> twoFactorAuthManager.onApprovalChallengePushed(
                remoteMessageData = message.data,
                remoteMessageSentTimeUtcMillis = message.sentTime,
                remoteMessageTimeToLiveSeconds = message.ttl // Note: could be 0 if not set.
            )
            RemotePushRoute.IgnoredApprovalChallenge -> SentryLog.w(TAG, "Ignoring an approval push without a connected account.")
            RemotePushRoute.NoCurrentAccount -> playServicesUtils.deleteFirebaseToken()
            RemotePushRoute.NewEmail -> onEmailMessageReceived(message)
            RemotePushRoute.Unexpected -> SentryLog.e(TAG, "Unexpected notification type")
        }
    }

    private fun onEmailMessageReceived(message: RemoteMessage) {

        val userId = message.data["user_id"]?.toInt() ?: return
        val mailboxId = message.data["mailbox_id"]?.toInt() ?: return
        val messageUid = message.data["message_uid"] ?: return

        SentryLog.d(TAG, "onMessageReceived: userId=$userId")
        SentryLog.d(TAG, "onMessageReceived: mailboxId=$mailboxId")
        SentryLog.d(TAG, "onMessageReceived: messageUid=$messageUid")

        // This is to avoid doing some processing when we never opened a specific Mailbox.
        val realm = RealmDatabase.newMailboxContentInstance(userId, mailboxId)
        FolderController.getFolderBlocking(FolderRole.INBOX, realm)?.cursor?.let {
            if (mainApplication.isAppInBackground) runBlocking { // runBlocking is fine here, not on main thread, 20s timeout.
                processMessageInBackground(userId, mailboxId, messageUid)
            } else {
                processMessageInForeground(userId, mailboxId)
            }
        }
    }

    private fun processMessageInForeground(userId: Int, mailboxId: Int) {
        SentryLog.i(TAG, "processMessageInForeground: called")
        if (AccountUtils.currentUserId == userId && AccountUtils.currentMailboxId == mailboxId) {
            FirebaseNotificationReceiver.emitNotificationTrigger()
        }
    }

    private suspend fun processMessageInBackground(userId: Int, mailboxId: Int, messageUid: String) {
        SentryLog.i(TAG, "processMessageInBackground: called")
        mailboxController.getMailbox(userId, mailboxId)?.let { mailbox ->
            // Ignore if the Mailbox notification channel is blocked
            if (mailbox.notificationsIsDisabled(notificationManagerCompat)) return
        }

        processMessageNotificationsScheduler.scheduleWork(userId, mailboxId, messageUid)
    }

    companion object {
        private const val TAG = "KMailFirebaseMessagingService"
    }
}

internal enum class RemotePushRoute { ApprovalChallenge, IgnoredApprovalChallenge, NoCurrentAccount, NewEmail, Unexpected }

// Approval pushes can target any connected account, so they must not depend on the current account.
internal suspend fun routeRemotePush(
    data: Map<String, String>,
    hasCurrentAccount: Boolean,
    findUser: suspend (Int) -> User?,
): RemotePushRoute {
    val type = data["type"]
    if (type == TwoFactorAuthNotifications.TYPE) {
        return if (data.isForConnectedAccount(findUser)) {
            RemotePushRoute.ApprovalChallenge
        } else {
            RemotePushRoute.IgnoredApprovalChallenge
        }
    }

    if (!hasCurrentAccount) return RemotePushRoute.NoCurrentAccount

    return if (type == "mail_app_new_email") RemotePushRoute.NewEmail else RemotePushRoute.Unexpected
}

// An approval push queued before logout can arrive after the account is removed.
internal suspend fun Map<String, String>.isForConnectedAccount(findUser: suspend (Int) -> User?): Boolean {
    val userId = this["user_id"]?.toIntOrNull() ?: return false

    return findUser(userId)?.apiToken?.isTemporary == false
}
