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
        assertTrue(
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
    fun foreignPageFinishedAfterTemplateDoesNotInitializeEditor() {
        var pageFinishedCount = 0
        val client = EditorWebViewClient(context, emptyMap(), false) { pageFinishedCount++ }

        client.onPageFinished(webView, "data:text/html,<html>template</html>")
        client.onPageFinished(webView, "https://attacker.example/")
        client.onPageFinished(webView, "data:text/html,attacker")

        assertEquals(1, pageFinishedCount)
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
    fun foreignMainFrameDocumentIsOpenedExternally() {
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
    fun intentSchemeMainFrameDocumentIsBlockedWithoutLaunchingAnIntent() {
        val uri = Uri.parse("intent:https://attacker.example/#Intent;scheme=https;end")
        val client = EditorWebViewClient(context, emptyMap(), false) {}

        val shouldOverride = client.shouldOverrideUrlLoading(webView, navigationRequest(uri, mainFrame = true))

        assertTrue(shouldOverride)
        verify(exactly = 0) { context.startActivity(any()) }
    }

    @Test
    fun templateScriptsAndSafeImageNavigationsAreAllowed() {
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
                resourceRequest(
                    Uri.parse("cid:${attachment.contentId}"),
                    accept = "image/*",
                    destination = "image",
                ),
            )
        )
        assertFalse(
            client.shouldOverrideUrlLoading(
                webView,
                resourceRequest(
                    Uri.parse("https://example.com/image.png"),
                    accept = "image/*",
                    destination = "image",
                ),
            )
        )
        assertTrue(
            client.shouldOverrideUrlLoading(
                webView,
                resourceRequest(
                    Uri.parse("https://attacker.example/iframe"),
                    accept = "image/*",
                    destination = "document",
                ),
            )
        )
        assertTrue(
            client.shouldOverrideUrlLoading(
                webView,
                resourceRequest(
                    Uri.parse("cid:${attachment.contentId}"),
                    accept = "image/*",
                    destination = "document",
                ),
            )
        )
    }

    @Test
    fun blankMainFrameAndUntrustedSubframeDocumentsAreBlocked() {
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
    fun resourcePolicyBlocksForeignDocumentsAndNonImageResources() {
        val textAttachment = cachedAttachment("text-attachment", "text.txt").apply { mimeType = "text/plain" }
        val client = EditorWebViewClient(
            context,
            mapOf(textAttachment.contentId!! to textAttachment),
            shouldLoadDistantResources = true,
        ) {}
        client.onPageFinished(webView, "data:text/html,<html>template</html>")

        assertEquals(
            "",
            readResource(
                client,
                resourceRequest(
                    Uri.parse("cid:${textAttachment.contentId}"),
                    accept = "image/*",
                    destination = "image",
                ),
            ),
        )
        assertEquals(
            "",
            readResource(
                client,
                resourceRequest(
                    Uri.parse("https://attacker.example/payload.js"),
                    accept = "image/*",
                    destination = "script",
                ),
            ),
        )
        assertEquals(
            "",
            readResource(
                client,
                resourceRequest(
                    Uri.parse("https://attacker.example/style.css"),
                    accept = "image/*",
                    destination = "style",
                ),
            ),
        )
        assertEquals(
            "",
            readResource(
                client,
                resourceRequest(
                    Uri.parse("https://attacker.example/iframe"),
                    accept = "image/*",
                    destination = "document",
                ),
            ),
        )
        assertEquals(
            "",
            readResource(
                client,
                resourceRequest(Uri.parse("data:text/html,attacker"), accept = "text/html", destination = "document"),
            ),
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
    }

    @Test
    fun initialTemplateLoadDoesNotDependOnItsUrl() {
        var pageFinishedCount = 0
        val client = EditorWebViewClient(context, emptyMap(), false) { pageFinishedCount++ }
        val templateUrl = Uri.parse("data:text/html;base64,VEVNUExBVEU=")

        assertNull(readResource(client, resourceRequest(templateUrl, mainFrame = true)))
        client.onPageFinished(webView, templateUrl.toString())

        assertEquals(1, pageFinishedCount)
        assertEquals("", readResource(client, resourceRequest(templateUrl, mainFrame = true)))
    }

    @Test
    fun resourcePolicyAllowsTemplateScriptsAndLegitimateImages() {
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
            readResource(
                client,
                resourceRequest(Uri.parse("cid:${attachment.contentId}"), accept = "image/*", destination = "image"),
            ),
        )
        assertNull(
            readResource(
                client,
                resourceRequest(Uri.parse("data:image/png;base64,AA=="), accept = "image/*", destination = "image"),
            )
        )
        assertNull(
            readResource(
                client,
                resourceRequest(
                    Uri.parse("https://example.com/image.png"),
                    accept = "image/avif,image/*;q=0.8",
                    destination = "image",
                ),
            )
        )
    }

    @Test
    fun activeImageFormatsAndMissingRemoteDestinationAreBlocked() {
        val client = EditorWebViewClient(context, emptyMap(), shouldLoadDistantResources = true) {}

        assertEquals(
            "",
            readResource(
                client,
                resourceRequest(
                    Uri.parse("data:image/svg+xml,<svg xmlns=\"http://www.w3.org/2000/svg\"/>"),
                    accept = "image/*",
                    destination = "image",
                ),
            ),
        )
        assertEquals(
            "",
            readResource(
                client,
                resourceRequest(Uri.parse("https://example.com/image.png"), accept = "image/*"),
            ),
        )
    }

    @Test
    fun remoteImagesStillObeyTheDistantResourceSetting() {
        val uri = Uri.parse("https://example.com/image.png")
        val request = resourceRequest(uri, accept = "image/*", destination = "image")
        val client = EditorWebViewClient(context, emptyMap(), shouldLoadDistantResources = false) {}

        assertEquals("", readResource(client, request))
        client.updateDistantResources(true)
        assertNull(readResource(client, request))
    }

    private fun navigationRequest(uri: Uri, mainFrame: Boolean) = mockk<WebResourceRequest> {
        every { url } returns uri
        every { isForMainFrame } returns mainFrame
        every { requestHeaders } returns emptyMap()
    }

    private fun resourceRequest(
        uri: Uri,
        mainFrame: Boolean = false,
        accept: String? = null,
        destination: String? = null,
    ) = mockk<WebResourceRequest> {
        every { url } returns uri
        every { isForMainFrame } returns mainFrame
        every { requestHeaders } returns buildMap {
            accept?.let { put("Accept", it) }
            destination?.let { put("Sec-Fetch-Dest", it) }
        }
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
