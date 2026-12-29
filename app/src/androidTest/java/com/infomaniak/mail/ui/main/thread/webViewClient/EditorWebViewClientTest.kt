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
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.infomaniak.lib.richhtmleditor.RichHtmlEditorWebView
import com.infomaniak.mail.data.api.ApiRepository
import com.infomaniak.mail.data.models.Attachment
import com.infomaniak.mail.utils.AccountUtils
import com.infomaniak.mail.utils.LocalStorageUtils
import com.infomaniak.mail.utils.extensions.initEditorWebviewClient
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.slot
import io.mockk.unmockkObject
import io.mockk.verify
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EditorWebViewClientTest {

    private val context = mockk<Context>()
    private val webView = mockk<WebView>()

    @get:Rule
    val cache = TemporaryFolder()

    @get:Rule
    val uploads = TemporaryFolder()

    @Before
    fun setUp() {
        mockkObject(AccountUtils, ApiRepository, LocalStorageUtils)
        every { AccountUtils.currentUserId } returns 1
        every { AccountUtils.currentMailboxId } returns 1
        coEvery { LocalStorageUtils.getAttachmentsCacheDir(context, any(), any(), any()) } returns cache.root
    }

    @After
    fun tearDown() {
        unmockkObject(AccountUtils, ApiRepository, LocalStorageUtils)
    }

    @Test
    fun addedInlineImagesAreResolvedWithoutReplacingTheClient() {
        val existing = cachedAttachment("existing@infomaniak.com", "existing.png")
        val added = localAttachment("added@infomaniak.com", "added.png")
        var pageFinishedCount = 0
        val client = EditorWebViewClient(context, mapOf(existing.contentId!! to existing), false) { pageFinishedCount++ }

        client.updateAttachments(listOf(existing, added))

        assertEquals("existing.png", readCid(client, existing.contentId!!))
        assertEquals("added.png", readCid(client, added.contentId!!))
        assertFalse(
            client.shouldOverrideUrlLoading(
                webView,
                navigationRequest(Uri.parse("cid:${added.contentId}"), mainFrame = false),
            )
        )
        client.onPageFinished(webView, "about:blank")
        assertEquals(1, pageFinishedCount)
    }

    @Test
    fun pageFinishedNotifiesOnlyTheEditorThatInstalledTheClient() {
        val editor = mockk<RichHtmlEditorWebView>(relaxed = true) {
            every { context } returns this@EditorWebViewClientTest.context
        }
        val replacement = mockk<RichHtmlEditorWebView>(relaxed = true) {
            every { context } returns this@EditorWebViewClientTest.context
        }
        val client = editor.initEditorWebviewClient(emptyList(), false)
        replacement.initEditorWebviewClient(emptyList(), false)

        client.updateAttachments(emptyList())
        client.onPageFinished(editor, "about:blank")

        verify(exactly = 1) { editor.notifyPageHasLoaded() }
        verify(exactly = 0) { replacement.notifyPageHasLoaded() }
    }

    @Test
    fun `foreign page finished does not initialize the editor`() {
        var pageFinishedCount = 0
        val client = EditorWebViewClient(context, emptyMap(), false) { pageFinishedCount++ }

        client.onPageFinished(webView, "https://attacker.example/")
        client.onPageFinished(webView, "data:text/html,attacker")

        assertEquals(0, pageFinishedCount)
    }

    @Test
    fun remoteDraftInlineImageIsDownloadedAndCached() {
        unmockkObject(LocalStorageUtils)
        every { context.cacheDir } returns cache.root
        val content = "remote inline image"
        val attachment = Attachment().apply {
            uuid = "attachment-uuid"
            resource = "/api/mail/mailbox-uuid/draft/draft-uuid/attachment/$uuid"
            contentId = "remote@infomaniak.com"
            name = "remote.png"
            mimeType = "image/png"
            size = content.length.toLong()
        }
        val resource = checkNotNull(attachment.resource)
        coEvery { ApiRepository.downloadAttachment(resource, null) } answers {
            Response.Builder()
                .request(Request.Builder().url("https://example.com/").build())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(content.toResponseBody())
                .build()
        }
        val client = EditorWebViewClient(context, mapOf(attachment.contentId!! to attachment), false) {}

        assertEquals(content, readCid(client, attachment.contentId!!))
        assertEquals(content, cache.root.resolve("attachments_cache/1/1/remote/${attachment.uuid}/${attachment.name}").readText())
        assertEquals(content, readCid(client, attachment.contentId!!))
        coVerify(exactly = 1) { ApiRepository.downloadAttachment(resource, null) }
    }

    @Test
    fun removedInlineImagesAreNoLongerResolved() {
        val attachment = cachedAttachment("removed@infomaniak.com", "removed.png")
        val client = EditorWebViewClient(context, mapOf(attachment.contentId!! to attachment), false) {}

        client.updateAttachments(emptyList())

        assertEquals("", readCid(client, attachment.contentId!!))
        assertTrue(
            client.shouldOverrideUrlLoading(
                webView,
                navigationRequest(Uri.parse("cid:${attachment.contentId}"), mainFrame = false),
            )
        )
    }

    @Test
    fun `foreign main frame document is opened externally`() {
        val uri = Uri.parse("https://attacker.example/")
        val startedIntent = slot<Intent>()
        every { context.startActivity(capture(startedIntent)) } just Runs
        val client = EditorWebViewClient(context, emptyMap(), false) {}

        val shouldOverride = client.shouldOverrideUrlLoading(webView, navigationRequest(uri, mainFrame = true))

        assertTrue(shouldOverride)
        assertEquals(Intent.ACTION_VIEW, startedIntent.captured.action)
        assertEquals(uri, startedIntent.captured.data)
    }

    @Test
    fun `intent scheme main frame document is blocked without launching an intent`() {
        val uri = Uri.parse("intent:https://attacker.example/#Intent;scheme=https;end")
        val client = EditorWebViewClient(context, emptyMap(), false) {}

        val shouldOverride = client.shouldOverrideUrlLoading(webView, navigationRequest(uri, mainFrame = true))

        assertTrue(shouldOverride)
        verify(exactly = 0) { context.startActivity(any()) }
    }

    @Test
    fun `template scripts and current CID images are allowed`() {
        val attachment = cachedAttachment("inline-image", "inline.png")
        val client = EditorWebViewClient(
            context,
            mapOf(attachment.contentId!! to attachment),
            false,
        ) {}
        val templateScripts = listOf(
            "link_detection.js",
            "manage_links.js",
            "define_listeners.js",
            "focus_request.js",
        )

        templateScripts.forEach { script ->
            val request = navigationRequest(Uri.parse("file:///android_asset/$script"), mainFrame = false)
            assertFalse(client.shouldOverrideUrlLoading(webView, request))
        }
        assertFalse(
            client.shouldOverrideUrlLoading(
                webView,
                navigationRequest(Uri.parse("cid:${attachment.contentId}"), mainFrame = false),
            )
        )
    }

    @Test
    fun `blank main frame and untrusted subframe documents are blocked`() {
        val client = EditorWebViewClient(context, emptyMap(), false) {}
        val blockedUrls = listOf(
            "about:blank" to true,
            "file:///android_asset/link_detection.js" to true,
            "file:///android_asset/editor_template.html" to false,
            "content://attacker/document" to false,
            "data:text/html,attacker" to false,
            "cid:unknown" to false,
        )

        blockedUrls.forEach { (url, mainFrame) ->
            val request = navigationRequest(Uri.parse(url), mainFrame)
            assertTrue(client.shouldOverrideUrlLoading(webView, request))
        }
        verify(exactly = 0) { context.startActivity(any()) }
    }

    @Test
    fun `resource policy blocks foreign documents and non-image resources`() {
        val textAttachment = cachedAttachment("text-attachment", "text.txt").apply { mimeType = "text/plain" }
        val client = EditorWebViewClient(
            context,
            mapOf(textAttachment.contentId!! to textAttachment),
            shouldLoadDistantResources = true,
        ) {}

        assertEquals(
            "",
            readResource(client, resourceRequest(Uri.parse("cid:${textAttachment.contentId}"), accept = "image/*")),
        )
        assertEquals(
            "",
            readResource(client, resourceRequest(Uri.parse("https://attacker.example/payload.js"), accept = "*/*")),
        )
        assertEquals(
            "",
            readResource(client, resourceRequest(Uri.parse("https://attacker.example/style.css"), accept = "text/css")),
        )
        assertEquals(
            "",
            readResource(client, resourceRequest(Uri.parse("data:text/html,attacker"), accept = "text/html")),
        )
        assertEquals(
            "",
            readResource(
                client,
                resourceRequest(Uri.parse("https://attacker.example/"), mainFrame = true, accept = "text/html"),
            ),
        )
        assertEquals(
            "",
            readResource(
                client,
                resourceRequest(Uri.parse("data:text/html,attacker"), mainFrame = true, accept = "text/html"),
            ),
        )
        assertNull(
            readResource(
                client,
                resourceRequest(Uri.parse("data:text/html;charset=utf-8;base64,"), mainFrame = true),
            )
        )
    }

    @Test
    fun `resource policy allows template scripts and legitimate images`() {
        val attachment = cachedAttachment("inline-image", "inline.png")
        val client = EditorWebViewClient(
            context,
            mapOf(attachment.contentId!! to attachment),
            shouldLoadDistantResources = true,
        ) {}
        val templateScripts = listOf(
            "link_detection.js",
            "manage_links.js",
            "define_listeners.js",
            "focus_request.js",
        )

        templateScripts.forEach { script ->
            assertNull(readResource(client, resourceRequest(Uri.parse("file:///android_asset/$script"))))
        }
        assertEquals(
            "inline.png",
            readResource(client, resourceRequest(Uri.parse("cid:${attachment.contentId}"), accept = "image/*")),
        )
        assertNull(
            readResource(
                client,
                resourceRequest(Uri.parse("data:image/png;base64,AA=="), accept = "image/*"),
            )
        )
        assertNull(
            readResource(
                client,
                resourceRequest(
                    Uri.parse("https://example.com/image.png"),
                    accept = "image/avif,image/*;q=0.8",
                ),
            )
        )
    }

    @Test
    fun `remote images still obey the distant resource setting`() {
        val uri = Uri.parse("https://example.com/image.png")
        val request = resourceRequest(uri, accept = "image/*")
        val blockedClient = EditorWebViewClient(context, emptyMap(), shouldLoadDistantResources = false) {}
        val allowedClient = EditorWebViewClient(context, emptyMap(), shouldLoadDistantResources = true) {}

        assertEquals("", readResource(blockedClient, request))
        assertNull(readResource(allowedClient, request))
    }

    private fun navigationRequest(uri: Uri, mainFrame: Boolean) = mockk<WebResourceRequest> {
        every { url } returns uri
        every { isForMainFrame } returns mainFrame
    }

    private fun resourceRequest(uri: Uri, mainFrame: Boolean = false, accept: String? = null) = mockk<WebResourceRequest> {
        every { url } returns uri
        every { isForMainFrame } returns mainFrame
        every { requestHeaders } returns accept?.let { mapOf("Accept" to it) }.orEmpty()
    }

    private fun readResource(client: EditorWebViewClient, request: WebResourceRequest): String? {
        val response = client.shouldInterceptRequest(webView, request) ?: return null
        return response.data?.bufferedReader()?.use { it.readText() }
    }

    private fun cachedAttachment(cid: String, fileName: String): Attachment {
        cache.newFile(fileName).writeText(fileName)
        return Attachment().apply {
            contentId = cid
            name = fileName
            mimeType = "image/png"
            size = fileName.length.toLong()
        }
    }

    private fun localAttachment(cid: String, fileName: String): Attachment {
        val localFile = uploads.newFile(fileName).apply { writeText(fileName) }
        return Attachment().apply {
            contentId = cid
            name = fileName
            mimeType = "image/png"
            size = fileName.length.toLong()
            uploadLocalUri = Uri.fromFile(localFile).toString()
        }
    }

    private fun readCid(client: EditorWebViewClient, cid: String): String {
        val request = resourceRequest(Uri.parse("cid:$cid"))
        return checkNotNull(client.shouldInterceptRequest(webView, request)).data.bufferedReader().use { it.readText() }
    }
}
