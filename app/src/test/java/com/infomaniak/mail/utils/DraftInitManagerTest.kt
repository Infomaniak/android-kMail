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
package com.infomaniak.mail.utils

import com.infomaniak.mail.data.models.draft.Draft.DraftMode
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Test

class DraftInitManagerTest {

    private val manager = DraftInitManager(mockk(), mockk(), mockk())

    @Test
    fun formatSubject_replyPreservesPartialCaseInsensitiveMatches() {
        listOf(DraftMode.REPLY, DraftMode.REPLY_ALL).forEach { mode ->
            listOf("Re: Meeting", "[List] aW: Meeting", "rIf: Meeting").forEach { subject ->
                assertEquals(subject, manager.formatSubject(mode, subject))
            }
        }
    }

    @Test
    fun formatSubject_forwardPreservesPartialCaseInsensitiveMatches() {
        listOf("Fw: Meeting", "[List] fWd: Meeting", "Tr: Meeting").forEach { subject ->
            assertEquals(subject, manager.formatSubject(DraftMode.FORWARD, subject))
        }
    }

    @Test
    fun formatSubject_addsPrefixWhenNoMatchingMarkerExists() {
        listOf(DraftMode.REPLY, DraftMode.REPLY_ALL).forEach { mode ->
            assertEquals("Re: Meeting", manager.formatSubject(mode, "Meeting"))
            assertEquals("Re: ", manager.formatSubject(mode, null))
        }
        assertEquals("Fw: Meeting", manager.formatSubject(DraftMode.FORWARD, "Meeting"))
        assertEquals("Fw: ", manager.formatSubject(DraftMode.FORWARD, null))
    }
}
