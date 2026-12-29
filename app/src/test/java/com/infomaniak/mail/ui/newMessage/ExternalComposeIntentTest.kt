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

import android.content.Intent
import androidx.lifecycle.SavedStateHandle
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExternalComposeIntentTest {

    private val distantResourcesKey = NewMessageActivityArgs::shouldLoadDistantResources.name

    @Test
    fun `external compose intent strips distant resources`() {
        val intent = composeIntent(Intent.ACTION_VIEW)

        intent.sanitizeExternalComposeIntent()

        verify(exactly = 1) { intent.removeExtra(distantResourcesKey) }
    }

    @Test
    fun `internal compose intent keeps distant resources`() {
        val intent = composeIntent(intentAction = null)

        intent.sanitizeExternalComposeIntent()

        verify(exactly = 0) { intent.removeExtra(distantResourcesKey) }
    }

    @Test
    fun `external compose restoration clears distant resources`() {
        val savedStateHandle = SavedStateHandle(mapOf(distantResourcesKey to true))

        savedStateHandle.sanitizeExternalComposeState(composeIntent(Intent.ACTION_SENDTO))

        assertFalse(savedStateHandle.get<Boolean>(distantResourcesKey)!!)
    }

    @Test
    fun `internal compose restoration keeps distant resources`() {
        val savedStateHandle = SavedStateHandle(mapOf(distantResourcesKey to true))

        savedStateHandle.sanitizeExternalComposeState(composeIntent(intentAction = null))

        assertTrue(savedStateHandle.get<Boolean>(distantResourcesKey)!!)
    }

    private fun composeIntent(intentAction: String?) = mockk<Intent>(relaxed = true) {
        every { action } returns intentAction
        every { hasCategory(Intent.CATEGORY_BROWSABLE) } returns false
    }
}
