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
package com.infomaniak.mail.ui.newMessage

import android.content.ComponentName
import android.content.Intent
import androidx.lifecycle.SavedStateHandle
import com.infomaniak.mail.ui.MainActivity
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExternalComposeIntentTest {

    private val packageName = "com.infomaniak.mail"
    private val distantResourcesKey = NewMessageActivityArgs::shouldLoadDistantResources.name
    private val draftLocalUuidKey = NewMessageActivityArgs::draftLocalUuid.name

    @Test
    fun `external compose intent strips distant resources`() {
        val intent = composeIntent(Intent.ACTION_VIEW)

        intent.sanitizeExternalComposeIntent()

        verify(exactly = 1) { intent.removeExtra(distantResourcesKey) }
    }

    @Test
    fun `explicit external component with null action strips distant resources`() {
        val intent = composeIntent(intentAction = null, isInternalLaunch = true)
        every { intent.component } returns component(packageName, NewMessageActivity::class.java.name)

        intent.setComposeLaunchTrust(
            callingPackage = "attacker.app",
            callingActivity = component("attacker.app", "attacker.app.MainActivity"),
            packageName = packageName,
        )
        every { intent.getBooleanExtra(EXTRA_IS_INTERNAL_COMPOSE_LAUNCH, false) } returns false
        intent.sanitizeExternalComposeIntent()

        assertTrue(intent.isExternalComposeIntent())
        verify(exactly = 1) { intent.putExtra(EXTRA_IS_INTERNAL_COMPOSE_LAUNCH, false) }
        verify(exactly = 1) { intent.removeExtra(distantResourcesKey) }

        val savedStateHandle = SavedStateHandle(mapOf(distantResourcesKey to true))
        savedStateHandle.sanitizeExternalComposeState(intent)
        assertFalse(savedStateHandle.get<Boolean>(EXTRA_IS_INTERNAL_COMPOSE_LAUNCH)!!)
        assertFalse(savedStateHandle.get<Boolean>(distantResourcesKey)!!)
    }

    @Test
    fun `verified MainActivity caller keeps internal compose arguments`() {
        val intent = composeIntent(intentAction = null)
        intent.setComposeLaunchTrust(
            callingPackage = packageName,
            callingActivity = component(packageName, MainActivity::class.java.name),
            packageName = packageName,
        )
        every { intent.getBooleanExtra(EXTRA_IS_INTERNAL_COMPOSE_LAUNCH, false) } returns true

        intent.sanitizeExternalComposeIntent()

        assertFalse(intent.isExternalComposeIntent())
        verify(exactly = 1) { intent.putExtra(EXTRA_IS_INTERNAL_COMPOSE_LAUNCH, true) }
        verify(exactly = 0) { intent.removeExtra(any()) }
    }

    @Test
    fun `external compose restoration clears trust and distant resources`() {
        val savedStateHandle = SavedStateHandle(
            mapOf(
                EXTRA_IS_INTERNAL_COMPOSE_LAUNCH to true,
                distantResourcesKey to true,
            )
        )

        savedStateHandle.sanitizeExternalComposeState(composeIntent(Intent.ACTION_SENDTO))

        assertFalse(savedStateHandle.get<Boolean>(EXTRA_IS_INTERNAL_COMPOSE_LAUNCH)!!)
        assertFalse(savedStateHandle.get<Boolean>(distantResourcesKey)!!)
    }

    @Test
    fun `internal compose restoration keeps verified trust and distant resources`() {
        val savedStateHandle = SavedStateHandle(
            mapOf(
                EXTRA_IS_INTERNAL_COMPOSE_LAUNCH to false,
                distantResourcesKey to true,
            )
        )

        savedStateHandle.sanitizeExternalComposeState(composeIntent(intentAction = null, isInternalLaunch = true))

        assertTrue(savedStateHandle.get<Boolean>(EXTRA_IS_INTERNAL_COMPOSE_LAUNCH)!!)
        assertTrue(savedStateHandle.get<Boolean>(distantResourcesKey)!!)
    }

    @Test
    fun `internal shortcut creates then reuses its draft after recreation`() {
        val intent = composeIntent(intentAction = null, isInternalLaunch = true)
        val initialState = SavedStateHandle()
        initialState.sanitizeExternalComposeState(intent)
        assertTrue(initialState.shouldCreateNewDraft(intent))

        val recreatedState = SavedStateHandle(mapOf(draftLocalUuidKey to "draft-uuid"))
        recreatedState.sanitizeExternalComposeState(intent)

        assertFalse(recreatedState.shouldCreateNewDraft(intent))
    }

    @Test
    fun `external recreation cannot reuse a saved draft`() {
        val intent = composeIntent(intentAction = null)
        val recreatedState = SavedStateHandle(
            mapOf(
                EXTRA_IS_INTERNAL_COMPOSE_LAUNCH to true,
                draftLocalUuidKey to "draft-uuid",
            )
        )
        recreatedState.sanitizeExternalComposeState(intent)

        assertTrue(recreatedState.shouldCreateNewDraft(intent))
    }

    private fun composeIntent(intentAction: String?, isInternalLaunch: Boolean = false) = mockk<Intent>(relaxed = true) {
        every { action } returns intentAction
        every { getBooleanExtra(EXTRA_IS_INTERNAL_COMPOSE_LAUNCH, false) } returns isInternalLaunch
    }

    private fun component(packageName: String, className: String) = mockk<ComponentName> {
        every { this@mockk.packageName } returns packageName
        every { this@mockk.className } returns className
    }
}
