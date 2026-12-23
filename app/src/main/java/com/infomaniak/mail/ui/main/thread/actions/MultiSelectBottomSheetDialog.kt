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
package com.infomaniak.mail.ui.main.thread.actions

import android.os.Bundle
import android.os.Parcelable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.view.children
import androidx.core.view.isGone
import androidx.core.view.isVisible
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.lifecycleScope
import androidx.navigation.NavController
import androidx.navigation.fragment.findNavController
import androidx.navigation.fragment.navArgs
import com.infomaniak.core.fragmentnavigation.safeBinding
import com.infomaniak.core.fragmentnavigation.safelyNavigate
import com.infomaniak.core.sentry.SentryLog
import com.infomaniak.mail.MatomoMail.MatomoName
import com.infomaniak.mail.MatomoMail.trackMultiSelectActionEvent
import com.infomaniak.mail.R
import com.infomaniak.mail.data.LocalSettings
import com.infomaniak.mail.data.models.Folder
import com.infomaniak.mail.data.models.FolderRole
import com.infomaniak.mail.data.models.isSnoozed
import com.infomaniak.mail.data.models.mailbox.Mailbox
import com.infomaniak.mail.data.models.thread.Thread
import com.infomaniak.mail.data.models.thread.ThreadFilter
import com.infomaniak.mail.databinding.BottomSheetMultiSelectBinding
import com.infomaniak.mail.ui.MainViewModel
import com.infomaniak.mail.ui.alertDialogs.DescriptionAlertDialog
import com.infomaniak.mail.ui.main.SnackbarManager
import com.infomaniak.mail.ui.main.folder.ThreadListFragment
import com.infomaniak.mail.ui.main.folder.ThreadListMultiSelection
import com.infomaniak.mail.ui.main.folder.ThreadListMultiSelection.Companion.getArchiveIconAndShortText
import com.infomaniak.mail.ui.main.folder.ThreadListMultiSelection.Companion.getFavoriteIconAndShortText
import com.infomaniak.mail.ui.main.folder.ThreadListMultiSelection.Companion.getReadIconAndShortText
import com.infomaniak.mail.ui.main.folderPicker.FolderPickerAction
import com.infomaniak.mail.ui.main.folderPicker.FolderPickerFragmentArgs
import com.infomaniak.mail.ui.main.search.SearchFragment
import com.infomaniak.mail.ui.main.search.SearchViewModel
import com.infomaniak.mail.ui.main.thread.ThreadViewModel.SnoozeScheduleType
import com.infomaniak.mail.ui.main.thread.actions.ThreadActionsBottomSheetDialog.Companion.OPEN_SNOOZE_BOTTOM_SHEET
import com.infomaniak.mail.ui.main.thread.actions.ThreadActionsBottomSheetDialog.Companion.setBlockUserUi
import com.infomaniak.mail.ui.main.thread.actions.multiselection.MultiselectionViewModel
import com.infomaniak.mail.utils.FolderRoleUtils
import com.infomaniak.mail.utils.SharedUtils
import com.infomaniak.mail.utils.extensions.animatedNavigation
import com.infomaniak.mail.utils.extensions.archiveWithConfirmationPopup
import com.infomaniak.mail.utils.extensions.deleteWithConfirmationPopup
import com.infomaniak.mail.utils.extensions.getUids
import com.infomaniak.mail.utils.extensions.moveWithConfirmationPopup
import com.infomaniak.mail.utils.extensions.navigateToDownloadMessagesProgressDialog
import com.infomaniak.mail.utils.extensions.setBackNavigationResult
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.parcelize.Parcelize
import javax.inject.Inject
import com.infomaniak.core.common.R as RCore

@AndroidEntryPoint
class MultiSelectBottomSheetDialog : ActionsBottomSheetDialog() {

    private var binding: BottomSheetMultiSelectBinding by safeBinding()
    private val navigationArgs: MultiSelectBottomSheetDialogArgs by navArgs()
    private val mainViewModel: MainViewModel by activityViewModels()
    override val multiselectionViewModel: MultiselectionViewModel by activityViewModels()
    private val actionsViewModel: ActionsViewModel by activityViewModels()
    private val junkMessagesViewModel: JunkMessagesViewModel by activityViewModels()
    private val searchViewModel: SearchViewModel by activityViewModels()

    @Inject
    lateinit var descriptionDialog: DescriptionAlertDialog

    @Inject
    lateinit var globalCoroutineScope: CoroutineScope

    @Inject
    lateinit var folderRoleUtils: FolderRoleUtils

    @Inject
    lateinit var localSettings: LocalSettings

    @Inject
    lateinit var snackbarManager: SnackbarManager

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        return BottomSheetMultiSelectBinding.inflate(inflater, container, false).also { binding = it }.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) = with(multiselectionViewModel) {
        super.onViewCreated(view, savedInstanceState)

        // This `.toSet()` is used to make an immutable local copy of `selectedThreads`.
        val threads = selectedThreads.toSet()
        val threadsUids = threads.map { it.uid }
        val threadsCount = threadsUids.count()
        val currentMailbox = mainViewModel.currentMailbox.value ?: run {
            SentryLog.e(TAG, getString(R.string.sentryErrorMailboxIsNull)) { scope ->
                scope.setTag("context", "$TAG.onViewCreated")
            }
            snackbarManager.postValue(getString(RCore.string.anErrorHasOccurred))
            return@with
        }

        // Initialization of threadsUids to populate junkMessages and potentialUsersToBlock
        junkMessagesViewModel.threadsUids = threadsUids

        val (shouldRead, shouldFavorite) = ThreadListMultiSelection.computeReadFavoriteStatus(threads)

        lifecycleScope.launch {
            val folderRole = folderRoleUtils.getThreadsActionFolderRole(threads)
            val messages = threads.flatMap { it.messages }
            val messagesFolderRoles = folderRoleUtils.getActionFolderRoles(messages)
            val isFromArchive = mainViewModel.currentFolder.value?.role == FolderRole.ARCHIVE ||
                    (messagesFolderRoles.isNotEmpty() && messagesFolderRoles.all { it == FolderRole.ARCHIVE })
            setupMainActions(threads, threadsUids, shouldRead, folderRole, messagesFolderRoles)
            setStateDependentUi(shouldRead, shouldFavorite, isFromArchive, threads)
        }

        observeReportPhishingResult()
        observePotentialBlockedSenders()

        binding.snooze.setOnClickListener {
            trackMultiSelectActionEvent(MatomoName.Snooze, threadsCount, isFromBottomSheet = true)
            setBackNavigationResult(OPEN_SNOOZE_BOTTOM_SHEET, SnoozeScheduleType.Snooze(threadsUids))
        }

        binding.modifySnooze.setOnClickListener {
            trackMultiSelectActionEvent(MatomoName.ModifySnooze, threadsCount, isFromBottomSheet = true)
            setBackNavigationResult(OPEN_SNOOZE_BOTTOM_SHEET, SnoozeScheduleType.Modify(threadsUids))
        }

        binding.cancelSnooze.setClosingOnClickListener {
            trackMultiSelectActionEvent(MatomoName.CancelSnooze, threadsCount, isFromBottomSheet = true)
            lifecycleScope.launch { actionsViewModel.unsnoozeThreads(threads.toList(), mainViewModel.currentMailbox.value) }
        }

        binding.spam.setClosingOnClickListener {
            trackMultiSelectActionEvent(MatomoName.Spam, threadsCount, isFromBottomSheet = true)
            actionsViewModel.toggleThreadsSpamStatus(
                threads = threads,
                parentFolderId = mainViewModel.currentFolderId,
                mailbox = currentMailbox,
            )
            isMultiSelectOn = false
        }

        binding.phishing.setOnClickListener { handlePhishing(threadsCount, currentMailbox) }

        binding.blockSender.setClosingOnClickListener { handleBlockSender(threadsCount) }

        binding.favorite.setClosingOnClickListener(shouldCloseMultiSelection = true) {
            trackMultiSelectActionEvent(MatomoName.Favorite, threadsCount, isFromBottomSheet = true)
            actionsViewModel.toggleThreadsFavoriteStatus(
                threadsUids = threadsUids,
                mailbox = currentMailbox,
                shouldFavorite = shouldFavorite,
                shouldRefreshSearch = searchViewModel.currentFilters.contains(ThreadFilter.STARRED)
            )
        }

        binding.saveKDrive.setClosingOnClickListener(shouldCloseMultiSelection = true) {
            trackMultiSelectActionEvent(MatomoName.SaveThreadInkDrive, threadsCount, isFromBottomSheet = true)
            navigateToDownloadMessagesProgressDialog(
                messageUids = threads.flatMap { it.messages }.map { it.uid },
                currentClassName = MultiSelectBottomSheetDialog::class.java.name,
            )
        }
    }

    private fun handlePhishing(
        threadsCount: Int,
        currentMailbox: Mailbox
    ) {
        trackMultiSelectActionEvent(MatomoName.SignalPhishing, threadsCount, isFromBottomSheet = true)
        val messages = junkMessagesViewModel.junkMessages.value ?: emptyList()

        if (messages.isEmpty()) {
            //An error will be shown to the user in the reportPhishing function
            //This should never happen, that's why we add a SentryLog.
            SentryLog.e(TAG, getString(R.string.sentryErrorPhishingMessagesEmpty))
        }

        val currentFolderId = if (navigationArgs.isFromSearch) searchViewModel.filterFolder?.id else mainViewModel.currentFolderId
        descriptionDialog.show(
            title = getString(R.string.reportPhishingTitle),
            description = resources.getQuantityString(R.plurals.reportPhishingDescription, messages.count()),
            onPositiveButtonClicked = {
                actionsViewModel.reportPhishing(
                    messages = messages,
                    parentFolderId = currentFolderId,
                    mailbox = currentMailbox,
                )
            },
        )
        multiselectionViewModel.isMultiSelectOn = false
    }

    private fun handleBlockSender(threadsCount: Int) {
        trackMultiSelectActionEvent(MatomoName.BlockUser, threadsCount, isFromBottomSheet = true)
        val potentialUsersToBlock = junkMessagesViewModel.potentialBlockedUsers.value
        if (potentialUsersToBlock == null) {
            snackbarManager.postValue(getString(RCore.string.anErrorHasOccurred))
            SentryLog.e(TAG, getString(R.string.sentryErrorPotentialUsersToBlockNull))
            return
        }
        val substituteClassName = if (navigationArgs.isFromSearch) {
            SearchFragment::class.java.name
        } else {
            ThreadListFragment::class.java.name
        }

        if (potentialUsersToBlock.count() > 1) {
            safelyNavigate(
                resId = R.id.userToBlockBottomSheetDialog,
                substituteClassName = substituteClassName,
            )
        } else {
            potentialUsersToBlock.values.firstOrNull()?.let { message ->
                junkMessagesViewModel.messageOfUserToBlock.value = message
            }
        }
        multiselectionViewModel.isMultiSelectOn = false
    }

    private fun setupMainActions(
        threads: Set<Thread>,
        threadsUids: List<String>,
        shouldRead: Boolean,
        folderRole: FolderRole?,
        messagesFolderRoles: List<FolderRole>
    ) {
        binding.mainActions.setClosingOnClickListener(shouldCloseMultiSelection = false) { id: Int ->
            val currentMailbox = mainViewModel.currentMailbox.value ?: run {
                SentryLog.e(TAG, getString(R.string.sentryErrorMailboxIsNull)) { scope ->
                    scope.setTag("context", "$TAG.setupMailAction")
                }
                return@setClosingOnClickListener
            }

            val threadsCount = threads.count()
            val currentFolder = mainViewModel.currentFolder.value
            val currentFolderId = mainViewModel.currentFolderId

            when (id) {
                R.id.actionMove -> onMoveClicked(threadsCount, threadsUids, folderRole)
                R.id.actionReadUnread -> {
                    trackMultiSelectActionEvent(if (shouldRead) MatomoName.MarkAsRead else MatomoName.MarkAsUnread, threadsCount, isFromBottomSheet = true)
                    actionsViewModel.toggleThreadsSeenStatus(
                        threadsUids = threadsUids,
                        shouldRead = shouldRead,
                        parentFolderId = currentFolderId,
                        mailbox = currentMailbox,
                        shouldRefreshSearch = searchViewModel.currentFilters.contains(ThreadFilter.SEEN) || searchViewModel.currentFilters.contains(
                            ThreadFilter.UNSEEN
                        ),
                    )
                    multiselectionViewModel.isMultiSelectOn = false
                }
                R.id.actionArchive -> {
                    descriptionDialog.archiveWithConfirmationPopup(
                        folderRole = folderRole,
                        count = threadsCount,
                    ) {
                        trackMultiSelectActionEvent(MatomoName.Archive, threadsCount, isFromBottomSheet = true)
                        actionsViewModel.archiveThreads(
                            threads = threads.toList(),
                            parentFolderId = currentFolderId,
                            mailbox = currentMailbox,
                        )
                        multiselectionViewModel.isMultiSelectOn = false
                    }
                }
                R.id.actionDelete -> {
                    descriptionDialog.deleteWithConfirmationPopup(
                        messagesFolderRoles = messagesFolderRoles,
                        count = threadsCount,
                        currentFolderRole = currentFolder?.role
                    ) {
                        trackMultiSelectActionEvent(MatomoName.Delete, threadsCount, isFromBottomSheet = true)
                        actionsViewModel.deleteThreads(
                            threads = threads.toList(),
                            parentFolderId = currentFolderId,
                            mailbox = currentMailbox,
                        )
                        multiselectionViewModel.isMultiSelectOn = false
                    }
                }
            }
        }
    }

    private fun onMoveClicked(
        threadsCount: Int,
        threadsUids: List<String>,
        folderRole: FolderRole?
    ) {
        val navController = findNavController()
        descriptionDialog.moveWithConfirmationPopup(
            folderRole = folderRole,
            count = threadsCount,
        ) {
            trackMultiSelectActionEvent(MatomoName.Move, threadsCount, isFromBottomSheet = true)
            navigateToFolderPickerFragment(threadsUids, navController)
        }
    }

    private fun navigateToFolderPickerFragment(threadsUids: List<String>, navController: NavController) {
        val messagesUids = multiselectionViewModel.selectedMessages.getUids().toTypedArray()
        multiselectionViewModel.isMultiSelectOn = false
        val sourceFolderId = if (navigationArgs.isFromSearch) {
            searchViewModel.filterFolder?.id
        } else {
            mainViewModel.currentFolderId ?: Folder.DUMMY_FOLDER_ID
        }

        navController.animatedNavigation(
            resId = R.id.folderPickerFragment,
            args = FolderPickerFragmentArgs(
                threadsUids = threadsUids.toTypedArray(),
                messagesUids = messagesUids,
                action = FolderPickerAction.MOVE,
                sourceFolderId = sourceFolderId,
                isFromSearch = navigationArgs.isFromSearch,
            ).toBundle()
        )
    }

    private fun observeReportPhishingResult() {
        actionsViewModel.reportPhishingTrigger.observe(viewLifecycleOwner) {
            descriptionDialog.resetLoadingAndDismiss()
            findNavController().popBackStack()
        }
    }

    private fun observePotentialBlockedSenders() {
        junkMessagesViewModel.potentialBlockedUsers.observe(viewLifecycleOwner) { potentialUsersToBlock ->
            val isFromSpam = mainViewModel.currentFolder.value?.role == FolderRole.SPAM
            val isFromDraft = mainViewModel.currentFolder.value?.role == FolderRole.DRAFT
            setBlockUserUi(binding.blockSender, potentialUsersToBlock, isFromSpam, isFromDraft)
            hideFirstActionItemDivider()
        }
    }

    private fun setStateDependentUi(shouldRead: Boolean, shouldFavorite: Boolean, isFromArchive: Boolean, threads: Set<Thread>) {
        with(binding) {
            val isFromDraft = mainViewModel.currentFolder.value?.role == FolderRole.DRAFT
            if (isFromDraft) {
                mainActions.isVisible = false
                phishing.isVisible = false
                favorite.isVisible = false
            } else {
                val (readIcon, readText) = getReadIconAndShortText(shouldRead)
                mainActions.setAction(R.id.actionReadUnread, readIcon, readText)

                val (archiveIcon, archiveText) = getArchiveIconAndShortText(isFromArchive)
                mainActions.setAction(R.id.actionArchive, archiveIcon, archiveText)

                val (favoriteIcon, favoriteText) = getFavoriteIconAndShortText(shouldFavorite)
                favorite.apply {
                    setIconResource(favoriteIcon)
                    setTitle(favoriteText)
                }
            }

            if (!navigationArgs.isFromSearch) setSnoozeUi(threads)
            ThreadActionsBottomSheetDialog.setSpamUi(
                spam = spam,
                isFromSpam = mainViewModel.currentFolder.value?.role == FolderRole.SPAM,
                isFromDraft = isFromDraft,
            )
            hideFirstActionItemDivider()
        }
    }

    private fun setSnoozeUi(threads: Set<Thread>) = with(binding) {
        fun hasMixedSnoozeState(): Boolean {
            val isFirstThreadSnoozed = threads.firstOrNull()?.isSnoozed() ?: false
            return threads.any { it.isSnoozed() != isFirstThreadSnoozed }
        }

        val currentFolderRole = mainViewModel.currentFolder.value?.role
        val shouldDisplaySnoozeActions = SharedUtils.shouldDisplaySnoozeActions(mainViewModel, localSettings, currentFolderRole)
        if (shouldDisplaySnoozeActions.not() || hasMixedSnoozeState()) {
            snooze.isGone = true
            modifySnooze.isGone = true
            cancelSnooze.isGone = true
        } else {
            val areThreadSnoozed = threads.any { it.isSnoozed() }

            snooze.isVisible = areThreadSnoozed.not()
            modifySnooze.isVisible = areThreadSnoozed
            cancelSnooze.isVisible = areThreadSnoozed
        }
    }

    private fun hideFirstActionItemDivider() {
        getFirstVisibleActionItemView()?.setDividerVisibility(false)
    }

    private fun getFirstVisibleActionItemView(): ActionItemView? {
        return (binding.actionsLayout.children.firstOrNull { it is ActionItemView && it.isVisible } as ActionItemView?)
    }

    @Parcelize
    data class JunkThreads(val threadUids: List<String>) : Parcelable

    companion object {
        const val TAG = "MultiSelectBottomSheetDialog"
    }
}
