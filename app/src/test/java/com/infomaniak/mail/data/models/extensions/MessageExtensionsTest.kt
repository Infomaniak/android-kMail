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
import com.infomaniak.mail.data.models.message.Body
import com.infomaniak.mail.data.models.message.Message
import com.infomaniak.mail.data.models.message.SubBody
import com.infomaniak.mail.utils.Utils.TEXT_HTML
import com.infomaniak.mail.utils.Utils.TEXT_PLAIN
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageExtensionsTest {

    @Test
    fun listedAttachments_keepsInlineImageWhenItsContentIdDoesNotMatchTheBody() {
        val inlineImage = Attachment().apply { markAsInline("embedded-image") }
        val unmatchedInlineImage = Attachment().apply { markAsInline("embedded") }
        val textOnlyImage = Attachment().apply { markAsInline("text-only-image") }
        val attachedImage = Json.decodeFromString<Attachment>(
            """{"disposition":"attachment","mime_type":"image/png","content_id":"attached-image"}""",
        )
        val message = Message().apply {
            body = Body().apply {
                type = TEXT_HTML
                value = """<img src="cid:embedded-image"><p>cid:text-only-image</p><img src="cid:attached-image">"""
            }
            attachments.addAll(listOf(inlineImage, unmatchedInlineImage, textOnlyImage, attachedImage))
        }

        assertEquals(listOf(unmatchedInlineImage, textOnlyImage, attachedImage), message.listedAttachments)
        assertEquals(listOf(inlineImage, unmatchedInlineImage, textOnlyImage, attachedImage), message.attachments.toList())
    }

    @Test
    fun listedAttachments_isEmptyWhenTheOnlyInlineImageIsReferenced() {
        val inlineImage = Json.decodeFromString<Attachment>(
            """{"disposition":"inline","mime_type":"image/png","content_id":"embedded-image"}""",
        )
        val message = Message().apply {
            body = Body().apply { value = """<img src="cid:embedded-image">""" }
            attachments.add(inlineImage)
        }

        assertTrue(message.listedAttachments.isEmpty())
    }

    @Test
    fun listedAttachments_keepsInlineImageWithoutAContentId() {
        val inlineImage = Json.decodeFromString<Attachment>("""{"disposition":"inline","mime_type":"image/png"}""")
        val emptyContentIdImage = Attachment().apply { markAsInline("") }
        val message = Message().apply {
            body = Body().apply { value = "<p>Message</p>" }
            attachments.addAll(listOf(inlineImage, emptyContentIdImage))
        }

        assertEquals(listOf(inlineImage, emptyContentIdImage), message.listedAttachments)
    }

    @Test
    fun listedAttachments_hidesInlineImageReferencedInSubBody() {
        val inlineImage = Attachment().apply { markAsInline("forwarded&image@example.test") }
        val message = Message().apply {
            body = Body().apply {
                type = TEXT_HTML
                value = "<p>Main message</p>"
                subBodies.add(SubBody().apply { bodyValue = """<img src="CID:forwarded&amp;image%40example.test">""" })
            }
            attachments.add(inlineImage)
        }

        assertTrue(message.listedAttachments.isEmpty())
    }

    @Test
    fun listedAttachments_doesNotInterpretPlainTextAsHtml() {
        val inlineImage = Attachment().apply { markAsInline("example-image") }
        val message = Message().apply {
            body = Body().apply {
                type = TEXT_PLAIN
                value = """<img src="cid:example-image">"""
            }
            attachments.add(inlineImage)
        }

        assertEquals(listOf(inlineImage), message.listedAttachments)
    }
}
