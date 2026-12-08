/*
 * Infomaniak Mail - Android
 * Copyright (C) 2022-2026 Infomaniak Network SA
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
package com.infomaniak.mail.utils

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationChannelGroup
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import androidx.annotation.StringRes
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.NotificationManagerCompat.NotificationWithIdAndTag
import com.infomaniak.core.coil.toBitmap
import com.infomaniak.core.common.extensions.clearStack
import com.infomaniak.core.legacy.utils.NotificationUtilsCore
import com.infomaniak.core.legacy.utils.NotificationUtilsCore.Companion.PENDING_INTENT_FLAGS
import com.infomaniak.core.sentry.SentryLog
import com.infomaniak.core.twofactorauth.back.notifications.TwoFactorAuthNotifications
import com.infomaniak.mail.R
import com.infomaniak.mail.data.LocalSettings
import com.infomaniak.mail.data.api.ServerStateManager
import com.infomaniak.mail.data.cache.mailboxInfo.MailboxController
import com.infomaniak.mail.data.models.draft.Draft.DraftMode
import com.infomaniak.mail.data.models.draft.DraftAction
import com.infomaniak.mail.data.models.mailbox.Mailbox
import com.infomaniak.mail.di.MailboxInfoRealm
import com.infomaniak.mail.receivers.NotificationActionsReceiver
import com.infomaniak.mail.receivers.NotificationActionsReceiver.Companion.ARCHIVE_ACTION
import com.infomaniak.mail.receivers.NotificationActionsReceiver.Companion.DELETE_ACTION
import com.infomaniak.mail.receivers.NotificationActionsReceiver.Companion.EXTRA_PAYLOAD
import com.infomaniak.mail.receivers.NotificationActionsReceiver.Companion.UNDO_ACTION
import com.infomaniak.mail.ui.LaunchActivity
import com.infomaniak.mail.ui.LaunchActivityArgs
import com.infomaniak.mail.utils.AvatarTypeUtils.getAvatarType
import com.infomaniak.mail.utils.extensions.MergedContactDictionary
import io.realm.kotlin.Realm
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import com.infomaniak.core.legacy.R as RCore
import com.infomaniak.core.notifications.buildNotificationChannel as buildCoreNotificationChannel
import com.infomaniak.core.notifications.createNotificationChannels as createCoreNotificationChannels
import com.infomaniak.core.notifications.deleteNotificationChannels as deleteCoreNotificationChannels

@Singleton
class NotificationUtils @Inject constructor(
    private val appContext: Context,
    private val localSettings: LocalSettings,
    private val serverStateManager: ServerStateManager,
    @MailboxInfoRealm private val mailboxInfoRealm: Realm,
    private val globalCoroutineScope: CoroutineScope,
) {

    private val notificationsByMailboxId = mutableMapOf<Int, MutableList<NotificationWithIdAndTag>>()
    private val notificationsJobByMailboxId = mutableMapOf<Int, Job?>()

    fun initNotificationChannel() = with(appContext) {
        val channelList = mutableListOf<NotificationChannel>()

        val generalChannel = buildCoreNotificationChannel(
            getString(R.string.notification_channel_id_general),
            getString(R.string.notificationGeneralChannelName),
            NotificationManager.IMPORTANCE_DEFAULT,
        )
        channelList.add(generalChannel)

        val draftChannel = buildCoreNotificationChannel(
            getString(R.string.notification_channel_id_draft_service),
            getString(R.string.notificationSyncDraftChannelName),
            NotificationManager.IMPORTANCE_MIN,
        )
        channelList.add(draftChannel)

        val syncMessagesChannel = buildCoreNotificationChannel(
            getString(R.string.notification_channel_id_sync_messages_service),
            getString(R.string.notificationSyncMessagesChannelName),
            NotificationManager.IMPORTANCE_MIN,
        )
        channelList.add(syncMessagesChannel)

        channelList.add(TwoFactorAuthNotifications.channel())

        createCoreNotificationChannels(channelList)
    }

    fun initMailNotificationChannel(mailbox: Mailbox) = with(appContext) {
        val groups = mutableListOf<NotificationChannelGroup>()
        val channels = mutableListOf<NotificationChannel>()

        val group = NotificationChannelGroup(mailbox.channelGroupId, mailbox.emailIdn)
        groups.add(group)

        val channel = buildCoreNotificationChannel(
            channelId = mailbox.channelId,
            name = getString(R.string.notificationNewMessagesChannelName),
            importance = NotificationManager.IMPORTANCE_DEFAULT,
            groupId = group.id,
        )
        channels.add(channel)

        createCoreNotificationChannels(channels, groups)
    }

    fun buildGeneralNotification(title: String, description: String? = null): NotificationCompat.Builder {
        return appContext.buildNotification(
            channelId = appContext.getString(R.string.notification_channel_id_general),
            icon = defaultSmallIcon,
            title = title,
            description = description,
        )
    }

    fun buildDraftActionsNotification(): Notification {
        return appContext.undeterminedProgressMessageNotificationBuilder(
            channelIdRes = R.string.notification_channel_id_draft_service,
            titleRes = R.string.notificationSyncDraftChannelName,
        ).build()
    }

    fun buildSyncMessagesServiceNotification(): Notification {
        return appContext.undeterminedProgressMessageNotificationBuilder(
            channelIdRes = R.string.notification_channel_id_sync_messages_service,
            titleRes = R.string.notificationSyncMessagesChannelName,
        ).build()
    }

    fun buildGenericNewMailsNotification(title: String): NotificationCompat.Builder {
        return appContext.buildNotification(
            channelId = appContext.getString(R.string.notification_channel_id_sync_messages_service),
            icon = defaultSmallIcon,
            title = title,
        )
    }

    fun buildDraftErrorNotification(
        @StringRes errorMessageRes: Int,
        action: DraftAction,
    ): NotificationCompat.Builder = with(appContext) {
        val resource = if (action == DraftAction.SEND) {
            R.string.notificationTitleCouldNotSendDraft
        } else {
            R.string.notificationTitleCouldNotSaveDraft
        }

        return buildGeneralNotification(
            title = getString(resource),
            description = getString(errorMessageRes),
        )
    }

    suspend fun showMessageNotification(
        scope: CoroutineScope = globalCoroutineScope,
        notificationManagerCompat: NotificationManagerCompat,
        payload: NotificationPayload,
        contacts: MergedContactDictionary
    ): Boolean = with(payload) {
        val mailbox = MailboxController.getMailbox(userId, mailboxId, mailboxInfoRealm) ?: run {
            SentryDebug.sendFailedNotification("Created Notif: no Mailbox in Realm", userId, mailboxId, messageUid)
            return@with false
        }
        val contentIntent = getContentIntent(payload = this, isUndo)
        val notificationBuilder = buildMessageNotification(mailbox.channelId, title, description)

        initMessageNotificationContent(
            mailbox = mailbox,
            contentIntent = contentIntent,
            notificationBuilder = notificationBuilder,
            payload = this,
            contacts = contacts,
        )
        showNotifications(scope, mailboxId, notificationManagerCompat)
        return@with true
    }

    @SuppressLint("WrongConstant")
    private fun getContentIntent(
        payload: NotificationPayload,
        isUndo: Boolean,
    ): PendingIntent? = with(payload) {

        if (isUndo) return null

        val requestCode = if (isSummary) mailboxId else threadUid
        val intent = Intent(appContext, LaunchActivity::class.java).clearStack().putExtras(
            LaunchActivityArgs(
                userId = userId,
                mailboxId = mailboxId,
                openThreadUid = if (isSummary) null else threadUid,
            ).toBundle(),
        )
        return PendingIntent.getActivity(appContext, requestCode.hashCode(), intent, PENDING_INTENT_FLAGS)
    }

    private fun buildMessageNotification(
        channelId: String,
        title: String,
        description: String?,
    ): NotificationCompat.Builder {
        return appContext.buildNotification(
            channelId,
            defaultSmallIcon,
            title,
            description,
        ).setCategory(Notification.CATEGORY_EMAIL)
    }

    private fun Context.undeterminedProgressMessageNotificationBuilder(
        @StringRes channelIdRes: Int,
        @StringRes titleRes: Int,
        priority: Int = NotificationCompat.PRIORITY_MIN,
    ) = NotificationCompat.Builder(this, getString(channelIdRes))
        .setContentTitle(getString(titleRes))
        .setSmallIcon(defaultSmallIcon)
        .setProgress(100, 0, true)
        .setPriority(priority)

    private suspend fun initMessageNotificationContent(
        mailbox: Mailbox,
        contentIntent: PendingIntent?,
        notificationBuilder: NotificationCompat.Builder,
        payload: NotificationPayload,
        contacts: MergedContactDictionary,
    ) = notificationBuilder.apply {

        if (payload.isSummary) {
            setContentTitle(null)
            setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_SUMMARY)
        } else {
            addActions(mailbox, payload)
        }

        val avatarType = getAvatarType(
            correspondent = payload.from,
            bimi = payload.bimi,
            isBimiEnabled = payload.isBimiEnabled,
            contacts = contacts,
            context = appContext
        )

        val largeIconBitmap: Bitmap? = avatarType?.toBitmap(appContext)

        setOnlyAlertOnce(true)
        setSubText(mailbox.emailIdn)
        setContentText(payload.content)
        setColorized(true)
        setContentIntent(contentIntent)
        setGroup(mailbox.notificationGroupKey)
        setGroupSummary(payload.isSummary)
        setLargeIcon(largeIconBitmap)
        setExtras(Bundle().apply { putString(EXTRA_MESSAGE_UID, payload.messageUid) })
        color = localSettings.accentColor.getPrimary(appContext)

        SentryLog.i(TAG, "Display notification | Email: ${mailbox.email} | MessageUid: ${payload.messageUid}")

        val notificationWithIdAndTag = NotificationWithIdAndTag(payload.notificationId, build())
        notificationsByMailboxId.getOrPut(mailbox.mailboxId) { mutableListOf() }.add(index = 0, notificationWithIdAndTag)
    }

    private fun showNotifications(
        scope: CoroutineScope,
        mailboxId: Int,
        notificationManagerCompat: NotificationManagerCompat,
    ) {
        notificationsJobByMailboxId[mailboxId]?.cancel()
        notificationsJobByMailboxId[mailboxId] = scope.launch {
            delay(DELAY_DEBOUNCE_NOTIF_MS)
            ensureActive()

            @Suppress("MissingPermission")
            notificationsByMailboxId[mailboxId]?.let { notifications ->
                notificationManagerCompat.notify(notifications.toList())
                notifications.clear()
            }
        }
    }

    @SuppressLint("WrongConstant")
    private fun NotificationCompat.Builder.addActions(mailbox: Mailbox, payload: NotificationPayload) {

        fun createBroadcastAction(@StringRes title: Int, intent: Intent): NotificationCompat.Action {
            val requestCode = UUID.randomUUID().hashCode()
            val pendingIntent = PendingIntent.getBroadcast(appContext, requestCode, intent, PENDING_INTENT_FLAGS)
            return NotificationCompat.Action(null, appContext.getString(title), pendingIntent)
        }

        fun createActivityAction(@StringRes title: Int, activity: Class<*>, args: Bundle): NotificationCompat.Action {
            val requestCode = UUID.randomUUID().hashCode()
            val intent = Intent(appContext, activity).clearStack().putExtras(args)
            val pendingIntent = PendingIntent.getActivity(appContext, requestCode, intent, PENDING_INTENT_FLAGS)
            return NotificationCompat.Action(null, appContext.getString(title), pendingIntent)
        }

        fun createBroadcastIntent(notificationAction: String): Intent {
            return Intent(appContext, NotificationActionsReceiver::class.java).apply {
                action = notificationAction
                putExtra(EXTRA_PAYLOAD, payload)
            }
        }

        if (payload.isUndo) {
            val undoAction = createBroadcastAction(
                title = RCore.string.buttonCancel,
                intent = createBroadcastIntent(UNDO_ACTION),
            )

            addAction(undoAction)
            return
        }

        val archiveAction = createBroadcastAction(
            title = R.string.actionArchive,
            intent = createBroadcastIntent(ARCHIVE_ACTION),
        )
        val deleteAction = createBroadcastAction(
            title = R.string.actionDelete,
            intent = createBroadcastIntent(DELETE_ACTION),
        )

        addAction(archiveAction)
        addAction(deleteAction)

        if (mailbox.permissions?.canSendEmails != false) {
            val replyAction = createActivityAction(
                title = R.string.actionReply,
                activity = LaunchActivity::class.java,
                args = LaunchActivityArgs(
                    userId = payload.userId,
                    mailboxId = payload.mailboxId,
                    replyToMessageUid = payload.messageUid,
                    draftMode = DraftMode.REPLY,
                    notificationId = payload.notificationId,
                ).toBundle(),
            )

            addAction(replyAction)
        }
    }

    suspend fun updateUserAndMailboxes(mailboxController: MailboxController, tag: String) {
        // Refresh User
        AccountUtils.updateCurrentUser()

        // Refresh Mailboxes
        SentryLog.d(tag, "Refresh mailboxes from remote")
        with(serverStateManager.getMailboxes()) {
            if (isSuccess()) mailboxController.updateMailboxes(data!!)
        }
    }

    companion object : NotificationUtilsCore() {

        private val TAG: String = NotificationUtils::class.java.simpleName

        private const val DELAY_DEBOUNCE_NOTIF_MS = 1_500L

        @Suppress("MayBeConstant")
        private val defaultSmallIcon = R.drawable.ic_logo_notification

        const val DRAFT_ACTIONS_ID = 1
        const val SYNC_MESSAGES_ID = 2
        const val EXTRA_MESSAGE_UID = "messageUid"

        val GENERIC_NEW_MAILS_NOTIFICATION_ID = "genericNewMailsNotificationId".hashCode()

        fun Context.deleteMailNotificationChannel(mailbox: List<Mailbox>) {
            deleteCoreNotificationChannels(mailbox.map { it.channelId })
        }
    }
}
