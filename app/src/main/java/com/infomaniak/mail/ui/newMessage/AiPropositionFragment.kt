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
@file:OptIn(ExperimentalSplittiesApi::class)

package com.infomaniak.mail.ui.newMessage

import android.os.Bundle
import android.transition.AutoTransition
import android.transition.ChangeBounds
import android.transition.Fade
import android.transition.Fade.IN
import android.transition.TransitionManager
import android.transition.TransitionSet
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.addCallback
import androidx.annotation.StringRes
import androidx.core.view.isGone
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import androidx.navigation.fragment.navArgs
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.infomaniak.core.fragmentnavigation.safelyNavigate
import com.infomaniak.core.matomo.Matomo.TrackerAction
import com.infomaniak.core.ui.view.extension.setMargins
import com.infomaniak.mail.MatomoMail.MatomoName
import com.infomaniak.mail.MatomoMail.trackAiWriterEvent
import com.infomaniak.mail.R
import com.infomaniak.mail.data.LocalSettings
import com.infomaniak.mail.data.cache.AiDraftCache
import com.infomaniak.mail.data.cache.mailboxContent.MessageController
import com.infomaniak.mail.data.models.ai.AiPromptOpeningStatus
import com.infomaniak.mail.data.models.correspondent.Recipient
import com.infomaniak.mail.data.models.draft.Draft.DraftMode
import com.infomaniak.mail.data.models.extensions.getRecipientsForReplyTo
import com.infomaniak.mail.databinding.DialogAiReplaceContentBinding
import com.infomaniak.mail.databinding.FragmentAiPropositionBinding
import com.infomaniak.mail.ui.MainViewModel
import com.infomaniak.mail.ui.alertDialogs.AiDescriptionAlertDialog
import com.infomaniak.mail.ui.main.thread.ThreadFragment.Companion.OPEN_AI_REPLY_PROPOSITION
import com.infomaniak.mail.ui.main.thread.actions.EuriaPromptBottomSheetArgs
import com.infomaniak.mail.ui.newMessage.AiViewModel.PropositionStatus
import com.infomaniak.mail.ui.newMessage.AiViewModel.Shortcut
import com.infomaniak.mail.utils.DraftInitManager
import com.infomaniak.mail.utils.MessageBodyUtils.asPlainText
import com.infomaniak.mail.utils.SimpleIconPopupMenu
import com.infomaniak.mail.utils.extensions.applyStatusBarInsets
import com.infomaniak.mail.utils.extensions.applyWindowInsetsListener
import com.infomaniak.mail.utils.extensions.changeToolbarColorOnScroll
import com.infomaniak.mail.utils.extensions.getBackNavigationResult
import com.infomaniak.mail.utils.extensions.safeArea
import com.infomaniak.mail.utils.extensions.safeNavigateToNewMessageActivity
import com.infomaniak.mail.utils.extensions.valueOrEmpty
import dagger.hilt.android.AndroidEntryPoint
import io.sentry.Sentry
import io.sentry.SentryLevel
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import splitties.experimental.ExperimentalSplittiesApi
import javax.inject.Inject
import com.infomaniak.core.legacy.R as RCore

@AndroidEntryPoint
class AiPropositionFragment : Fragment() {

    private var _binding: FragmentAiPropositionBinding? = null
    private val binding get() = _binding!! // This property is only valid between onCreateView and onDestroyView
    private val newMessageViewModel: NewMessageViewModel by activityViewModels()
    private val mainViewModel: MainViewModel by activityViewModels()
    private val aiViewModel: AiViewModel by activityViewModels()

    private val navigationArgs: AiPropositionFragmentArgs by navArgs()

    private var currentRequestJob: Job? = null

    private val refinePopupMenu by lazy {
        SimpleIconPopupMenu(requireContext(), R.menu.ai_refining_options, binding.refineButton, ::onMenuItemClicked)
    }

    private val replacementDialog by lazy {
        createReplaceContentDialog(onPositiveButtonClicked = {
            trackAiWriterEvent(MatomoName.ReplacePropositionConfirm)
            choosePropositionAndPopBack()
        })
    }

    @Inject
    lateinit var localSettings: LocalSettings

    @Inject
    lateinit var aiDraftCache: AiDraftCache

    @Inject
    lateinit var messageController: MessageController

    @Inject
    lateinit var subjectReplacementDialog: AiDescriptionAlertDialog

    @Inject
    lateinit var aiSharedData: AiSharedData

    @Inject
    lateinit var draftInitManager: DraftInitManager

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        return FragmentAiPropositionBinding.inflate(inflater, container, false).also { _binding = it }.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        handleEdgeToEdge()
        handleBackDispatcher()
        setUi()

        generateAiPropositionIfNeeded()

        observeAiProposition()
        observeBackNavigationResult()
    }

    override fun onDestroyView() {
        TransitionManager.endTransitions(binding.nestedScrollView)
        super.onDestroyView()
        _binding = null
    }

    override fun onDestroy() {
        currentRequestJob?.cancel()
        super.onDestroy()
    }

    private fun generateAiPropositionIfNeeded() {
        viewLifecycleOwner.lifecycleScope.launch {
            if (!isHostedByNewMessageActivity()) {
                // Add previous message context to reply with euria
                val previousMessageUid = navigationArgs.messageUid
                aiSharedData.previousMessageBodyPlainText = messageController.getMessage(previousMessageUid)?.body?.asPlainText()
            }

            if (aiViewModel.aiPropositionStatusLiveData.value == null) generateNewAiProposition()
        }
    }

    private fun handleBackDispatcher() {
        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner) { trackDismissalAndPopBack() }
    }

    private fun handleEdgeToEdge() = with(binding) {
        applyWindowInsetsListener { _, insets ->
            appBarLayout.applyStatusBarInsets(insets)
            with(insets.safeArea()) {
                aiPropositionBottomBarForeground.setMargins(left = left, bottom = bottom, right = right)
                aiResponseContainer.setMargins(left = left, right = right)
            }
        }
    }

    private fun setUi() = with(binding) {
        setToolbar()

        loadingPlaceholder.text = aiViewModel.aiPrompt
        if (!aiViewModel.isHistoryEmpty()) propositionTextView.text = aiViewModel.getLastMessage()

        insertPropositionButton.setOnClickListener {
            if (navigationArgs.isBodyBlank) {
                choosePropositionAndPopBack()
            } else {
                trackAiWriterEvent(MatomoName.ReplacePropositionDialog)
                replacementDialog.show()
            }
        }

        refineButton.setOnClickListener {
            trackAiWriterEvent(MatomoName.Refine)
            refinePopupMenu.show()
        }

        retryButton.setOnClickListener {
            trackAiWriterEvent(MatomoName.Retry)
            if (isHostedByNewMessageActivity()) {
                aiViewModel.aiPromptOpeningStatus.value = AiPromptOpeningStatus(
                    isOpened = true,
                    shouldResetPrompt = aiViewModel.aiPropositionStatusLiveData.value != PropositionStatus.CONTEXT_TOO_LONG,
                )
                findNavController().popBackStack()
            } else {
                safelyNavigate(
                    resId = R.id.euriaPromptBottomSheetDialog,
                    args = EuriaPromptBottomSheetArgs(messageUid = navigationArgs.messageUid).toBundle(),
                )
            }
        }

        errorBlock.setOnCloseListener {
            trackAiWriterEvent(MatomoName.DismissError)
            TransitionManager.beginDelayedTransition(nestedScrollView, ChangeBounds())
            errorBlock.isGone = true
        }
    }

    private fun isHostedByNewMessageActivity() = requireActivity() is NewMessageActivity

    private fun observeBackNavigationResult() {
        getBackNavigationResult<String>(R.id.aiPropositionFragment, OPEN_AI_REPLY_PROPOSITION) { _ ->
            aiViewModel.aiPropositionStatusLiveData.value = null
            generateNewAiProposition()
        }
    }

    private fun setToolbar() = with(binding) {
        changeToolbarColorOnScroll(appBarLayout, nestedScrollView)
        toolbar.setNavigationOnClickListener { trackDismissalAndPopBack() }
    }

    private fun trackDismissalAndPopBack() {
        trackAiWriterEvent(MatomoName.DismissProposition)
        findNavController().popBackStack()
    }

    private fun choosePropositionAndPopBack() = with(aiViewModel) {

        fun applyProposition(subject: String?, content: String) {
            if (isHostedByNewMessageActivity()) {
                aiOutputToInsert.value = subject to content
            } else {
                navigateToNewMessageActivityWithAiContent(subject, content)
                return
            }

            trackInsertionType()
            findNavController().popBackStack()
        }

        val (subject, content) = aiViewModel.splitBodyAndSubject(getLastMessage())

        if (subject == null || navigationArgs.isSubjectBlank) {
            applyProposition(subject, content)
        } else {
            trackAiWriterEvent(MatomoName.ReplaceSubjectDialog)
            subjectReplacementDialog.show(
                title = getString(R.string.aiReplaceSubjectTitle),
                description = getString(R.string.aiReplaceSubjectDescription, subject),
                displayLoader = false,
                displayCancelButton = true,
                positiveButtonText = R.string.aiReplacementDialogPositiveButton,
                negativeButtonText = RCore.string.buttonNo,
                onPositiveButtonClicked = {
                    trackAiWriterEvent(MatomoName.ReplaceSubjectConfirm)
                    applyProposition(subject, content)
                },
                onNegativeButtonClicked = {
                    trackAiWriterEvent(MatomoName.KeepSubject)
                    applyProposition(subject = null, content)
                },
            )
        }
    }

    private fun navigateToNewMessageActivityWithAiContent(subject: String?, content: String) {
        aiDraftCache.setAiDraft(subject, content)
        safeNavigateToNewMessageActivity(
            args = NewMessageActivityArgs(
                draftMode = DraftMode.REPLY_ALL,
                previousMessageUid = navigationArgs.messageUid,
                shouldLoadDistantResources = true,
            ).toBundle(),
        )
        findNavController().popBackStack()
    }

    private fun trackInsertionType() {
        trackAiWriterEvent(
            name = if (navigationArgs.isBodyBlank) MatomoName.InsertProposition else MatomoName.ReplaceProposition,
            action = TrackerAction.DATA,
        )
    }

    private fun onMenuItemClicked(menuItemId: Int) = with(aiViewModel) {
        val shortcut = Shortcut.entries.find { it.menuId == menuItemId }!!
        trackAiWriterEvent(shortcut.matomoName)

        if (shortcut == Shortcut.MODIFY) {
            if (isHostedByNewMessageActivity()) {
                aiPromptOpeningStatus.value = AiPromptOpeningStatus(isOpened = true, shouldResetPrompt = false)
                findNavController().popBackStack()
            } else {
                safelyNavigate(
                    resId = R.id.euriaPromptBottomSheetDialog,
                    args = EuriaPromptBottomSheetArgs(messageUid = navigationArgs.messageUid).toBundle(),
                )
            }
        } else {
            binding.loadingPlaceholder.text = getLastMessage()
            aiPropositionStatusLiveData.value = null
            lifecycleScope.launch {
                currentRequestJob = performShortcut(shortcut)
            }
        }
    }

    private fun Fragment.createReplaceContentDialog(
        onPositiveButtonClicked: () -> Unit,
    ) = with(DialogAiReplaceContentBinding.inflate(layoutInflater)) {
        dialogDescriptionLayout.apply {
            dialogTitle.text = getString(R.string.aiReplacementDialogTitle)
            dialogDescription.text = getString(R.string.aiReplacementDialogDescription)
        }

        MaterialAlertDialogBuilder(requireContext(), R.style.AiCursorAndPrimaryColorTheme)
            .setView(root)
            .setPositiveButton(R.string.aiReplacementDialogPositiveButton) { _, _ -> onPositiveButtonClicked() }
            .setNegativeButton(RCore.string.buttonCancel, null)
            .create()
    }

    private fun generateNewAiProposition() = lifecycleScope.launch {
        val selectedSignature = newMessageViewModel.fromLiveData.value?.signature
        val from: Recipient? = aiViewModel.makeFrom(email = selectedSignature?.senderEmail, name = selectedSignature?.senderName)
        val to: List<Recipient>
        val cc: List<Recipient>
        val bcc: List<Recipient>
        val subject: String

        if (isHostedByNewMessageActivity()) {
            // we are generating the proposition from a new message composition
            to = newMessageViewModel.toLiveData.valueOrEmpty()
            cc = newMessageViewModel.ccLiveData.valueOrEmpty()
            bcc = newMessageViewModel.bccLiveData.valueOrEmpty()
            subject = newMessageViewModel.subject
        } else {
            // we are generating the proposition from replyWithEuria in the threadFragment
            val message = messageController.getMessage(navigationArgs.messageUid) ?: return@launch
            val (replyTo, replyCc) = message.getRecipientsForReplyTo(replyAll = true)
            to = replyTo
            cc = replyCc
            bcc = emptyList()
            subject = draftInitManager.formatSubject(DraftMode.REPLY_ALL, message.subject)
        }

        currentRequestJob = aiViewModel.generateNewAiProposition(
            from = from,
            to = to,
            cc = cc,
            bcc = bcc,
            subject = subject,
        )
    }

    private fun observeAiProposition() {

        fun sendMissingContentSentry(status: PropositionStatus) {
            if (status == PropositionStatus.MISSING_CONTENT) {
                Sentry.captureMessage("AI call succeeded but no content returned", SentryLevel.ERROR)
            }
        }

        aiViewModel.aiPropositionStatusLiveData.observe(viewLifecycleOwner) { propositionStatus ->
            if (propositionStatus == null) {
                setUiVisibilityState(UiState.LOADING)
                return@observe
            }

            when (propositionStatus) {
                PropositionStatus.SUCCESS -> {
                    displaySuccess()
                }
                PropositionStatus.ERROR,
                PropositionStatus.PROMPT_TOO_LONG,
                PropositionStatus.CONTEXT_TOO_LONG,
                PropositionStatus.RATE_LIMIT_EXCEEDED,
                PropositionStatus.MISSING_CONTENT -> {
                    sendMissingContentSentry(propositionStatus)
                    propositionStatus.errorRes?.let { displayError(it) }
                }
            }
        }
    }

    private fun displaySuccess() {
        val autoTransition = AutoTransition()
        autoTransition.duration = REPLACEMENT_DURATION
        TransitionManager.beginDelayedTransition(binding.contentLayout, autoTransition)

        binding.propositionTextView.text = aiViewModel.getLastMessage()
        setUiVisibilityState(UiState.PROPOSITION)
    }

    private fun displayError(@StringRes errorRes: Int) {
        binding.errorBlock.title = getString(errorRes)
        setUiVisibilityState(UiState.ERROR)
    }

    private fun setUiVisibilityState(state: UiState) {
        when (state) {
            UiState.LOADING -> displayLoadingVisibility()
            UiState.PROPOSITION -> displayPropositionVisibility()
            UiState.ERROR -> {
                binding.nestedScrollView.smoothScrollTo(0, 0)
                displayErrorVisibility()
            }
        }
    }

    private fun setGenerationLoaderVisible(isVisible: Boolean) = with(binding) {
        generationLoaderText.isVisible = isVisible
        generationLoaderProgressBar.isVisible = isVisible
        generationLoaderGradient.isVisible = isVisible
    }

    private fun displayLoadingVisibility() = with(binding) {
        loadingPlaceholder.text = aiViewModel.aiPrompt
        loadingPlaceholder.isVisible = true
        setGenerationLoaderVisible(true)

        propositionTextView.isGone = true
        buttonLayout.isInvisible = true

        errorBlock.isGone = true
        retryButton.isGone = true

        refinePopupMenu.enableAllItems()
    }

    private fun displayPropositionVisibility() = with(binding) {
        loadingPlaceholder.isGone = true
        setGenerationLoaderVisible(false)

        propositionTextView.isVisible = true
        buttonLayout.isVisible = true

        errorBlock.isGone = true
        retryButton.isGone = true

        refinePopupMenu.enableAllItems()
    }

    private fun displayErrorVisibility() = with(binding) {
        val transition = TransitionSet()
            .setOrdering(TransitionSet.ORDERING_SEQUENTIAL)
            .addTransition(ChangeBounds())
            .addTransition(Fade(IN).addTarget(errorBlock))

        TransitionManager.beginDelayedTransition(nestedScrollView, transition)

        val isFirstTry = aiViewModel.isHistoryEmpty()
        if (isFirstTry) {
            loadingPlaceholder.isVisible = true
            propositionTextView.isGone = true

            buttonLayout.isInvisible = true
            retryButton.isVisible = true
        } else {
            loadingPlaceholder.isGone = true
            propositionTextView.isVisible = true

            buttonLayout.isVisible = true
            retryButton.isGone = true
        }

        setGenerationLoaderVisible(false)

        errorBlock.isVisible = true

        refinePopupMenu.disableAllItemButModify()
    }

    enum class UiState {
        LOADING,
        PROPOSITION,
        ERROR,
    }

    companion object {
        private const val REPLACEMENT_DURATION = 150L
    }
}
