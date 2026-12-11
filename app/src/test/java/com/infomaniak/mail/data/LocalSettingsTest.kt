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
package com.infomaniak.mail.data

import android.content.Context
import android.content.SharedPreferences
import com.infomaniak.mail.data.LocalSettings.AccentColor
import com.infomaniak.mail.data.LocalSettings.AutoAdvanceMode
import com.infomaniak.mail.data.LocalSettings.EmailForwarding
import com.infomaniak.mail.data.LocalSettings.ExternalContent
import com.infomaniak.mail.data.LocalSettings.Theme
import com.infomaniak.mail.data.LocalSettings.ThreadDensity
import com.infomaniak.mail.data.LocalSettings.ThreadMode
import com.infomaniak.mail.data.models.SwipeAction
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class LocalSettingsTest {

    @Before
    fun clearStore() {
        store.clear()
    }

    @Test
    fun enumSettings_readValuesStoredByLegacySharedValues() {
        // Legacy SharedValues stored enums with `value.name`
        store["emailForwardingKey"] = "AS_ATTACHMENT"
        store["threadDensityKey"] = "COMPACT"
        store["themeKey"] = "DARK"
        store["accentColorKey"] = "BLUE"
        store["swipeRightKey"] = "ARCHIVE"
        store["swipeLeftKey"] = "QUICKACTIONS_MENU"
        store["threadModeKey"] = "MESSAGE"
        store["externalContentKey"] = "ASK_ME"
        store["autoAdvanceModeKey"] = "NATURAL_THREAD"
        store["autoAdvanceNaturalThreadKey"] = "PREVIOUS_THREAD"

        assertEquals(EmailForwarding.AS_ATTACHMENT, localSettings.emailForwarding)
        assertEquals(ThreadDensity.COMPACT, localSettings.threadDensity)
        assertEquals(Theme.DARK, localSettings.theme)
        assertEquals(AccentColor.BLUE, localSettings.accentColor)
        assertEquals(SwipeAction.ARCHIVE, localSettings.swipeRight)
        assertEquals(SwipeAction.QUICKACTIONS_MENU, localSettings.swipeLeft)
        assertEquals(ThreadMode.MESSAGE, localSettings.threadMode)
        assertEquals(ExternalContent.ASK_ME, localSettings.externalContent)
        assertEquals(AutoAdvanceMode.NATURAL_THREAD, localSettings.autoAdvanceMode)
        assertEquals(AutoAdvanceMode.PREVIOUS_THREAD, localSettings.autoAdvanceNaturalThread)
    }

    @Test
    fun enumSettings_writeEnumNameLikeLegacySharedValues() {
        localSettings.theme = Theme.LIGHT
        localSettings.swipeRight = SwipeAction.READ_UNREAD

        assertEquals("LIGHT", store["themeKey"])
        assertEquals("READ_UNREAD", store["swipeRightKey"])
    }

    private companion object {
        // LocalSettings is a process-wide singleton, so its backing store must be shared by all tests
        val store = mutableMapOf<String, Any?>()
        val localSettings = LocalSettings.getInstance(contextWith(fakeSharedPreferences(store)))

        private fun contextWith(sharedPreferences: SharedPreferences): Context {
            val context = mockk<Context>()
            every { context.applicationContext } returns context
            every { context.getSharedPreferences(any(), any()) } returns sharedPreferences
            return context
        }

        private fun fakeSharedPreferences(store: MutableMap<String, Any?>): SharedPreferences {
            val editor = mockk<SharedPreferences.Editor>(relaxed = true)
            every { editor.putString(any(), any()) } answers {
                store[firstArg()] = secondArg<String?>()
                editor
            }

            return mockk<SharedPreferences> {
                every { getString(any(), any()) } answers { store[firstArg()] as String? ?: secondArg() }
                every { edit() } returns editor
            }
        }
    }
}
