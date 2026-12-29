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
import android.webkit.WebView
import com.infomaniak.mail.data.models.Attachment
import com.infomaniak.mail.utils.extensions.safeStartActivity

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
    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
        val uri = request.url
        val scheme = uri.scheme?.lowercase()

        if (uri.toString() == EDITOR_BLANK_URL) return false
        if (!request.isForMainFrame && scheme in LOCAL_RESOURCE_SCHEMES) return false

        if (request.isForMainFrame && scheme in EXTERNAL_LINK_SCHEMES) {
            context.safeStartActivity(Intent(Intent.ACTION_VIEW, uri))
        }

        return true
    }

    override fun onPageFinished(webView: WebView, url: String?) {
        onPageFinished()
    }

    private companion object {
        const val EDITOR_BLANK_URL = "about:blank"
        val LOCAL_RESOURCE_SCHEMES = setOf("cid", "content", "data", "file")
        val EXTERNAL_LINK_SCHEMES = setOf("http", "https")
    }
}
