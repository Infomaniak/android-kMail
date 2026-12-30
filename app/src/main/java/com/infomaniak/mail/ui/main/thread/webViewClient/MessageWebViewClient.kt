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
package com.infomaniak.mail.ui.main.thread.webViewClient

import android.content.Context
import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import com.infomaniak.mail.data.api.ApiRepository
import com.infomaniak.mail.data.models.Attachment
import com.infomaniak.mail.data.models.extensions.getCacheFile
import com.infomaniak.mail.data.models.extensions.getUploadLocalFile
import com.infomaniak.mail.data.models.extensions.isUsableAttachmentFile
import com.infomaniak.mail.utils.LocalStorageUtils
import com.infomaniak.mail.utils.Utils
import com.infomaniak.mail.utils.Utils.runCatchingRealm
import com.infomaniak.mail.utils.extensions.toCidDictionary
import kotlinx.coroutines.runBlocking
import java.io.ByteArrayInputStream

abstract class MessageWebViewClient(
    private val context: Context,
    cidDictionary: Map<String, Attachment>,
    private var _shouldLoadDistantResources: Boolean,
    private val onBlockedResourcesDetected: (() -> Unit)? = null,
) : WebViewClient() {
    @Volatile
    private var cidDictionary = cidDictionary

    val shouldLoadDistantResources get() = _shouldLoadDistantResources

    private val emptyResource by lazy { WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0))) }

    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? = runCatchingRealm {
        val url = request.url

        if (url?.scheme.equals(CID_SCHEME, ignoreCase = true)) {
            val cid = url.schemeSpecificPart
            return cidDictionary[cid]?.let { attachment ->
                val cacheFile = attachment.getUploadLocalFile()?.takeIf { it.isUsableAttachmentFile(attachment.size) }
                    ?: runBlocking { attachment.getCacheFile(context) }
                    ?: return@runCatchingRealm null

                val data = if (cacheFile.isUsableAttachmentFile(attachment.size)) {
                    cacheFile.inputStream()
                } else {
                    val resource = attachment.resource ?: return super.shouldInterceptRequest(view, request)
                    runBlocking {
                        ApiRepository.downloadAttachment(resource).use { response ->
                            if (!response.isSuccessful) return@use null

                            val bytes = response.body.bytes()
                            val saved = LocalStorageUtils.saveAttachmentToCacheDir(bytes.inputStream(), cacheFile, attachment.size)
                            if (saved) bytes.inputStream() else null
                        }
                    }
                }

                WebResourceResponse(attachment.mimeType, Utils.UTF_8, data)
            } ?: emptyResource
        }

        val shouldLoadResource = _shouldLoadDistantResources
                || url?.scheme.equals(DATA_SCHEME, ignoreCase = true)
                || url.isTrustedRemoteResource()

        return if (shouldLoadResource) {
            super.shouldInterceptRequest(view, request)
        } else {
            onBlockedResourcesDetected?.invoke()
            emptyResource
        }
    }.getOrDefault(super.shouldInterceptRequest(view, request))

    fun unblockDistantResources() {
        _shouldLoadDistantResources = true
    }

    fun updateAttachments(attachments: List<Attachment>) {
        cidDictionary = attachments.toCidDictionary()
    }

    companion object {
        val TAG = MessageWebViewClient::class.simpleName

        const val CID_SCHEME = "cid"
        const val DATA_SCHEME = "data"

        // Mirrors the protocols allowed on `a[href]` by the HTML sanitizer. Anything else (e.g. "intent:") must not
        // be launched from remote content.
        val ALLOWED_NAVIGATION_SCHEMES = setOf("http", "https", "tel", "geo")

        fun Uri.isTrustedRemoteResource(): Boolean {
            val normalizedHost = host?.lowercase() ?: return false
            if (scheme.equals("http", ignoreCase = true) && normalizedHost == "infomaniak.statslive.info") return true
            if (!scheme.equals("https", ignoreCase = true)) return false

            return normalizedHost == "static.infomaniak.ch" ||
                    normalizedHost == "storage-master.infomaniak.ch" ||
                    normalizedHost == "infomaniak.com" ||
                    normalizedHost.endsWith(".infomaniak.com") ||
                    normalizedHost == "storage.infomaniak.com" ||
                    normalizedHost.endsWith(".storage.infomaniak.com")
        }
    }
}
