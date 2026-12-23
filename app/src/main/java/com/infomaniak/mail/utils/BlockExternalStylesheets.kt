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

import com.infomaniak.lib.richhtmleditor.RichHtmlEditorWebView
import org.jsoup.nodes.Document

/**
 * Blocks every stylesheet the document would load from a URL, even one `@import`ed inside a `<style>`, so only the styles
 * written inside the document apply. Otherwise, an email's imported stylesheet escapes `fix_email_style.js` because a
 * remote stylesheet's rules are cross-origin and can't be edited.
 */
private const val BLOCK_EXTERNAL_STYLESHEETS_POLICY = "style-src 'unsafe-inline'"

// Puts the policy first in the head because a meta CSP only applies to what the document loads after it.
fun Document.blockExternalStylesheets() {
    head().prependElement("meta")
        .attr("http-equiv", "Content-Security-Policy")
        .attr("content", BLOCK_EXTERNAL_STYLESHEETS_POLICY)
}

fun RichHtmlEditorWebView.blockExternalStylesheets() = setContentSecurityPolicy(BLOCK_EXTERNAL_STYLESHEETS_POLICY)
