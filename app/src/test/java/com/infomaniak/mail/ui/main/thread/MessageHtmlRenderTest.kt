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
package com.infomaniak.mail.ui.main.thread

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageHtmlRenderTest {
    private val ui = TestCoroutineScheduler()
    private val worker = TestCoroutineScheduler()
    private val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(ui))
    private val render = MessageHtmlRender(StandardTestDispatcher(worker))
    private val displayed = mutableListOf<String>()
    private val failures = mutableListOf<RuntimeException>()

    @After
    fun tearDown() {
        scope.cancel()
        ui.runCurrent()
    }

    @Test
    fun `only the newest render is delivered on the UI dispatcher`() {
        val prepared = mutableListOf<String>()
        render.start(scope, { "body".also(prepared::add) }, failures::add, displayed::add)

        ui.runCurrent()
        assertTrue(prepared.isEmpty())
        worker.runCurrent()
        assertEquals(listOf("body"), prepared)
        assertTrue(displayed.isEmpty())

        render.start(scope, { "quote" }, failures::add, displayed::add)
        ui.runCurrent()
        worker.runCurrent()
        assertTrue(displayed.isEmpty())
        ui.runCurrent()

        assertEquals(listOf("quote"), displayed)
        assertTrue(failures.isEmpty())
    }

    @Test
    fun `recycling discards a result already queued for the UI`() {
        render.start(scope, { "recycled message" }, failures::add, displayed::add)
        ui.runCurrent()
        worker.runCurrent()
        render.cancel()
        ui.runCurrent()

        assertTrue(displayed.isEmpty())
        assertTrue(failures.isEmpty())
    }

    @Test
    fun `view destruction cancels queued preparation`() {
        var prepared = false
        render.start(scope, { "destroyed view".also { prepared = true } }, failures::add, displayed::add)
        ui.runCurrent()
        scope.cancel()
        worker.runCurrent()
        ui.runCurrent()

        assertFalse(prepared)
        assertTrue(displayed.isEmpty())
        assertTrue(failures.isEmpty())
    }

    @Test
    fun `preparation failure is reported on the UI without displaying content`() {
        val failure = IllegalStateException("Formatting failed")
        render.start(scope, { throw failure }, failures::add, displayed::add)
        ui.runCurrent()
        worker.runCurrent()
        assertTrue(failures.isEmpty())
        ui.runCurrent()

        assertEquals(listOf(failure.message), failures.map { it.message })
        assertTrue(displayed.isEmpty())
    }

    @Test
    fun `cancelled render does not display its queued error`() {
        render.start(scope, { error("Obsolete render") }, failures::add, displayed::add)
        ui.runCurrent()
        worker.runCurrent()
        render.cancel()
        ui.runCurrent()

        assertTrue(failures.isEmpty())
    }
}
