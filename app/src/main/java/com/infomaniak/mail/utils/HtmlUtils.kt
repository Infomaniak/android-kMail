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
package com.infomaniak.mail.utils

import com.infomaniak.mail.data.models.Attachment
import com.infomaniak.mail.data.models.message.Body
import com.infomaniak.mail.ui.main.thread.webViewClient.MessageWebViewClient
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.net.URI
import java.net.URISyntaxException

object HtmlUtils {

    const val CID_PROTOCOL = "${MessageWebViewClient.CID_SCHEME}:"
    const val SRC_ATTRIBUTE = "src"
    private const val CID_IMAGE_CSS_QUERY = "img[$SRC_ATTRIBUTE^='$CID_PROTOCOL']"
    private const val STYLE_ATTRIBUTE = "style"
    private val CSS_URL_REGEX = Regex("""url\(\s*['"]?([^'")]+)""", RegexOption.IGNORE_CASE)

    fun <T> Document.processCids(
        attachments: List<Attachment>,
        associateDataToCid: (Attachment) -> T?,
        onCidImageFound: (T, Element) -> Unit,
    ) {
        val attachmentsMap = attachments.associate {
            it.contentId to associateDataToCid(it)
        }

        doOnHtmlImage { imageElement ->
            attachmentsMap[getCid(imageElement)]?.let { associatedData ->
                onCidImageFound(associatedData, imageElement)
            }
        }
    }

    private fun Document.doOnHtmlImage(actionOnImage: (Element) -> Unit) {
        select(CID_IMAGE_CSS_QUERY).forEach { imageElement -> actionOnImage(imageElement) }
    }

    private fun getCid(imageElement: Element) = imageElement.attr(SRC_ATTRIBUTE).removePrefix(CID_PROTOCOL)

    /**
     * Returns the Content-IDs that the displayed body can resolve, using the same semantics as the WebView's CID resolver:
     * case-insensitive `cid:` scheme on an HTML attribute value, with HTML entities and percent-escapes decoded.
     */
    fun Body.getDisplayedCidReferences(): Set<String> {
        // Plain text bodies (including their sub-bodies) are escaped before being displayed, so they can't reference a CID
        if (type == Utils.TEXT_PLAIN) return emptySet()

        val displayedHtml = MessageBodyUtils.mergeSplitBodyAndSubBodies(value, subBodies)
        if (!displayedHtml.contains(CID_PROTOCOL, ignoreCase = true)) return emptySet()

        return buildSet {
            val document = Jsoup.parse(displayedHtml)
            document.allElements.forEach { element ->
                element.attributes().forEach { attribute ->
                    attribute.value.toCidOrNull()?.let(::add)
                    if (attribute.key.equals(STYLE_ATTRIBUTE, ignoreCase = true)) addCssCids(attribute.value)
                }
            }
            document.select(STYLE_ATTRIBUTE).forEach { addCssCids(it.data()) }
        }
    }

    private fun MutableSet<String>.addCssCids(css: String) {
        CSS_URL_REGEX.findAll(css).forEach { match -> match.groupValues[1].toCidOrNull()?.let(::add) }
    }

    private fun String.toCidOrNull(): String? {
        val url = trim()
        if (!url.startsWith(CID_PROTOCOL, ignoreCase = true)) return null

        val cid = try {
            URI(url).schemeSpecificPart
        } catch (_: URISyntaxException) {
            url.substring(CID_PROTOCOL.length)
        }

        return cid?.takeIf(String::isNotBlank)
    }
}
