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
import android.webkit.WebView
import com.infomaniak.core.ui.showToast
import com.infomaniak.core.ui.view.utils.toDp
import com.infomaniak.lib.richhtmleditor.looselyEscapeAsStringLiteralForJs
import com.infomaniak.mail.R
import com.infomaniak.mail.data.models.Attachment
import com.infomaniak.mail.utils.Utils.runCatchingRealm
import com.infomaniak.mail.utils.WebViewVersionUtils
import io.sentry.Sentry
import io.sentry.SentryLevel

class MessageDisplayWebViewClient(
    private val context: Context,
    cidDictionary: Map<String, Attachment>,
    private val messageUid: String,
    shouldLoadDistantResources: Boolean,
    onBlockedResourcesDetected: () -> Unit,
    private val navigateToNewMessageActivity: ((Uri) -> Unit)?,
    private val onPageFinished: (() -> Unit)?,
    private val onPageCommitVisible: ((WebView) -> Unit)?,
) : MessageWebViewClient(
    context,
    cidDictionary,
    shouldLoadDistantResources,
    onBlockedResourcesDetected,
) {
    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
        request.url?.let { uri ->
            val scheme = uri.scheme?.lowercase()

            if (scheme == "mailto") {
                navigateToNewMessageActivity?.invoke(uri)
                return true
            }

            if (scheme in ALLOWED_NAVIGATION_SCHEMES) {
                runCatching {
                    val intent = Intent(Intent.ACTION_VIEW, uri)
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(intent)
                }.onFailure {
                    context.showToast(R.string.startActivityCantHandleAction)
                }
            }
            // Ignore any other scheme: remote content must never be able to fire arbitrary intents (e.g. "intent:")
        }
        return true
    }

    override fun onPageCommitVisible(view: WebView, url: String?) {
        if (view.webViewClient === this) onPageCommitVisible?.invoke(view)
    }

    override fun onPageFinished(webView: WebView, url: String?) {
        if (webView.webViewClient !== this) return

        runCatchingRealm {
            val widthInDp = webView.width.toDp(webView)
            if (widthInDp <= 0) {
                val versionData = WebViewVersionUtils.getWebViewVersionData(context)

                Sentry.captureMessage("Zero width webview detected onPageFinished which prevents message width's normalization") { scope ->
                    scope.level = SentryLevel.WARNING
                    scope.setExtra("width", webView.width.toString())
                    scope.setExtra("measuredWidth", webView.measuredWidth.toString())
                    scope.setExtra("height", webView.height.toString())
                    scope.setExtra("measuredHeight", webView.measuredHeight.toString())
                    scope.setTag(
                        "webview version",
                        "${versionData?.webViewPackageName}: ${versionData?.versionName} - ${versionData?.majorVersion}"
                    )
                    scope.setTag("visibility", webView.visibility.toString())
                    scope.setTag("messageUid", messageUid)
                    scope.setTag("shouldLoadDistantResources", shouldLoadDistantResources.toString())
                }
            }
            val escapedMessageUid = looselyEscapeAsStringLiteralForJs(messageUid)
            webView.loadUrl("javascript:removeAllProperties(); normalizeMessageWidth($widthInDp, $escapedMessageUid)")
            onPageFinished?.invoke()
        }
    }

    private companion object {
        // Mirrors the protocols allowed on `a[href]` by the HTML sanitizer. Anything else (e.g. "intent:") must not
        // be launched from remote content.
        val ALLOWED_NAVIGATION_SCHEMES = setOf("http", "https", "tel", "geo")
    }
}
