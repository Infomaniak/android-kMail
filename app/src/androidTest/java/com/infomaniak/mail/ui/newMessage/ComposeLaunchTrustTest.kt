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
import com.infomaniak.mail.ui.MainActivity
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ComposeLaunchTrustTest {

    private val distantResourcesKey = NewMessageActivityArgs::shouldLoadDistantResources.name
    private val draftLocalUuidKey = NewMessageActivityArgs::draftLocalUuid.name

    @Test
    fun `real external explicit intent overwrites forged trust after recreation`() {
        val launchIntent = Intent().apply {
            component = ComponentName(PACKAGE_NAME, NewMessageActivity::class.java.name)
            putExtra(EXTRA_IS_INTERNAL_COMPOSE_LAUNCH, true)
            putExtra(distantResourcesKey, true)
            putExtra(draftLocalUuidKey, DRAFT_LOCAL_UUID)
        }
        val intent = Intent(launchIntent)
        intent.setComposeLaunchTrust(
            callingPackage = "attacker.app",
            callingActivity = ComponentName("attacker.app", "attacker.app.MainActivity"),
            packageName = PACKAGE_NAME,
        )
        intent.sanitizeExternalComposeIntent()

        assertTrue(intent.isExternalComposeIntent())
        assertFalse(intent.getBooleanExtra(EXTRA_IS_INTERNAL_COMPOSE_LAUNCH, true))
        assertFalse(intent.hasExtra(distantResourcesKey))

        val outState = Bundle()
        intent.saveComposeLaunchTrust(outState)
        val recreatedIntent = Intent(launchIntent)
        recreatedIntent.restoreComposeLaunchTrust(outState)
        recreatedIntent.sanitizeExternalComposeIntent()

        assertTrue(recreatedIntent.isExternalComposeIntent())
        assertFalse(recreatedIntent.getBooleanExtra(EXTRA_IS_INTERNAL_COMPOSE_LAUNCH, true))
        assertFalse(recreatedIntent.hasExtra(distantResourcesKey))
        assertFalse(recreatedIntent.hasExtra(draftLocalUuidKey))

        val restoredState = SavedStateHandle(
            mapOf(
                distantResourcesKey to true,
                draftLocalUuidKey to DRAFT_LOCAL_UUID,
            )
        )
        restoredState.sanitizeExternalComposeState(recreatedIntent)
        assertTrue(restoredState.shouldCreateNewDraft(recreatedIntent))
        assertFalse(restoredState.get<Boolean>(distantResourcesKey)!!)
    }

    @Test
    fun `real MainActivity intent keeps internal compose arguments`() {
        val intent = Intent().apply { putExtra(distantResourcesKey, true) }

        intent.setComposeLaunchTrust(PACKAGE_NAME, mainActivityComponent(), PACKAGE_NAME)
        intent.sanitizeExternalComposeIntent()

        assertFalse(intent.isExternalComposeIntent())
        assertTrue(intent.getBooleanExtra(EXTRA_IS_INTERNAL_COMPOSE_LAUNCH, false))
        assertTrue(intent.getBooleanExtra(distantResourcesKey, false))
    }

    @Test
    fun `real shortcut intent reuses its saved draft after recreation`() {
        val launchIntent = Intent().apply { putExtra(distantResourcesKey, true) }
        val intent = Intent(launchIntent)
        intent.setComposeLaunchTrust(PACKAGE_NAME, mainActivityComponent(), PACKAGE_NAME)
        intent.sanitizeExternalComposeIntent()
        val initialState = SavedStateHandle()
        initialState.sanitizeExternalComposeState(intent)
        assertTrue(initialState.shouldCreateNewDraft(intent))

        val outState = Bundle()
        intent.saveComposeLaunchTrust(outState)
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
    fun `real forged intent without verified instance state fails closed`() {
        val intent = Intent().apply { putExtra(EXTRA_IS_INTERNAL_COMPOSE_LAUNCH, true) }

        intent.restoreComposeLaunchTrust(Bundle())

        assertTrue(intent.isExternalComposeIntent())
        assertFalse(intent.getBooleanExtra(EXTRA_IS_INTERNAL_COMPOSE_LAUNCH, true))
    }

    private fun mainActivityComponent() = ComponentName(PACKAGE_NAME, MainActivity::class.java.name)

    private companion object {
        const val PACKAGE_NAME = "com.infomaniak.mail"
        const val DRAFT_LOCAL_UUID = "draft-uuid"
    }
}
