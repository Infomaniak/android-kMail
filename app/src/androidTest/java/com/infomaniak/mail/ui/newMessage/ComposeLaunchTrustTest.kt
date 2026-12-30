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
import android.os.Bundle
import androidx.lifecycle.SavedStateHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ComposeLaunchTrustTest {

    private val distantResourcesKey = NewMessageActivityArgs::shouldLoadDistantResources.name
    private val draftLocalUuidKey = NewMessageActivityArgs::draftLocalUuid.name

    @Test
    fun realExternalExplicitIntentOverwritesForgedTrustAfterRecreation() {
        val launchIntent = Intent().apply {
            component = ComponentName(PACKAGE_NAME, NewMessageActivity::class.java.name)
            COMPOSE_SENSITIVE_ARGUMENTS.forEach { putExtra(it, "forged") }
            putExtra(EXTRA_IS_INTERNAL_COMPOSE_LAUNCH, true)
        }
        val intent = Intent(launchIntent)
        intent.setComposeLaunchTrust()
        intent.sanitizeExternalComposeIntent()

        assertTrue(intent.isUntrustedComposeLaunch())
        assertFalse(intent.getBooleanExtra(EXTRA_IS_INTERNAL_COMPOSE_LAUNCH, true))
        COMPOSE_SENSITIVE_ARGUMENTS.forEach { assertFalse(intent.hasExtra(it)) }

        val outState = Bundle()
        saveComposeLaunchTrust(outState, isInternal = false)
        val recreatedIntent = Intent(launchIntent)
        recreatedIntent.restoreComposeLaunchTrust(outState)
        recreatedIntent.sanitizeExternalComposeIntent()

        assertTrue(recreatedIntent.isUntrustedComposeLaunch())
        assertFalse(recreatedIntent.getBooleanExtra(EXTRA_IS_INTERNAL_COMPOSE_LAUNCH, true))
        COMPOSE_SENSITIVE_ARGUMENTS.forEach { assertFalse(recreatedIntent.hasExtra(it)) }

        val restoredState = SavedStateHandle(
            COMPOSE_SENSITIVE_ARGUMENTS.associateWith { "forged" } + mapOf(EXTRA_IS_INTERNAL_COMPOSE_LAUNCH to true)
        )
        restoredState.sanitizeExternalComposeState(recreatedIntent)
        assertTrue(restoredState.shouldCreateNewDraft(recreatedIntent))
        assertSensitiveArgumentsRemoved(restoredState)
    }

    @Test
    fun realMainActivityIntentKeepsInternalComposeArguments() {
        val intent = Intent().apply { putExtra(distantResourcesKey, true) }.markAsInternalComposeLaunch()

        intent.setComposeLaunchTrust()
        intent.sanitizeExternalComposeIntent()

        assertFalse(intent.isUntrustedComposeLaunch())
        assertTrue(intent.getBooleanExtra(EXTRA_IS_INTERNAL_COMPOSE_LAUNCH, false))
        assertTrue(intent.getBooleanExtra(distantResourcesKey, false))
    }

    @Test
    fun realShortcutIntentReusesItsSavedDraftAfterRecreation() {
        val launchIntent = Intent().apply { putExtra(distantResourcesKey, true) }.markAsInternalComposeLaunch()
        val intent = Intent(launchIntent)
        intent.setComposeLaunchTrust()
        intent.sanitizeExternalComposeIntent()
        val initialState = SavedStateHandle()
        initialState.sanitizeExternalComposeState(intent)
        assertTrue(initialState.shouldCreateNewDraft(intent))

        val outState = Bundle()
        saveComposeLaunchTrust(outState, isInternal = true)
        val recreatedIntent = Intent(launchIntent)
        recreatedIntent.restoreComposeLaunchTrust(outState)
        recreatedIntent.sanitizeExternalComposeIntent()
        val restoredState = SavedStateHandle(mapOf(draftLocalUuidKey to DRAFT_LOCAL_UUID))
        restoredState.sanitizeExternalComposeState(recreatedIntent)

        assertTrue(recreatedIntent.getBooleanExtra(EXTRA_IS_INTERNAL_COMPOSE_LAUNCH, false))
        assertTrue(recreatedIntent.getBooleanExtra(distantResourcesKey, false))
        assertFalse(restoredState.shouldCreateNewDraft(recreatedIntent))
    }

    @Test
    fun realForgedIntentWithoutVerifiedInstanceStateFailsClosed() {
        val intent = Intent().apply { putExtra(EXTRA_IS_INTERNAL_COMPOSE_LAUNCH, true) }

        intent.restoreComposeLaunchTrust(Bundle())

        assertTrue(intent.isUntrustedComposeLaunch())
        assertFalse(intent.getBooleanExtra(EXTRA_IS_INTERNAL_COMPOSE_LAUNCH, true))
    }

    @Test
    fun forwardedOrReplayedIntentWithoutAFreshTokenIsUntrusted() {
        // An Activity relaying a compose Intent with FLAG_ACTIVITY_FORWARD_RESULT is reported as MainActivity,
        // so trust must only come from the one-use token.
        val forwardedIntent = Intent().apply {
            putExtra(EXTRA_IS_INTERNAL_COMPOSE_LAUNCH, true)
            putExtra(distantResourcesKey, true)
        }
        forwardedIntent.setComposeLaunchTrust()
        forwardedIntent.sanitizeExternalComposeIntent()

        assertTrue(forwardedIntent.isUntrustedComposeLaunch())
        assertFalse(forwardedIntent.hasExtra(distantResourcesKey))

        val internalIntent = Intent().markAsInternalComposeLaunch()
        val replayedIntent = Intent(internalIntent)
        internalIntent.setComposeLaunchTrust()
        replayedIntent.setComposeLaunchTrust()

        assertFalse(internalIntent.isUntrustedComposeLaunch())
        assertTrue(replayedIntent.isUntrustedComposeLaunch())
    }

    private fun assertSensitiveArgumentsRemoved(savedStateHandle: SavedStateHandle) {
        COMPOSE_SENSITIVE_ARGUMENTS.forEach { assertNull(savedStateHandle.get<Any?>(it)) }
    }

    private companion object {
        const val PACKAGE_NAME = "com.infomaniak.mail"
        const val DRAFT_LOCAL_UUID = "draft-uuid"
    }
}
