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

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.infomaniak.mail.ui.newMessage.EditorContentManager.Companion.toSanitizedHtml
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EditorContentManagerTest {

    @Test
    fun externalTextBodyIsEscapedInsteadOfInterpretedAsHtml() {
        val body = "<a href=\"https://attacker.example\" style=\"-webkit-user-modify: read-only\">canary</a>"

        val html = BodyContentPayload.externalText(body).toSanitizedHtml()

        assertFalse(html.contains("<a"))
        assertTrue(html.contains("&lt;a"))
        assertTrue(html.contains("canary"))
    }

    @Test
    fun externalTextBodyKeepsLineBreaksAndEscapesEachLine() {
        val html = BodyContentPayload.externalText("first <b>line</b>\nsecond\r\nthird").toSanitizedHtml()

        assertEquals("first &lt;b&gt;line&lt;/b&gt;<br>second<br>third", html)
    }

    @Test
    fun interpretedHtmlBodyBehaviorIsPreservedForAiContent() {
        val body = BodyContentPayload("<strong>AI</strong>", BodyContentType.TEXT_PLAIN_WITH_HTML)

        val html = body.toSanitizedHtml()

        assertTrue(html.contains("<strong>AI</strong>"))
    }
}
