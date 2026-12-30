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

    @Volatile
    private var isEditorTemplateLoaded = false

    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
        val uri = request.url
        if (request.isForMainFrame && uri.scheme?.lowercase() in ALLOWED_NAVIGATION_SCHEMES) {
            context.safeStartActivity(Intent(Intent.ACTION_VIEW, uri))
        }

        // The editor document must never be replaced, and its frames must never navigate.
        return true
    }

    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
        // POST navigations and redirects skip shouldOverrideUrlLoading. Once the template is loaded, no main-frame load is legitimate.
        // A 204 response aborts the navigation and keeps the current document, unlike an empty 200 response.
        if (request.isForMainFrame && isEditorTemplateLoaded) return noContentResponse()

        return super.shouldInterceptRequest(view, request)
    }

    override fun onPageFinished(webView: WebView, url: String?) {
        // RichHtmlEditorWebView loads its template with an empty base URL, which WebView reports as about:blank.
        if (isEditorTemplateLoaded || url != EDITOR_TEMPLATE_URL) return
        isEditorTemplateLoaded = true
        onPageFinished()
    }

    private fun noContentResponse() = WebResourceResponse(
        "text/plain",
        "utf-8",
        204,
        "No Content",
        emptyMap(),
        ByteArrayInputStream(ByteArray(0)),
    )

    private companion object {
        const val EDITOR_TEMPLATE_URL = "about:blank"
    }
}
