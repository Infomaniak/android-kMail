/*
 * Infomaniak Mail - Android
 * Copyright (C) 2024-2025 Infomaniak Network SA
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
package com.infomaniak.mail.utils.extensions

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.annotation.IdRes
import androidx.fragment.app.Fragment
import androidx.navigation.NavController
import androidx.navigation.NavDirections
import androidx.navigation.NavOptions
import androidx.navigation.fragment.findNavController
import com.infomaniak.core.common.extensions.clearStack
import com.infomaniak.core.fragmentnavigation.isAtInitialDestination
import com.infomaniak.core.fragmentnavigation.navigateWithLegacyCurrentClassName
import com.infomaniak.mail.R
import com.infomaniak.mail.data.models.Attachment
import com.infomaniak.mail.data.models.draft.Draft
import com.infomaniak.mail.ui.MainActivity
import com.infomaniak.mail.ui.login.LoginActivity
import com.infomaniak.mail.ui.login.LoginActivityArgs
import com.infomaniak.mail.ui.login.NoMailboxActivity
import com.infomaniak.mail.ui.main.thread.actions.AttachmentActionsBottomSheetDialog
import com.infomaniak.mail.ui.main.thread.actions.DownloadMessagesProgressDialogArgs
import com.infomaniak.mail.ui.newMessage.NewMessageActivityArgs
import com.infomaniak.mail.ui.noValidMailboxes.NoValidMailboxesActivity
import com.infomaniak.mail.utils.AccountUtils
import com.infomaniak.mail.utils.extensions.AttachmentExt.createDownloadDialogNavArgs

fun getAnimatedNavOptions() = NavOptions
    .Builder()
    .setEnterAnim(R.anim.fragment_swipe_enter)
    .setExitAnim(R.anim.fragment_swipe_exit)
    .setPopEnterAnim(R.anim.fragment_swipe_pop_enter)
    .setPopExitAnim(R.anim.fragment_swipe_pop_exit)
    .build()

fun Fragment.animatedNavigation(@IdRes resId: Int, args: Bundle? = null) {
    findNavController().navigate(resId, args, getAnimatedNavOptions())
}

fun Fragment.animatedNavigation(directions: NavDirections) {
    findNavController().navigate(directions, getAnimatedNavOptions())
}

fun NavController.animatedNavigation(directions: NavDirections) {
    navigate(directions, getAnimatedNavOptions())
}

fun NavController.animatedNavigation(@IdRes resId: Int, args: Bundle) {
    navigate(resId, args, getAnimatedNavOptions())
}

fun Fragment.safelyAnimatedNavigation(directions: NavDirections, currentClassName: String? = null) {
    if (isAtInitialDestination(currentClassName)) findNavController().navigate(directions, getAnimatedNavOptions())
}

fun Fragment.safelyAnimatedNavigation(
    @IdRes resId: Int,
    args: Bundle? = null,
    currentClassName: String? = null,
) {
    if (isAtInitialDestination(currentClassName)) findNavController().navigate(resId, args, getAnimatedNavOptions())
}

fun Fragment.safeNavigateToNewMessageActivity(
    currentActivity: MainActivity? = null,
    draftMode: Draft.DraftMode,
    previousMessageUid: String,
    currentClassName: String? = null,
    shouldLoadDistantResources: Boolean = false,
) {
    safeNavigateToNewMessageActivity(
        currentActivity = currentActivity,
        args = NewMessageActivityArgs(
            arrivedFromExistingDraft = false,
            draftMode = draftMode,
            previousMessageUid = previousMessageUid,
            shouldLoadDistantResources = shouldLoadDistantResources,
        ).toBundle(),
        currentClassName = currentClassName,
    )
}

fun Fragment.safeNavigateToNewMessageActivity(
    args: Bundle? = null,
    currentActivity: MainActivity? = null,
    currentClassName: String? = null
) {
    if (currentActivity != null) {
        currentActivity.navigateToNewMessageActivity(args)
    } else {
        // A provided currentClassName bypasses the NavController check, as the caller may already be dismissed
        val canNavigate = if (currentClassName == null) isAtInitialDestination() else currentClassName == javaClass.name
        if (canNavigate) (requireActivity() as MainActivity).navigateToNewMessageActivity(args)
    }
}

fun Fragment.navigateToDownloadProgressDialog(
    attachment: Attachment,
    attachmentIntentType: AttachmentExt.AttachmentIntentType,
    currentClassName: String = AttachmentActionsBottomSheetDialog::class.java.name,
    closeAttachmentActions: Boolean = false,
) {
    safeNavigateToDialog(
        resId = R.id.downloadAttachmentProgressDialog,
        args = attachment.createDownloadDialogNavArgs(attachmentIntentType),
        currentClassName = currentClassName,
        navOptions = if (closeAttachmentActions) {
            NavOptions.Builder().setPopUpTo(R.id.attachmentActionsBottomSheetDialog, inclusive = true).build()
        } else {
            null
        },
    )
}

fun Fragment.navigateToDownloadMessagesProgressDialog(messageUids: List<String>? = null, currentClassName: String) {
    safeNavigateToDialog(
        resId = R.id.downloadMessagesProgressDialog,
        args = DownloadMessagesProgressDialogArgs(messageUids = messageUids?.toTypedArray()).toBundle(),
        currentClassName = currentClassName,
    )
}

private fun Fragment.safeNavigateToDialog(
    @IdRes resId: Int,
    args: Bundle? = null,
    currentClassName: String? = null,
    navOptions: NavOptions? = null,
) {
    val navController = runCatching { findNavController() }.getOrNull() ?: return
    if (navController.currentDestination?.id == resId) return

    navigateWithLegacyCurrentClassName(
        resId = resId,
        args = args,
        currentClassName = currentClassName,
        navOptions = navOptions,
    )
}

//region Launch Activities
fun Context.getLoginActivityIntent(args: LoginActivityArgs? = null, shouldClearStack: Boolean = false): Intent {
    return Intent(this, LoginActivity::class.java).apply {
        if (shouldClearStack) clearStack()
        args?.toBundle()?.let(::putExtras)
    }
}

fun Context.launchLoginActivity(args: LoginActivityArgs? = null) {
    getLoginActivityIntent(args).also(::startActivity)
}

fun Context.launchNoValidMailboxesActivity() {
    Intent(this, NoValidMailboxesActivity::class.java).apply {
        clearStack()
    }.also(::startActivity)
}

fun Context.launchNoMailboxActivity(userId: Int? = null, shouldStartLoginActivity: Boolean = false) {
    val noMailboxActivityIntent =
        Intent(this, NoMailboxActivity::class.java).putExtra(AccountUtils.NO_MAILBOX_USER_ID_KEY, userId)
    val intentsArray = if (shouldStartLoginActivity) {
        arrayOf(getLoginActivityIntent(shouldClearStack = true), noMailboxActivityIntent)
    } else {
        arrayOf(noMailboxActivityIntent)
    }

    startActivities(intentsArray)
}

fun Fragment.launchSyncAutoConfigActivityForResult() {
    (requireActivity() as MainActivity).navigateToSyncAutoConfigActivity()
}
//endregion
