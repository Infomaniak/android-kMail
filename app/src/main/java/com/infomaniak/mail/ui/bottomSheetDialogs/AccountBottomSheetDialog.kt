/*
 * Infomaniak Mail - Android
 * Copyright (C) 2024-2026 Infomaniak Network SA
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
package com.infomaniak.mail.ui.bottomSheetDialogs

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.navArgs
import com.infomaniak.core.fragmentnavigation.safeBinding
import com.infomaniak.core.fragmentnavigation.safelyNavigate
import com.infomaniak.core.legacy.utils.context
import com.infomaniak.mail.MatomoMail.MatomoName
import com.infomaniak.mail.MatomoMail.trackAccountEvent
import com.infomaniak.mail.R
import com.infomaniak.mail.data.models.extensions.kSuite
import com.infomaniak.mail.databinding.BottomSheetAccountBinding
import com.infomaniak.mail.di.IoDispatcher
import com.infomaniak.mail.ui.MainActivity
import com.infomaniak.mail.ui.alertDialogs.DescriptionAlertDialog
import com.infomaniak.mail.ui.main.easterEgg.EventsEasterEgg
import com.infomaniak.mail.ui.main.user.SwitchUserAdapter
import com.infomaniak.mail.ui.main.user.SwitchUserViewModel
import com.infomaniak.mail.utils.AccountUtils
import com.infomaniak.mail.utils.ConfettiUtils
import com.infomaniak.mail.utils.ConfettiUtils.ConfettiType.COLORED_SNOW
import com.infomaniak.mail.utils.LogoutUser
import com.infomaniak.mail.utils.extensions.bindAlertToViewLifecycle
import com.infomaniak.mail.utils.extensions.launchLoginActivity
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject
import com.infomaniak.core.common.R as RCore

@AndroidEntryPoint
class AccountBottomSheetDialog : EdgeToEdgeBottomSheetDialog() {

    private var binding: BottomSheetAccountBinding by safeBinding()

    @Inject
    lateinit var logoutUser: LogoutUser

    @Inject
    lateinit var appScope: CoroutineScope

    @Inject
    @IoDispatcher
    lateinit var ioDispatcher: CoroutineDispatcher

    @Inject
    lateinit var descriptionDialog: DescriptionAlertDialog

    private val switchUserViewModel: SwitchUserViewModel by activityViewModels()

    private val navigationArgs: AccountBottomSheetDialogArgs by navArgs()
    private val accountsAdapter by lazy {
        SwitchUserAdapter(
            currentUserId = AccountUtils.currentUserId,
            shouldShowContactCard = navigationArgs.showContactCard,
            onChangingUserAccount = { user ->
                if (user.id == AccountUtils.currentUserId) {
                    ConfettiUtils.onEasterEggConfettiClicked(
                        container = (activity as? MainActivity)?.getConfettiContainer(),
                        type = COLORED_SNOW,
                        matomoValue = "Avatar",
                    )
                } else {
                    switchUserViewModel.switchAccount(user)
                }
            },
            onOpenContactCard = { user -> if (user.id == AccountUtils.currentUserId) openContactCard(user.id) },
        )
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        return BottomSheetAccountBinding.inflate(inflater, container, false).also { binding = it }.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?): Unit = with(binding) {
        super.onViewCreated(view, savedInstanceState)
        recyclerViewAccount.adapter = accountsAdapter
        logout.setOnClickListener {
            trackAccountEvent(MatomoName.LogOut)
            descriptionDialog.show(
                title = getString(RCore.string.confirmLogoutTitle),
                positiveButtonText = RCore.string.buttonLogOut,
                description = AccountUtils.currentUser?.let { getString(RCore.string.confirmLogoutDescription, it.email) } ?: "",
                displayLoader = false,
                onPositiveButtonClicked = ::logoutCurrentUser,
            )
        }
        addAccount.setOnClickListener {
            trackAccountEvent(MatomoName.Add)
            context.launchLoginActivity()
        }
        observeAccounts()

        bindAlertToViewLifecycle(descriptionDialog)

        showEasterEggHalloween()
    }

    override fun onResume() {
        super.onResume()
        accountsAdapter.animateCurrentUserQrCode(binding.recyclerViewAccount)
    }

    private fun logoutCurrentUser() = appScope.launch(ioDispatcher) {
        trackAccountEvent(MatomoName.LogOutConfirm)
        logoutUser(user = AccountUtils.currentUser!!)
    }

    private fun observeAccounts() = viewLifecycleOwner.lifecycleScope.launch {
        val accountsList = switchUserViewModel.accounts.first()

        binding.root.title = requireContext().resources.getQuantityString(
            R.plurals.titleMyAccount,
            accountsList.size,
            accountsList.size,
        )
        accountsAdapter.initializeAccounts(accountsList)
    }

    private fun showEasterEggHalloween() = lifecycleScope.launch {
        val currentMailbox = switchUserViewModel.currentMailbox.first()
        EventsEasterEgg.Halloween(currentMailbox.kSuite).show {
            val halloween = (activity as? MainActivity)?.getHalloweenLayout() ?: return@show
            if (halloween.isAnimating) return@show

            halloween.playAnimation()
        }
    }

    private fun openContactCard(userId: Int) {
        safelyNavigate(AccountBottomSheetDialogDirections.actionAccountBottomSheetDialogToContactCardFragment(userId))
        dismiss()
    }
}
