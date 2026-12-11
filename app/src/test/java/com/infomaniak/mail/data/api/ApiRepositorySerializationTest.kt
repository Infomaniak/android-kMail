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
package com.infomaniak.mail.data.api

import com.infomaniak.core.auth.networking.AuthHttpClientProvider
import com.infomaniak.core.common.utils.FORMAT_ISO_8601_WITH_TIMEZONE_SEPARATOR
import com.infomaniak.core.common.utils.format
import com.infomaniak.core.network.networking.HttpUtils
import com.infomaniak.core.network.networking.ManualAuthorizationRequired
import com.infomaniak.mail.data.models.ai.AssistantMessage
import com.infomaniak.mail.data.models.ai.ContextMessage
import com.infomaniak.mail.data.models.ai.UserMessage
import com.infomaniak.mail.data.models.correspondent.Recipient
import com.infomaniak.mail.ui.newMessage.AiViewModel.Shortcut
import io.mockk.every
import io.mockk.mockkObject
import io.mockk.unmockkObject
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import okhttp3.Headers
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Date

@OptIn(ManualAuthorizationRequired::class)
class ApiRepositorySerializationTest {

    private lateinit var request: Request
    private val client = OkHttpClient.Builder().addInterceptor { chain ->
        request = chain.request()
        Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body("""{"result":"success","data":{"content":"Generated mail"}}""".toResponseBody())
            .build()
    }.build()

    @Before
    fun setUp() {
        mockkObject(AuthHttpClientProvider, HttpUtils)
        every { AuthHttpClientProvider.authOkHttpClientLongTimeout } returns client
        every { AuthHttpClientProvider.authOkHttpClient } returns client
        every { HttpUtils.getHeaders(any()) } returns Headers.headersOf()
    }

    @After
    fun tearDown() {
        unmockkObject(AuthHttpClientProvider, HttpUtils)
    }

    @Test
    fun startNewConversation_preservesContextAndRecipientVariables() = runTest {
        val sender = Recipient.createValidRecipient("sender@example.com", "Sender", hasExternalProvider = false)
        val recipient = Recipient.createValidRecipient("recipient@example.com", "Recipient")
        val context = ContextMessage("Previous mail")
        val message = UserMessage("Write a reply").apply {
            vars["from"] = sender
            vars["to"] = listOf(recipient)
            vars["cc"] = emptyList<Recipient>()
            vars["bcc"] = emptyList<Recipient>()
            vars["subject"] = "Meeting"
        }

        val response = ApiRepository.startNewConversation(context, message, "mailbox-uuid")

        assertTrue(response.isSuccess())
        assertEquals("Generated mail", response.data?.content)
        assertEquals("POST", request.method)
        assertEquals(ApiRoutes.aiConversation("mailbox-uuid"), request.url.toString())
        assertEquals(
            Json.parseToJsonElement(
                """
                {
                    "messages": [
                        {"content":"Previous mail","type":"context","vars":{}},
                        {
                            "content":"Write a reply","type":"user",
                            "vars":{
                                "from":{
                                    "email":"sender@example.com","name":"Sender","hasExternalProvider":false,
                                    "isDisplayedAsExternal":false,"isManuallyEntered":true,"contactId":""
                                },
                                "to":[{
                                    "email":"recipient@example.com","name":"Recipient","hasExternalProvider":true,
                                    "isDisplayedAsExternal":false,"isManuallyEntered":true,"contactId":""
                                }],
                                "cc":[],"bcc":[],"subject":"Meeting"
                            }
                        }
                    ],
                    "output":"mail"
                }
                """.trimIndent()
            ),
            request.bodyJson(),
        )
    }

    @Test
    fun startNewConversation_withoutContext_sendsOnlyTheUserMessage() = runTest {
        ApiRepository.startNewConversation(null, UserMessage("New mail"), "mailbox-uuid")

        assertEquals(
            Json.parseToJsonElement("""{"messages":[{"content":"New mail","type":"user","vars":{}}],"output":"mail"}"""),
            request.bodyJson(),
        )
    }

    @Test
    fun aiShortcutNoContext_preservesHistoryAndVariables() = runTest {
        val history = listOf(
            ContextMessage("Previous mail"),
            UserMessage("Write a reply").apply { vars["subject"] = "Meeting" },
            AssistantMessage("First reply"),
        )

        val response = ApiRepository.aiShortcutNoContext(Shortcut.SHORTEN, history, "mailbox-uuid")

        assertTrue(response.isSuccess())
        assertEquals(ApiRoutes.aiShortcutNoContext("shorten", "mailbox-uuid"), request.url.toString())
        assertEquals(
            Json.parseToJsonElement(
                """
                {
                    "messages":[
                        {"content":"Previous mail","type":"context","vars":{}},
                        {"content":"Write a reply","type":"user","vars":{"subject":"Meeting"}},
                        {"content":"First reply","type":"assistant","vars":{}}
                    ],
                    "output":"mail"
                }
                """.trimIndent()
            ),
            request.bodyJson(),
        )
    }

    @Test
    fun addContact_encodesMixedTypeBody() = runTest {
        ApiRepository.addContact(addressBookId = 42, Recipient.createValidRecipient("john.doe@example.com", "John Doe"))

        assertEquals("POST", request.method)
        assertEquals(
            Json.parseToJsonElement(
                """
                {
                    "addressbookId":42,"firstname":"John","lastname":"Doe",
                    "emails":[{"value":"john.doe@example.com","type":"HOME"}]
                }
                """.trimIndent()
            ),
            request.bodyJson(),
        )
    }

    @Test
    fun mixedTypeBodies_keepTheirJsonShape() = runTest {
        val date = Date(0)
        val endDate = date.format(FORMAT_ISO_8601_WITH_TIMEZONE_SEPARATOR)

        ApiRepository.moveMessages("mailbox", listOf("1@folder", "2@folder"), "destination", alsoMoveReactionMessages = false)
        assertEquals(Json.parseToJsonElement("""{"uids":["1@folder","2@folder"],"to":"destination"}"""), request.bodyJson())

        ApiRepository.reportPhishing("mailbox", listOf("1@folder"))
        assertEquals(Json.parseToJsonElement("""{"type":"phishing","uids":["1@folder"]}"""), request.bodyJson())

        ApiRepository.snoozeMessages("mailbox", listOf("1@folder"), date)
        assertEquals(Json.parseToJsonElement("""{"uids":["1@folder"],"end_date":"$endDate"}"""), request.bodyJson())

        ApiRepository.rescheduleSnoozedThreads("mailbox", listOf("snooze"), date)
        assertEquals(Json.parseToJsonElement("""{"uuids":["snooze"],"end_date":"$endDate"}"""), request.bodyJson())
    }

    private fun Request.bodyJson() = Buffer().let { buffer ->
        body!!.writeTo(buffer)
        Json.parseToJsonElement(buffer.readUtf8())
    }
}
