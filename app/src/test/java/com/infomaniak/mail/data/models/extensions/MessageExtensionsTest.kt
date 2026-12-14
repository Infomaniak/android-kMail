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
import com.infomaniak.mail.utils.Utils
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageExtensionsTest {

    @Test
    fun listedAttachments_keepsInlineImageWhenItsContentIdDoesNotMatchTheBody() {
        val inlineImage = Attachment().apply { markAsInline("embedded-image") }
        val unmatchedInlineImage = Attachment().apply { markAsInline("footer-attachment") }
        val attachedImage = Json.decodeFromString<Attachment>(
            """{"disposition":"attachment","mime_type":"image/png","content_id":"attached-image"}""",
        )
        val message = Message().apply {
            body = Body().apply {
                value = """<img src="cid:embedded-image"><img src="cid:footer-body"><img src="cid:attached-image">"""
            }
            attachments.addAll(listOf(inlineImage, unmatchedInlineImage, attachedImage))
        }

        assertEquals(listOf(unmatchedInlineImage, attachedImage), message.listedAttachments)
        assertEquals(listOf(inlineImage, unmatchedInlineImage, attachedImage), message.attachments.toList())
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
    fun listedAttachments_onlyHidesExactCidReferences() {
        val logo = inlineAttachment("logo")
        val logoBanner = inlineAttachment("logo-banner")
        val textOnly = inlineAttachment("banner")
        val remoteUrl = inlineAttachment("remote")
        val comment = inlineAttachment("comment")
        val message = htmlMessage(
            """
            <img src="cid:logo-banner">
            <p>banner</p>
            <img src="https://example.test/cid:remote">
            <!-- <img src="cid:comment"> -->
            """.trimIndent(),
            logo, logoBanner, textOnly, remoteUrl, comment,
        )

        assertEquals(listOf(logo, textOnly, remoteUrl, comment), message.listedAttachments)
    }

    @Test
    fun listedAttachments_hidesEncodedAndUppercaseCidReferences() {
        val percentEncoded = inlineAttachment("image@example.test")
        val htmlEncoded = inlineAttachment("image&x@example.test")
        val uppercaseScheme = inlineAttachment("upper")
        val message = htmlMessage(
            """<img src="cid:image%40example.test"><img src="cid:image&amp;x@example.test"><img src=" CID:upper ">""",
            percentEncoded, htmlEncoded, uppercaseScheme,
        )

        assertTrue(message.listedAttachments.isEmpty())
    }

    @Test
    fun listedAttachments_hidesCssCidReferences() {
        val inlineStyle = inlineAttachment("inline-style")
        val styleSheet = inlineAttachment("style-sheet")
        val message = htmlMessage(
            """<style>.a { background: url('cid:style-sheet'); }</style><div style="background-image: URL(cid:inline-style)">""",
            inlineStyle, styleSheet,
        )

        assertTrue(message.listedAttachments.isEmpty())
    }

    @Test
    fun listedAttachments_hidesInlineImagesReferencedOnlyInSubBodies() {
        val inlineImage = inlineAttachment("forwarded-image")
        val message = htmlMessage("<p>Main body</p>", inlineImage).apply {
            body!!.subBodies.add(SubBody().apply { bodyValue = """<img src="cid:forwarded-image">""" })
        }

        assertTrue(message.listedAttachments.isEmpty())
    }

    @Test
    fun listedAttachments_keepsInlineImagesOfPlainTextBodies() {
        val inlineImage = inlineAttachment("plain-image")
        val message = htmlMessage("""<img src="cid:plain-image">""", inlineImage).apply {
            body!!.type = Utils.TEXT_PLAIN
            body!!.subBodies.add(SubBody().apply { bodyValue = """<img src="cid:plain-image">""" })
        }

        assertEquals(listOf(inlineImage), message.listedAttachments)
    }

    private fun inlineAttachment(contentId: String) = Attachment().apply { markAsInline(contentId) }

    private fun htmlMessage(html: String, vararg inlineAttachments: Attachment) = Message().apply {
        body = Body().apply {
            value = html
            type = Utils.TEXT_HTML
        }
        attachments.addAll(inlineAttachments)
    }
}
