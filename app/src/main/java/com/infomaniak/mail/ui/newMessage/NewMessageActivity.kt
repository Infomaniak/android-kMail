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
@file:OptIn(ExperimentalSplittiesApi::class)

package com.infomaniak.mail.ui.newMessage

import android.annotation.SuppressLint
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.webkit.WebView
import androidx.activity.viewModels
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.lifecycleScope
import androidx.navigation.NavDestination
import androidx.navigation.fragment.NavHostFragment
import com.infomaniak.mail.BuildConfig
import com.infomaniak.mail.MatomoMail.trackDestination
import com.infomaniak.mail.R
import com.infomaniak.mail.data.models.AppSettings
import com.infomaniak.mail.data.models.draft.DraftAction
import com.infomaniak.mail.databinding.ActivityNewMessageBinding
import com.infomaniak.mail.ui.BaseActivity
import com.infomaniak.mail.ui.LaunchActivity
import com.infomaniak.mail.ui.MainActivity
import com.infomaniak.mail.ui.main.SnackbarManager
import com.infomaniak.mail.utils.AccountUtils
import com.infomaniak.mail.utils.SentryDebug
import com.infomaniak.mail.utils.Utils.Shortcuts
import com.infomaniak.mail.workers.DraftsActionsWorker
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import splitties.experimental.ExperimentalSplittiesApi
import javax.inject.Inject
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

@AndroidEntryPoint
class NewMessageActivity : BaseActivity() {

    private val binding by lazy { ActivityNewMessageBinding.inflate(layoutInflater) }
    private val newMessageViewModel: NewMessageViewModel by viewModels()
    private val aiViewModel: AiViewModel by viewModels()
    private var isVerifiedInternalComposeLaunch = false

    private val navController by lazy {
        (supportFragmentManager.findFragmentById(R.id.newMessageHostFragment) as NavHostFragment).navController
    }

    @Inject
    lateinit var globalCoroutineScope: CoroutineScope

    @Inject
    lateinit var snackbarManager: SnackbarManager

    @Inject
    lateinit var draftsActionsWorkerScheduler: DraftsActionsWorker.Scheduler

    override fun onCreate(savedInstanceState: Bundle?) {
        if (savedInstanceState == null) {
            intent.setComposeLaunchTrust()
        } else {
            intent.restoreComposeLaunchTrust(savedInstanceState)
        }
        isVerifiedInternalComposeLaunch = !intent.isUntrustedComposeLaunch()
        intent.sanitizeExternalComposeIntent()
        super.onCreate(savedInstanceState)
        WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG)

        ShortcutManagerCompat.reportShortcutUsed(this@NewMessageActivity, Shortcuts.NEW_MESSAGE.id)
        setContentView(binding.root)
        addTwoFactorAuthOverlay()

        if (!isAuth()) {
            finish()
            return
        }

        lifecycleScope.launch {
            // This awaits indefinitely until the currentMailbox in the viewModel is null.
            // If this is the case, we quit the activity
            newMessageViewModel.awaitNoMailboxSignal()
            finish()
        }

        setupNavGraphStartDestination()
        setupNavController()
        setupFeatureFlagIfMailTo()
    }

    private fun isAuth(): Boolean {
        if (AccountUtils.currentUserId == AppSettings.DEFAULT_ID) {
            startActivity(Intent(this, LaunchActivity::class.java))
            return false
        }

        return true
    }

    private fun setupNavGraphStartDestination() {
        lifecycleScope.launch {
            val isSendIntent = intent.action in setOf(
                Intent.ACTION_SEND,
                Intent.ACTION_SEND_MULTIPLE,
                Intent.ACTION_VIEW,
                Intent.ACTION_SENDTO
            )

            val startDestinationId = when {
                isSendIntent && newMessageViewModel.hasMultiMailboxes() -> R.id.selectMailboxFragment
                newMessageViewModel.canSendEmails() -> R.id.newMessageFragment
                else -> {
                    handleDisabledSending()
                    return@launch
                }
            }

            val navGraph = navController.navInflater.inflate(R.navigation.new_message_navigation)
            navGraph.setStartDestination(startDestinationId)
            navController.graph = navGraph

            setupSnackbar()
        }
    }

    private fun handleDisabledSending() {
        Intent(this@NewMessageActivity, MainActivity::class.java).apply {
            putExtra(MainActivity.EXTRA_SHOW_ADMIN_DISABLED_SENDING_SNACKBAR, true)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        }.also(::startActivity)
        finish()
    }

    private fun setupSnackbar() {
        fun getAnchor(): View? = when (navController.currentDestination?.id) {
            R.id.newMessageFragment -> findViewById(R.id.editorToolbar)
            R.id.aiPropositionFragment -> findViewById(R.id.aiPropositionBottomBar)
            else -> null
        }

        snackbarManager.setup(view = binding.root, activity = this, getAnchor = ::getAnchor)
    }

    private fun setupNavController() {
        navController.addOnDestinationChangedListener { _, destination, arguments ->
            onDestinationChanged(destination, arguments)
        }
    }

    private fun setupFeatureFlagIfMailTo() = lifecycleScope.launch {
        when (intent.action) {
            Intent.ACTION_SEND,
            Intent.ACTION_SEND_MULTIPLE,
            Intent.ACTION_VIEW,
            Intent.ACTION_SENDTO -> with(newMessageViewModel.currentMailbox()) {
                aiViewModel.updateFeatureFlag(objectId, uuid)
            }
        }
    }

    // This `SuppressLint` seems useless, but it's for the CI. Don't remove it.
    @SuppressLint("RestrictedApi")
    private fun onDestinationChanged(destination: NavDestination, arguments: Bundle?) {
        SentryDebug.addNavigationBreadcrumb(destination.displayName, arguments)
        trackDestination(destination)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        saveComposeLaunchTrust(outState, isVerifiedInternalComposeLaunch)
        super.onSaveInstanceState(outState)
    }

    override fun onStop() {
        saveDraft()
        super.onStop()
    }

    private fun saveDraft() {
        val draftSaveConfiguration = DraftSaveConfiguration(
            action = newMessageViewModel.draftAction,
            isFinishing = isFinishing,
            isTaskRoot = isTaskRoot,
            startWorkerCallback = ::startWorker,
        )

        newMessageViewModel.waitForBodyAndSubjectToExecuteDraftAction(draftSaveConfiguration)
    }

    private fun startWorker() {
        globalCoroutineScope.launch {
            draftsActionsWorkerScheduler.scheduleWork(
                draftLocalUuid = newMessageViewModel.draftLocalUuid(),
                mailboxId = newMessageViewModel.currentMailbox().mailboxId,
                userId = newMessageViewModel.currentUserIdFlow.value ?: return@launch,
            )
        }
    }

    data class DraftSaveConfiguration(
        val action: DraftAction,
        val isFinishing: Boolean,
        val isTaskRoot: Boolean,
        val startWorkerCallback: () -> Unit,
    ) {
        var subjectValue: String = ""
            private set
        var uiBodyValue: String = ""
            private set

        fun addSubjectAndBody(subject: String, body: String) {
            subjectValue = subject
            uiBodyValue = body
        }
    }
}

internal const val EXTRA_IS_INTERNAL_COMPOSE_LAUNCH = "com.infomaniak.mail.extra.IS_INTERNAL_COMPOSE_LAUNCH"
private const val EXTRA_COMPOSE_LAUNCH_TOKEN = "com.infomaniak.mail.extra.COMPOSE_LAUNCH_TOKEN"
private const val STATE_IS_INTERNAL_COMPOSE_LAUNCH = "com.infomaniak.mail.state.IS_INTERNAL_COMPOSE_LAUNCH"

internal val COMPOSE_SENSITIVE_ARGUMENTS = listOf(
    NewMessageActivityArgs::arrivedFromExistingDraft.name,
    NewMessageActivityArgs::shouldLoadDistantResources.name,
    NewMessageActivityArgs::draftLocalUuid.name,
    NewMessageActivityArgs::draftResource.name,
    NewMessageActivityArgs::messageUid.name,
    NewMessageActivityArgs::draftMode.name,
    NewMessageActivityArgs::previousMessageUid.name,
    NewMessageActivityArgs::notificationId.name,
)

/**
 * Whether this launch did not carry a valid token from [markAsInternalComposeLaunch]. This does not inspect action or category.
 *
 * [EXTRA_IS_INTERNAL_COMPOSE_LAUNCH] is sender-controlled until [setComposeLaunchTrust] or [restoreComposeLaunchTrust]
 * overwrites it at the very start of `onCreate()`. Never read it before that.
 */
internal fun Intent.isUntrustedComposeLaunch(): Boolean {
    return !getBooleanExtra(EXTRA_IS_INTERNAL_COMPOSE_LAUNCH, false)
}

/**
 * Marks an Intent built by [MainActivity] as an internal compose launch, with a token that is valid once in this process.
 *
 * The caller identity (`callingPackage`/`callingActivity`) cannot be used instead: an Activity that MainActivity started for
 * result can start this Activity with `FLAG_ACTIVITY_FORWARD_RESULT`, and would then be reported as MainActivity.
 */
internal fun Intent.markAsInternalComposeLaunch(): Intent = putExtra(EXTRA_COMPOSE_LAUNCH_TOKEN, ComposeLaunchTokens.issue())

internal fun Intent.setComposeLaunchTrust() {
    val isInternal = ComposeLaunchTokens.consume(getStringExtra(EXTRA_COMPOSE_LAUNCH_TOKEN))
    removeExtra(EXTRA_COMPOSE_LAUNCH_TOKEN)
    putExtra(EXTRA_IS_INTERNAL_COMPOSE_LAUNCH, isInternal)
}

internal object ComposeLaunchTokens {
    private val issuedTokens = ConcurrentHashMap.newKeySet<String>()

    fun issue(): String = UUID.randomUUID().toString().also(issuedTokens::add)

    fun consume(token: String?): Boolean = token != null && issuedTokens.remove(token)
}

internal fun saveComposeLaunchTrust(outState: Bundle, isInternal: Boolean) {
    outState.putBoolean(STATE_IS_INTERNAL_COMPOSE_LAUNCH, isInternal)
}

internal fun Intent.restoreComposeLaunchTrust(savedInstanceState: Bundle) {
    // The original launch Intent may be restored with forged extras; only instance state is trusted here.
    putExtra(EXTRA_IS_INTERNAL_COMPOSE_LAUNCH, savedInstanceState.getBoolean(STATE_IS_INTERNAL_COMPOSE_LAUNCH, false))
}

/**
 * This Activity is exported, so any app or webpage can start it with a compose Intent.
 * Such an Intent must never be trusted for security reasons.
 * Hence, we strip these arguments before `super.onCreate()`, i.e. before the NavController reads them.
 */
internal fun Intent.sanitizeExternalComposeIntent() {
    if (!isUntrustedComposeLaunch()) return

    COMPOSE_SENSITIVE_ARGUMENTS.forEach { removeExtra(it) }
}

internal fun SavedStateHandle.sanitizeExternalComposeState(intent: Intent) {
    val isInternal = !intent.isUntrustedComposeLaunch()
    this[EXTRA_IS_INTERNAL_COMPOSE_LAUNCH] = isInternal
    if (isInternal) return

    COMPOSE_SENSITIVE_ARGUMENTS.forEach { remove<Any?>(it) }
}
