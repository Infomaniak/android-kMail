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
package com.infomaniak.mail.data.models.extensions

import com.infomaniak.mail.data.models.Attachment
import com.infomaniak.mail.data.models.message.Message
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageExtensionsTest {

    @Test
    fun nonInlineAttachments_keepsRegularAttachmentsEvenWithAContentId() {
        val inlineImage = Json.decodeFromString<Attachment>("""{"disposition":"inline","mime_type":"image/png"}""")
        val attachedImage = Json.decodeFromString<Attachment>(
            """{"disposition":"attachment","mime_type":"image/png","content_id":"attached-image"}""",
        )
        val implicitAttachment = Attachment()
        val message = Message().apply { attachments.addAll(listOf(inlineImage, attachedImage, implicitAttachment)) }

        assertEquals(listOf(attachedImage, implicitAttachment), message.nonInlineAttachments)
        assertEquals(listOf(inlineImage, attachedImage, implicitAttachment), message.attachments.toList())
    }

    @Test
    fun nonInlineAttachments_isEmptyWhenTheMessageOnlyContainsInlineImages() {
        val inlineImage = Attachment().apply { markAsInline("inline-image") }
        val message = Message().apply { attachments.add(inlineImage) }

        assertTrue(message.nonInlineAttachments.isEmpty())
    }
}
