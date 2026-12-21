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
package com.infomaniak.mail.utils.extensions

import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle.Event
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.SavedStateHandle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import androidx.navigation.fragment.findNavController
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class BackNavigationResultTest {

    private val fragment = mockk<Fragment>()
    private val navController = mockk<NavController>()
    private val entryOwner = TestLifecycleOwner()
    private val viewOwner = TestLifecycleOwner()

    @Before
    fun setUp() {
        mockkStatic("androidx.navigation.fragment.FragmentKt")
        every { fragment.findNavController() } returns navController
        every { fragment.viewLifecycleOwner } returns viewOwner
    }

    @After
    fun tearDown() {
        unmockkStatic("androidx.navigation.fragment.FragmentKt")
    }

    @Test
    fun resultIsWrittenBeforePopAndDeliveredOnceOnStart() {
        val state = SavedStateHandle()
        val entry = registerEntry(state)
        val results = mutableListOf<Long>()
        every { navController.previousBackStackEntry } returns entry
        every { navController.popBackStack() } answers {
            assertEquals(42L, state.get<Long>(RESULT_KEY))
            assertTrue(results.isEmpty())
            every { navController.currentBackStackEntry } returns entry
            entryOwner.lifecycle.handleLifecycleEvent(Event.ON_START)
            true
        }
        fragment.getBackNavigationResult<Long>(DESTINATION_ID, RESULT_KEY) { results += it }

        fragment.setBackNavigationResult(RESULT_KEY, 42L)
        assertEquals(listOf(42L), results)

        entryOwner.lifecycle.handleLifecycleEvent(Event.ON_RESUME)
        assertEquals(listOf(42L), results)
        assertFalse(state.contains(RESULT_KEY))
    }

    @Test
    fun restoredDialogDoesNotOwnOrConsumeTheUnderlyingScreensResult() {
        val state = SavedStateHandle(mapOf(RESULT_KEY to "screen result"))
        val entry = registerEntry(state)
        val dialogState = SavedStateHandle(mapOf(RESULT_KEY to "dialog result"))
        val dialogEntry = mockk<NavBackStackEntry> { every { savedStateHandle } returns dialogState }
        val results = mutableListOf<String>()
        every { navController.currentBackStackEntry } returns dialogEntry
        entryOwner.lifecycle.handleLifecycleEvent(Event.ON_START)

        fragment.getBackNavigationResult<String>(DESTINATION_ID, RESULT_KEY) { results += it }

        assertTrue(results.isEmpty())
        assertTrue(state.contains(RESULT_KEY))
        every { navController.currentBackStackEntry } returns entry
        entryOwner.lifecycle.handleLifecycleEvent(Event.ON_RESUME)

        assertEquals(listOf("screen result"), results)
        assertFalse(state.contains(RESULT_KEY))
        assertEquals("dialog result", dialogState.get<String>(RESULT_KEY))
    }

    @Test
    fun destroyingTheViewLeavesPendingResultsForItsReplacement() {
        val state = SavedStateHandle(mapOf(RESULT_KEY to true))
        val entry = registerEntry(state)
        every { navController.currentBackStackEntry } returns entry
        val results = mutableListOf<Boolean>()
        fragment.getBackNavigationResult<Boolean>(DESTINATION_ID, RESULT_KEY) { error("View was destroyed") }

        viewOwner.lifecycle.handleLifecycleEvent(Event.ON_DESTROY)
        entryOwner.lifecycle.handleLifecycleEvent(Event.ON_START)
        assertTrue(state.contains(RESULT_KEY))

        every { fragment.viewLifecycleOwner } returns TestLifecycleOwner()
        fragment.getBackNavigationResult<Boolean>(DESTINATION_ID, RESULT_KEY) { results += it }
        entryOwner.lifecycle.handleLifecycleEvent(Event.ON_RESUME)

        assertEquals(listOf(true), results)
        assertFalse(state.contains(RESULT_KEY))
    }

    private fun registerEntry(state: SavedStateHandle): NavBackStackEntry {
        val entry = mockk<NavBackStackEntry> {
            every { lifecycle } returns entryOwner.lifecycle
            every { savedStateHandle } returns state
        }
        every { navController.getBackStackEntry(DESTINATION_ID) } returns entry
        return entry
    }

    private class TestLifecycleOwner : LifecycleOwner {
        override val lifecycle = LifecycleRegistry.createUnsafe(this).apply { handleLifecycleEvent(Event.ON_CREATE) }
    }

    private companion object {
        const val DESTINATION_ID = 1
        const val RESULT_KEY = "result"
    }
}
