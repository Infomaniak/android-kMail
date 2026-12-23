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
package com.infomaniak.mail.utils

import android.content.Context
import com.infomaniak.mail.data.models.draft.Draft
import com.infomaniak.mail.data.models.message.Body
import com.infomaniak.mail.data.models.message.Message
import com.infomaniak.mail.data.models.message.SplitBody
import com.infomaniak.mail.data.models.message.SubBody
import com.infomaniak.mail.ui.newMessage.BodyContentPayload
import com.infomaniak.mail.ui.newMessage.BodyContentType
import com.infomaniak.mail.utils.JsoupParserUtil.jsoupParseWithLog
import com.infomaniak.mail.utils.JsoupParserUtil.measureAndLogMemoryUsage
import com.infomaniak.mail.utils.PrintHeaderUtils.createPrintHeader
import com.infomaniak.mail.utils.extensions.htmlToText
import io.sentry.Sentry
import io.sentry.SentryLevel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ensureActive
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

object MessageBodyUtils {

    const val INFOMANIAK_SIGNATURE_HTML_CLASS_NAME = "editorUserSignature"
    const val INFOMANIAK_REPLY_QUOTE_HTML_CLASS_NAME = "ik_mail_quote"
    const val INFOMANIAK_FORWARD_QUOTE_HTML_CLASS_NAME = "forwardContentMessage"
    // This ID is used for finding the signature to replace it. REMOVE before sending the email.
    const val EDITOR_LOCAL_SIGNATURE_ID = "ikEditorLocalSignature"
    // This class marks where to insert an email template in the editor. REMOVE before saving/sending the draft.
    const val TEMPLATE_PLACEHOLDER_HTML_CLASS_NAME = "ik-template-placeholder"

    private const val QUOTE_DETECTION_TIMEOUT = 1_500L

    // Arbitrary maximum length that a Message's body can reach without provoking
    // a crash when opened in a Thread with other equally long Messages.
    private const val MESSAGE_LENGTH_LIMIT = 104_448

    private val quoteDescriptors = arrayOf(
        "blockquote[type=cite]", // macOS and iOS mail client
        // The reply and forward #divRplyFwdMsg div only contains the header, the previous message body is written right next to
        // this div and can't be detected
        // "#divRplyFwdMsg", // Microsoft Outlook
        "#isForwardContent",
        "#isReplyContent",
        "#mailcontent:not(table)",
        "#origbody",
        "#oriMsgHtmlSeperator",
        "#reply139content",
        anyCssClassContaining("gmail_extra"), // Gmail
        anyCssClassContaining("gmail_quote"), // Gmail
        anyCssClassContaining(INFOMANIAK_REPLY_QUOTE_HTML_CLASS_NAME), // That's us :3
        anyCssClassContaining("moz-cite-prefix"), // Mozilla Thunderbird
        anyCssClassContaining("protonmail_quote"), // Proton Mail
        anyCssClassContaining("yahoo_quoted"), // Yahoo! Mail
        anyCssClassContaining("zmail_extra"), // Zoho Mail
        "[name=\"quote\"]", // GMX
    )

    //region Split
    suspend fun splitContentAndQuote(body: Body): SplitBody {

        val bodyContent = body.value
        if (body.type == Utils.TEXT_PLAIN) return SplitBody(bodyContent)

        return Utils.executeWithTimeoutOrDefault(
            timeout = QUOTE_DETECTION_TIMEOUT,
            defaultValue = SplitBody(bodyContent),
            block = {
                // Do not nest jsoupParseWithLog and measureAndLogMemoryUsage so logs are independent from one another
                val htmlDocument = jsoupParseWithLog(bodyContent)

                if (htmlDocument.text().length > MESSAGE_LENGTH_LIMIT) {
                    val content = bodyContent.substring(0, MESSAGE_LENGTH_LIMIT)
                    return@executeWithTimeoutOrDefault SplitBody(content)
                }

                val (content, quotes) = measureAndLogMemoryUsage(
                    tag = "Split signature and quote memory usage",
                    actionName = "splitting",
                ) { splitContentAndQuotes(htmlDocument = htmlDocument) }

                if (quotes.isEmpty() || quotes.all { it.isBlank() }) SplitBody(bodyContent) else SplitBody(content, bodyContent)
            },
            onTimeout = {
                // Timeout depends on the complexity of the processed html. A small mail has low chances of being complex.
                // A big mail could be simple or could be complex. A big mail doesn't imply that the mail will always be complex
                // but it can help.
                Sentry.captureMessage("Timeout reached while displaying a Message's body", SentryLevel.WARNING) { scope ->
                    scope.setExtra("body size", "${bodyContent.toByteArray().size} bytes")
                }
            },
        )
    }

    // TODO: When the API handles blank characters, remove ifBlank
    suspend fun Body.asPlainText(): String? = when (type) {
        Utils.TEXT_HTML -> {
            val splitBodyContent = splitContentAndQuote(this).content
            val fullBody = mergeSplitBodyAndSubBodies(splitBodyContent, subBodies)
            fullBody.htmlToText()
        }
        else -> value
    }.ifBlank { null }

    private fun CoroutineScope.splitContentAndQuotes(htmlDocument: Document): Pair<String, MutableList<String>> {
        val quotes = mutableListOf<String>()

        for (quoteDescriptor in quoteDescriptors) {
            ensureActive()

            htmlDocument.select(quoteDescriptor).forEach { foundQuote ->
                quotes.add(foundQuote.outerHtml())
                foundQuote.remove()
            }
        }

        return htmlDocument.outerHtml() to quotes
    }

    fun String.isHtmlBlank(): Boolean {
        return htmlToText().isBlank()
    }

    private fun splitSignatureAndQuoteFromHtml(body: String): BodyData {
        val doc = jsoupParseWithLog(body)
        return splitSignatureAndQuoteFromHtml(doc)
    }

    /**
     * This only takes into account infomaniak's quotes and signatures.
     */
    fun splitSignatureAndQuoteFromHtml(document: Document): BodyData {

        fun Document.split(divClassName: String, defaultValue: Element): Pair<Element, Element?> {
            // We need to use select and not getElementByClass because getElementByClass adds a \n after every <br>.
            // The function remove() also adds \n after each <br> of it.
            // So we need to use select, save the second part of the split first, and then do remove, to save the correct value
            // for the snapshot to compare.
            //
            // The first element of the pair needs to be "document" because if there are style tags inside the body of the editor
            // JSoup will add them to the head tag automatically. So we always need to send the whole doc.html() to not lose any
            // style. Style can end up inside the <body> of the editor when loading a draft.body that contains a whole
            // <html><head><style>...</style></head><body>...</body></html>.
            return select(".$divClassName").firstOrNull()?.let {
                val second = if (it.html().isBlank()) null else it
                it.remove()
                document to second
            } ?: (defaultValue to null)
        }

        document.outputSettings().prettyPrint(false)

        val (bodyWithQuote, signature) = document.split(INFOMANIAK_SIGNATURE_HTML_CLASS_NAME, document)

        val rootQuoteClassName = document.getRootQuoteClassNameOrNull()
        val (body, quote) = if (rootQuoteClassName == null) {
            bodyWithQuote to null
        } else {
            document.split(rootQuoteClassName, bodyWithQuote)
        }

        return BodyData(BodyContentPayload(body.html(), BodyContentType.HTML_UNSANITIZED), signature, quote)
    }

    fun splitSignatureAndQuoteFromBody(draft: Draft): BodyData {
        val remoteBody = draft.body
        if (remoteBody.isEmpty()) return BodyData(BodyContentPayload.emptyBody(), null, null)

        val (body, signature, quote) = when (draft.mimeType) {
            Utils.TEXT_PLAIN -> BodyData(
                body = BodyContentPayload(remoteBody, BodyContentType.TEXT_PLAIN_WITHOUT_HTML),
                signature = null,
                quote = null
            )
            Utils.TEXT_HTML -> splitSignatureAndQuoteFromHtml(remoteBody)
            else -> error("Cannot load an email which is not of type text/plain or text/html")
        }

        return BodyData(body, signature, quote)
    }

    private fun Document.getRootQuoteClassNameOrNull(): String? {
        val rootQuote = selectFirst(".${INFOMANIAK_REPLY_QUOTE_HTML_CLASS_NAME}, .${INFOMANIAK_FORWARD_QUOTE_HTML_CLASS_NAME}")
        return when {
            rootQuote == null -> null
            rootQuote.hasClass(INFOMANIAK_REPLY_QUOTE_HTML_CLASS_NAME) -> INFOMANIAK_REPLY_QUOTE_HTML_CLASS_NAME
            else -> INFOMANIAK_FORWARD_QUOTE_HTML_CLASS_NAME
        }
    }
    //endregion

    fun mergeSplitBodyAndSubBodies(body: String, subBodies: List<SubBody>): String {
        return body + formatSubBodiesContent(subBodies)
    }

    private fun formatSubBodiesContent(subBodies: List<SubBody>): String {
        var subBodiesContent = ""

        subBodies.forEach { subBody ->
            subBody.bodyValue?.let {
                if (subBodiesContent.isNotEmpty()) subBodiesContent += "<br/>"
                subBodiesContent += "<blockquote>${it}</blockquote>"
            }
        }

        return subBodiesContent
    }

    fun addPrintHeader(context: Context, message: Message, htmlDocument: Document) {
        htmlDocument.body().apply {
            attr("style", "margin: 40px")
            insertChildren(0, createPrintHeader(context, message))
        }
    }

    //region Utils
    /**
     * Some Email clients rename CSS classes to prefix them.
     * We match all the CSS classes that contain the quote, in case this one has been renamed.
     * @return a new CSS query
     */
    private fun anyCssClassContaining(cssClass: String) = "[class*=$cssClass]"
    //endregion

    data class BodyData(val body: BodyContentPayload, val signature: Element?, val quote: Element?)
}
