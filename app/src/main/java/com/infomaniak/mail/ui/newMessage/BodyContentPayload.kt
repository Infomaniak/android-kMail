/*
 * Infomaniak Mail - Android
 * Copyright (C) 2024-2026 Infomaniak Network SA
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

import com.infomaniak.mail.ui.newMessage.EditorContentManager.Companion.toSanitizedHtml

/**
 * @param content The string representation of the body in either html or plain text format.
 * @param type The type of representation of [content]. Each type will lead to different processing of the content.
 */
data class BodyContentPayload(val content: String, val type: BodyContentType) {

    companion object {
        // Add some empty lines in the body, so the body focuses on these lines and not in the signature
        fun emptyBody() = BodyContentPayload(content = "<div><br></div><div><br></div>", type = BodyContentType.HTML_SANITIZED)

        fun externalText(content: String) = BodyContentPayload(content, BodyContentType.TEXT_PLAIN_WITHOUT_HTML)

        fun bodyOf(body: BodyContentPayload) = BodyContentPayload(
            content = "<div>${body.toSanitizedHtml()}</div><div><br></div>",
            type = BodyContentType.HTML_SANITIZED
        )
    }
}

enum class BodyContentType {
    HTML_SANITIZED,
    HTML_UNSANITIZED,
    TEXT_PLAIN_WITH_HTML,
    TEXT_PLAIN_WITHOUT_HTML,
}
