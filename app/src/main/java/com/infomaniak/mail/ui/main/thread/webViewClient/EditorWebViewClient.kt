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
package com.infomaniak.mail.ui.main.thread.webViewClient

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import com.infomaniak.mail.data.models.Attachment
import com.infomaniak.mail.utils.extensions.safeStartActivity
import java.io.ByteArrayInputStream

class EditorWebViewClient(
    private val context: Context,
    cidDictionary: Map<String, Attachment>,
    shouldLoadDistantResources: Boolean,
    private val onPageFinished: () -> Unit,
) : MessageWebViewClient(
    context,
    cidDictionary,
    shouldLoadDistantResources,
) {
    private val blockedResource by lazy {
        WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
    }

    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
        val uri = request.url
        val scheme = uri.scheme?.lowercase()

        if (!request.isForMainFrame && isTrustedSubresource(uri)) return false

        if (request.isForMainFrame && scheme in EXTERNAL_LINK_SCHEMES) {
            context.safeStartActivity(Intent(Intent.ACTION_VIEW, uri))
        }

        return true
    }

    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
        val uri = request.url
        if (request.isForMainFrame) {
            // Chromium gives loadDataWithBaseURL an empty data: header; RichHtmlEditor supplies the template separately.
            return if (uri.isEmptyHtmlDataDocument()) null else blockedResource
        }

        return when {
            // WebView normally bypasses this callback for file:///android_asset and android_res.
            uri.toString() in TEMPLATE_RESOURCE_URLS -> null
            isCurrentCidImage(uri) -> super.shouldInterceptRequest(view, request)
            isDataImage(uri) && request.hasImageAcceptHeader() -> super.shouldInterceptRequest(view, request)
            isRemoteImage(request) -> super.shouldInterceptRequest(view, request)
            else -> blockedResource
        }
    }

    override fun onPageFinished(webView: WebView, url: String?) {
        // RichHtmlEditor 1.1.0 starts its about:blank template load before this client is installed.
        if (url == EDITOR_BLANK_URL) onPageFinished()
    }

    private fun isTrustedSubresource(uri: Uri): Boolean {
        return uri.toString() in TEMPLATE_RESOURCE_URLS || isCurrentCidImage(uri)
    }

    private fun isCurrentCidImage(uri: Uri): Boolean {
        if (!uri.scheme.equals(MessageWebViewClient.CID_SCHEME, ignoreCase = true)) return false

        val attachment = cidDictionary[uri.schemeSpecificPart] ?: return false

        return attachment.mimeType?.startsWith("image/", ignoreCase = true) == true
    }

    private fun isDataImage(uri: Uri): Boolean {
        if (!uri.scheme.equals(MessageWebViewClient.DATA_SCHEME, ignoreCase = true)) return false

        val mimeType = uri.toString().substringAfter(':').substringBefore(',').substringBefore(';')
        return mimeType.startsWith("image/", ignoreCase = true)
    }

    private fun Uri.isEmptyHtmlDataDocument(): Boolean {
        val value = toString()
        return value.startsWith("data:text/html", ignoreCase = true) && value.substringAfter(',').isEmpty()
    }

    private fun isRemoteImage(request: WebResourceRequest): Boolean {
        // WebResourceRequest has no resource-type API; require an image Accept header for remote loads.
        val scheme = request.url.scheme
        return (scheme.equals("http", ignoreCase = true) || scheme.equals("https", ignoreCase = true)) &&
            request.hasImageAcceptHeader()
    }

    private fun WebResourceRequest.hasImageAcceptHeader(): Boolean {
        val accept = requestHeaders.orEmpty().entries.firstOrNull { it.key.equals("Accept", ignoreCase = true) }?.value
            ?: return false
        return accept.split(',').any { value ->
            val mimeType = value.trim().substringBefore(';').trim()
            mimeType.equals("image/*", ignoreCase = true) || mimeType.startsWith("image/", ignoreCase = true)
        }
    }

    private companion object {
        const val EDITOR_BLANK_URL = "about:blank"
        val TEMPLATE_RESOURCE_URLS = setOf(
            "file:///android_asset/link_detection.js",
            "file:///android_asset/manage_links.js",
            "file:///android_asset/define_listeners.js",
            "file:///android_asset/focus_request.js",
        )
        val EXTERNAL_LINK_SCHEMES = setOf("http", "https")
    }
}
