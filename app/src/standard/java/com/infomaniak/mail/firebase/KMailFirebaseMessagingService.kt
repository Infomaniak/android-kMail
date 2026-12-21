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
import com.infomaniak.core.twofactorauth.back.TwoFactorAuthManager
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

        runBlocking {
            dispatchRemotePush(
                data = message.data,
                sentTimeUtcMillis = message.sentTime,
                timeToLiveSeconds = message.ttl, // Note: could be 0 if not set.
                hasCurrentAccount = AccountUtils.currentUserId != AppSettings.DEFAULT_ID,
                findUser = AccountUtils::getUserById,
                approvalManager = twoFactorAuthManager,
                handlers = object : RemotePushHandlers {
                    override fun onIgnoredApproval() = SentryLog.w(TAG, "Ignoring an approval push without a connected account.")
                    override fun onNoCurrentAccount() = playServicesUtils.deleteFirebaseToken()
                    override fun onNewEmail() = onEmailMessageReceived(message)
                    override fun onUnexpected() = SentryLog.e(TAG, "Unexpected notification type")
                },
            )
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

internal interface RemotePushHandlers {
    fun onIgnoredApproval()
    fun onNoCurrentAccount()
    fun onNewEmail()
    fun onUnexpected()
}

// Approval pushes can target any connected account, so they must not depend on the current account.
internal suspend fun dispatchRemotePush(
    data: Map<String, String>,
    sentTimeUtcMillis: Long,
    timeToLiveSeconds: Int,
    hasCurrentAccount: Boolean,
    findUser: suspend (Int) -> User?,
    approvalManager: TwoFactorAuthManager,
    handlers: RemotePushHandlers,
) {
    val type = data["type"]
    if (type == TwoFactorAuthNotifications.TYPE) {
        if (data.isForConnectedAccount(findUser)) {
            approvalManager.onApprovalChallengePushed(
                remoteMessageData = data,
                remoteMessageSentTimeUtcMillis = sentTimeUtcMillis,
                remoteMessageTimeToLiveSeconds = timeToLiveSeconds,
            )
        } else {
            handlers.onIgnoredApproval()
        }
        return
    }

    when {
        !hasCurrentAccount -> handlers.onNoCurrentAccount()
        type == "mail_app_new_email" -> handlers.onNewEmail()
        else -> handlers.onUnexpected()
    }
}

// An approval push queued before logout can arrive after the account is removed.
internal suspend fun Map<String, String>.isForConnectedAccount(findUser: suspend (Int) -> User?): Boolean {
    val userId = this["user_id"]?.toIntOrNull() ?: return false

    return findUser(userId)?.apiToken?.isTemporary == false
}
