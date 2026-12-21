/*
 * Infomaniak Mail - Android
 * Copyright (C) 2023-2026 Infomaniak Network SA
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

/**
 * This file comes from https://github.com/thundernest/k-9/tree/main/app/html-cleaner
 */
package com.infomaniak.html.cleaner

import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser
import org.jsoup.select.NodeFilter.FilterResult.CONTINUE
import org.jsoup.select.NodeFilter.FilterResult.REMOVE

class HtmlSanitizer {
    private val headCleaner = HeadCleaner()
    private val bodyCleaner = BodyCleaner()

    fun sanitize(dirtyDocument: Document): Document {
        val htmlOnlyDocument = dirtyDocument.clone()
        // Drop whole foreign subtrees before the allowlist can lift their descendants into HTML.
        htmlOnlyDocument.filter { node, depth ->
            val isForeignElement = depth > 0 && node is Element && node.tag().namespace() != Parser.NamespaceHtml
            if (isForeignElement) REMOVE else CONTINUE
        }

        val cleanedDocument = bodyCleaner.clean(htmlOnlyDocument)
        headCleaner.clean(htmlOnlyDocument, cleanedDocument)

        // Style content is serialized as raw text and must not contain markup that can close it early.
        cleanedDocument.select("style").forEach { style ->
            if (style.childrenSize() > 0 || style.html().contains("</style", ignoreCase = true)) {
                style.remove()
            }
        }

        return cleanedDocument
    }

    companion object {

        @Volatile
        private var INSTANCE: HtmlSanitizer? = null

        fun getInstance(): HtmlSanitizer {
            return INSTANCE ?: synchronized(this) {
                INSTANCE?.let { return it }
                HtmlSanitizer().also { INSTANCE = it }
            }
        }
    }
}
