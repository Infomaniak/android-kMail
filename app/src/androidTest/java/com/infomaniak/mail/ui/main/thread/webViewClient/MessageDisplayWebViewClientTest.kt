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

import android.annotation.SuppressLint
import android.webkit.WebView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.infomaniak.mail.utils.HtmlFormatter
import com.infomaniak.mail.utils.HtmlFormatter.Companion.getFixStyleScript
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class MessageDisplayWebViewClientTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    // Security check: received emails must never be able to position content over the rest of the message
    @Test
    fun positioningIsStrippedFromInlineStylesAndStylesheets() {
        val positions = listOf("relative", "absolute", "fixed", "sticky")
        val rules = positions.joinToString("") { "#sheet-$it { position: $it; }" }
        val elements = positions.joinToString("") {
            """<div id="inline-$it" style="position: $it">$it</div><div id="sheet-$it">$it</div>"""
        }
        val html = with(HtmlFormatter("<style>$rules</style>$elements")) {
            registerScript(context.getFixStyleScript())
            inject()
        }

        val ids = positions.flatMap { listOf("inline-$it", "sheet-$it") }
        val script = ids.joinToString(prefix = "[", postfix = "].join()") {
            "getComputedStyle(document.getElementById('$it')).position"
        }

        assertEquals(ids.joinToString(separator = ",", prefix = "\"", postfix = "\"") { "static" }, evaluate(html, script))
    }

    @Test
    fun positioningIsStrippedFromInlineStylesRegardlessOfCasing() {
        val declarations = mapOf(
            "lower" to "position: absolute",
            "upper" to "POSITION: ABSOLUTE",
            "mixed" to "PoSiTiOn: AbSoLuTe",
        )
        val elements = declarations.entries.joinToString("") { (id, style) -> """<div id="$id" style="$style">$id</div>""" }
        val html = with(HtmlFormatter(elements)) {
            registerScript(context.getFixStyleScript())
            inject()
        }

        val script = declarations.keys.joinToString(prefix = "[", postfix = "].join()") {
            "getComputedStyle(document.getElementById('$it')).position"
        }

        assertEquals("\"static,static,static\"", evaluate(html, script))
    }

    @Test
    fun positioningIsStrippedFromRulesNestedInGroupingRules() {
        val style = """
            @media (min-width: 0) { #media { position: absolute; } }
            @supports (display: block) { @media (min-width: 0) { #nested { position: fixed; } } }
        """.trimIndent()
        val html = with(HtmlFormatter("""<style>$style</style><div id="media">media</div><div id="nested">nested</div>""")) {
            registerScript(context.getFixStyleScript())
            inject()
        }

        val script = listOf("media", "nested").joinToString(prefix = "[", postfix = "].join()") {
            "getComputedStyle(document.getElementById('$it')).position"
        }

        assertEquals("\"static,static\"", evaluate(html, script))
    }

    @Test
    fun importedStylesheetsAreBlockedButInlineStylesStillApply() {
        val style = """@import url("data:text/css,%23imported{position:fixed}"); #inline { color: rgb(1, 2, 3); }"""
        val html = with(HtmlFormatter("""<style>$style</style><div id="imported">imported</div><div id="inline">inline</div>""")) {
            registerScript(context.getFixStyleScript())
            inject()
        }

        val script = """
            [getComputedStyle(document.getElementById('imported')).position,
            getComputedStyle(document.getElementById('inline')).color].join('|')
        """.trimIndent()

        assertEquals("\"static|rgb(1, 2, 3)\"", evaluate(html, script))
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun evaluate(html: String, script: String): String {
        val latch = CountDownLatch(1)
        var result = ""
        lateinit var webView: WebView

        instrumentation.runOnMainSync {
            webView = WebView(context)
            webView.settings.javaScriptEnabled = true
            webView.webViewClient = MessageDisplayWebViewClient(
                context = context,
                cidDictionary = emptyMap(),
                messageUid = "uid",
                shouldLoadDistantResources = false,
                onBlockedResourcesDetected = {},
                navigateToNewMessageActivity = null,
                onPageFinished = {
                    webView.evaluateJavascript(script) {
                        result = it
                        latch.countDown()
                    }
                },
            )
            webView.loadDataWithBaseURL(null, html, "text/html", "utf-8", null)
        }

        assertTrue("The WebView did not finish loading", latch.await(10, TimeUnit.SECONDS))
        instrumentation.runOnMainSync { webView.destroy() }
        return result
    }
}
