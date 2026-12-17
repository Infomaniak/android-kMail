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
package com.infomaniak.mail.workers

import androidx.work.Data
import androidx.work.workDataOf
import com.infomaniak.core.sentry.SentryLog
import com.infomaniak.mail.data.models.draft.DraftAction
import com.infomaniak.mail.workers.DraftsActionsWorker.Companion.draftActionResult
import com.infomaniak.mail.workers.DraftsActionsWorker.Companion.getResultDraftAction
import io.mockk.every
import io.mockk.just
import io.mockk.mockkObject
import io.mockk.runs
import io.mockk.unmockkObject
import io.mockk.verify
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DraftActionResultTest {

    @Test
    fun `worker output contains the exact enum name and decodes for the UI`() {
        val expectedNames = mapOf(
            DraftAction.SAVE to "SAVE",
            DraftAction.SEND to "SEND",
            DraftAction.SEND_REACTION to "SEND_REACTION",
            DraftAction.SCHEDULE to "SCHEDULE",
        )

        expectedNames.forEach { (action, name) ->
            val output = workDataOf(draftActionResult(action))

            assertEquals(name, output.getString(ACTION_KEY))
            assertEquals(action, output.getResultDraftAction())
        }
    }

    @Test
    fun `UI ignores a missing or null action`() {
        assertNull(Data.EMPTY.getResultDraftAction())
        assertNull(workDataOf(draftActionResult(null)).getResultDraftAction())
    }

    @Test
    fun `UI reports and ignores unknown actions and lowercase API values`() {
        mockkObject(SentryLog)
        every { SentryLog.e(any(), any(), any()) } just runs

        try {
            listOf("UNKNOWN", DraftAction.SEND_REACTION.apiValue).forEach { value ->
                assertNull(workDataOf(ACTION_KEY to value).getResultDraftAction())
                verify(exactly = 1) { SentryLog.e(any(), match { it.contains(value) }, any()) }
            }
        } finally {
            unmockkObject(SentryLog)
        }
    }

    private companion object {
        const val ACTION_KEY = "resultDraftActionKey"
    }
}
