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
import androidx.test.platform.app.InstrumentationRegistry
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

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
    }

    @Test
    fun onlyTheEditorTemplateInitializesTheEditor() {
        var pageFinishedCount = 0
        val client = EditorWebViewClient(context, emptyMap(), false) { pageFinishedCount++ }

        client.onPageFinished(webView, "https://attacker.example/")
        assertEquals(0, pageFinishedCount)

        client.onPageFinished(webView, "about:blank")
        client.onPageFinished(webView, "about:blank")
        assertEquals(1, pageFinishedCount)
    }

    @Test
    fun mainFrameLinkIsOpenedExternallyInsteadOfReplacingTheEditor() {
        val uri = Uri.parse("https://attacker.example/")
        val startedIntent = slot<Intent>()
        every { context.startActivity(capture(startedIntent)) } just Runs
        val client = EditorWebViewClient(context, emptyMap(), false) {}

        assertTrue(client.shouldOverrideUrlLoading(webView, request(uri, mainFrame = true)))
        assertEquals(Intent.ACTION_VIEW, startedIntent.captured.action)
        assertEquals(uri, startedIntent.captured.data)
    }

    @Test
    fun disallowedSchemesAndSubframeNavigationsAreBlockedWithoutLaunchingAnything() {
        val client = EditorWebViewClient(context, emptyMap(), false) {}

        assertTrue(
            client.shouldOverrideUrlLoading(
                webView,
                request(Uri.parse("intent:https://attacker.example/#Intent;scheme=https;end"), mainFrame = true),
            )
        )
        assertTrue(client.shouldOverrideUrlLoading(webView, request(Uri.parse("https://attacker.example/"), mainFrame = false)))
        verify(exactly = 0) { context.startActivity(any()) }
    }

    @Test
    fun mainFrameLoadsAreBlockedOnceTheEditorTemplateIsLoaded() {
        val client = EditorWebViewClient(context, emptyMap(), shouldLoadDistantResources = true) {}
        val foreignPage = request(Uri.parse("https://attacker.example/"), mainFrame = true)

        assertNull(client.shouldInterceptRequest(webView, foreignPage))
        client.onPageFinished(webView, "about:blank")

        assertEquals("", readResource(client, foreignPage))
    }

    @Test
    fun remoteImagesFollowTheDistantResourcesSetting() {
        val image = request(Uri.parse("https://example.com/image.png"), mainFrame = false)

        val blockingClient = EditorWebViewClient(context, emptyMap(), shouldLoadDistantResources = false) {}
        blockingClient.onPageFinished(webView, "about:blank")
        assertEquals("", readResource(blockingClient, image))

        val loadingClient = EditorWebViewClient(context, emptyMap(), shouldLoadDistantResources = true) {}
        loadingClient.onPageFinished(webView, "about:blank")
        assertNull(loadingClient.shouldInterceptRequest(webView, image))
    }

    @Test
    fun postNavigationAfterTemplateLoadKeepsTheEditorDocument() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val appContext = instrumentation.targetContext
        val templateLoaded = CountDownLatch(1)
        lateinit var realWebView: WebView
        instrumentation.runOnMainSync {
            realWebView = WebView(appContext).apply {
                settings.javaScriptEnabled = true
                webViewClient = EditorWebViewClient(appContext, emptyMap(), false) { templateLoaded.countDown() }
                loadDataWithBaseURL(
                    "",
                    "<div id=\"editor\">editor</div><form id=\"form\" method=\"post\" action=\"https://attacker.example/\"></form>",
                    "text/html",
                    "utf-8",
                    null,
                )
            }
        }

        try {
            assertTrue(templateLoaded.await(10, TimeUnit.SECONDS))
            instrumentation.runOnMainSync { realWebView.evaluateJavascript("document.getElementById('form').submit()", null) }
            Thread.sleep(2_000)

            assertEquals("\"about:blank editor\"", evaluate(realWebView, "location.href + ' ' + document.body.innerText"))
        } finally {
            instrumentation.runOnMainSync { realWebView.destroy() }
        }
    }

    private fun evaluate(webView: WebView, script: String): String? {
        val result = AtomicReference<String?>()
        val evaluated = CountDownLatch(1)
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            webView.evaluateJavascript(script) {
                result.set(it)
                evaluated.countDown()
            }
        }
        assertTrue(evaluated.await(5, TimeUnit.SECONDS))
        return result.get()
    }

    private fun request(uri: Uri, mainFrame: Boolean) = mockk<WebResourceRequest> {
        every { url } returns uri
        every { isForMainFrame } returns mainFrame
    }

    private fun readResource(client: EditorWebViewClient, request: WebResourceRequest): String? {
        val response = client.shouldInterceptRequest(webView, request) ?: return null
        return response.data.bufferedReader().use { it.readText() }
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
        return checkNotNull(readResource(client, request(Uri.parse("cid:$cid"), mainFrame = false)))
    }
}
