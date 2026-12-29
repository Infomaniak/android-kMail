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

    @Volatile
    private var isInitialPageFinished = false

    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
        val uri = request.url
        if (!request.isForMainFrame) {
            val isImageNavigation = request.header("Sec-Fetch-Dest")?.equals("image", ignoreCase = true) == true
            val isTrustedNavigation = uri.toString() in TEMPLATE_RESOURCE_URLS ||
                (isImageNavigation && (isLocalImage(uri) || isRemoteImage(request)))
            return !isTrustedNavigation
        }

        if (uri.scheme?.lowercase() in EXTERNAL_LINK_SCHEMES) {
            context.safeStartActivity(Intent(Intent.ACTION_VIEW, uri))
        }

        return true
    }

    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
        if (request.isForMainFrame) {
            // The first finish is the local template; after it, no main-frame load is legitimate.
            return if (isInitialPageFinished) blockedResource else null
        }

        val uri = request.url
        return when {
            // WebView normally bypasses this callback for file:///android_asset and android_res.
            uri.toString() in TEMPLATE_RESOURCE_URLS -> null
            isLocalImage(uri) && request.allowsLocalImage() -> super.shouldInterceptRequest(view, request)
            isRemoteImage(request) -> super.shouldInterceptRequest(view, request)
            else -> blockedResource
        }
    }

    override fun onPageFinished(webView: WebView, url: String?) {
        // NewMessageFragment installs this client before the template's asynchronous first completion.
        if (isInitialPageFinished) return
        isInitialPageFinished = true
        onPageFinished()
    }

    private fun isCurrentCidImage(uri: Uri): Boolean {
        if (!uri.scheme.equals(MessageWebViewClient.CID_SCHEME, ignoreCase = true)) return false

        val attachment = cidDictionary[uri.schemeSpecificPart] ?: return false

        return attachment.mimeType.isSafeImageMimeType()
    }

    private fun isDataImage(uri: Uri): Boolean {
        if (!uri.scheme.equals(MessageWebViewClient.DATA_SCHEME, ignoreCase = true)) return false

        val mimeType = uri.toString().substringAfter(':').substringBefore(',').substringBefore(';')
        return mimeType.isSafeImageMimeType()
    }

    private fun isLocalImage(uri: Uri): Boolean = isCurrentCidImage(uri) || isDataImage(uri)

    private fun String?.isSafeImageMimeType(): Boolean {
        val mimeType = this ?: return false
        if (!mimeType.startsWith("image/", ignoreCase = true)) return false
        return !mimeType.equals("image/svg", ignoreCase = true) &&
            !mimeType.equals("image/xml", ignoreCase = true) &&
            !mimeType.endsWith("+xml", ignoreCase = true)
    }

    private fun isRemoteImage(request: WebResourceRequest): Boolean {
        val scheme = request.url.scheme
        return (scheme.equals("http", ignoreCase = true) || scheme.equals("https", ignoreCase = true)) &&
            request.header("Sec-Fetch-Dest")?.equals("image", ignoreCase = true) == true &&
            request.hasImageAcceptHeader()
    }

    private fun WebResourceRequest.allowsLocalImage(): Boolean {
        val destination = header("Sec-Fetch-Dest") ?: return true
        return destination.equals("image", ignoreCase = true)
    }

    private fun WebResourceRequest.hasImageAcceptHeader(): Boolean {
        val accept = header("Accept") ?: return false
        return accept.split(',').any { value ->
            val mimeType = value.trim().substringBefore(';').trim()
            mimeType.equals("image/*", ignoreCase = true) || mimeType.startsWith("image/", ignoreCase = true)
        }
    }

    private fun WebResourceRequest.header(name: String): String? {
        return requestHeaders.orEmpty().entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value
    }

    private companion object {
        val TEMPLATE_RESOURCE_URLS = setOf(
            "file:///android_asset/link_detection.js",
            "file:///android_asset/manage_links.js",
            "file:///android_asset/define_listeners.js",
            "file:///android_asset/focus_request.js",
        )
        val EXTERNAL_LINK_SCHEMES = setOf("http", "https")
    }
}
