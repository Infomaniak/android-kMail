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
import org.junit.Before
import org.junit.Test

/**
 * Each scenario asserts the expected trace of the local helpers directly: the values delivered, the lifecycle events they
 * are delivered on, and the shape the saved state is left in.
 */
class BackNavigationResultTest {

    @Before
    fun setUp() = mockkStatic(Fragment::findNavController)

    @After
    fun tearDown() = unmockkStatic(Fragment::findNavController)

    @Test
    fun resultIsWrittenOnPreviousEntryBeforePopAndDeliveredOnceOnStart() = runScenario {
        val screen = Entry(SavedStateHandle())
        every { navController.currentBackStackEntry } returns screen.entry
        fragment.getBackNavigationResult(KEY) { value: Long -> trace += "delivered $value" }

        every { navController.previousBackStackEntry } returns screen.entry
        every { navController.popBackStack() } answers {
            trace += "pop with ${screen.state.get<Long>(KEY)}"
            true
        }
        fragment.setBackNavigationResult(KEY, 42L)

        screen.emit(Event.ON_START)
        screen.emit(Event.ON_RESUME)
        screen.emit(Event.ON_PAUSE, Event.ON_STOP, Event.ON_START, Event.ON_RESUME)
        trace += "remaining ${screen.state.contains(KEY)}"
    }.let {
        val expected = listOf(
            "pop with 42", "ON_START", "delivered 42", "ON_RESUME",
            "ON_PAUSE", "ON_STOP", "ON_START", "ON_RESUME", "remaining false",
        )
        assertEquals(expected, it)
    }

    @Test
    fun resultWrittenByCallbackIsDeliveredOnNextLifecycleEvent() = runScenario {
        val screen = Entry(SavedStateHandle(mapOf(KEY to "first")))
        every { navController.currentBackStackEntry } returns screen.entry
        fragment.getBackNavigationResult(KEY) { value: String ->
            trace += "delivered $value"
            if (value == "first") screen.state[KEY] = "second"
        }

        screen.emit(Event.ON_START)
        trace += "pending ${screen.state.get<String>(KEY)}"
        screen.emit(Event.ON_RESUME)
        trace += "remaining ${screen.state.contains(KEY)}"
    }.let {
        assertEquals(listOf("ON_START", "delivered first", "pending second", "ON_RESUME", "delivered second", "remaining false"), it)
    }

    @Test
    fun resultSetWhileStartedUnderADialogIsDeliveredOnResume() = runScenario {
        val screen = Entry(SavedStateHandle())
        every { navController.currentBackStackEntry } returns screen.entry
        screen.emit(Event.ON_START, Event.ON_RESUME)
        fragment.getBackNavigationResult(KEY) { value: String -> trace += "delivered $value" }

        // A dialog is opened on top: the screen entry goes back to STARTED, then the dialog sends a result and pops.
        screen.emit(Event.ON_PAUSE)
        screen.state[KEY] = "from dialog"
        screen.emit(Event.ON_RESUME)
        screen.emit(Event.ON_PAUSE, Event.ON_RESUME)
    }.let {
        val expected = listOf("ON_START", "ON_RESUME", "ON_PAUSE", "ON_RESUME", "delivered from dialog", "ON_PAUSE", "ON_RESUME")
        assertEquals(expected, it)
    }

    @Test
    fun pendingResultIsDeliveredImmediatelyWhenRegisteringOnAnAlreadyResumedEntry() = runScenario {
        val screen = Entry(SavedStateHandle(mapOf(KEY to true)))
        every { navController.currentBackStackEntry } returns screen.entry
        screen.emit(Event.ON_START, Event.ON_RESUME)

        fragment.getBackNavigationResult(KEY) { value: Boolean -> trace += "delivered $value" }
        trace += "remaining ${screen.state.contains(KEY)}"
    }.let { assertEquals(listOf("ON_START", "ON_RESUME", "delivered true", "remaining false"), it) }

    @Test
    fun destroyedViewStopsObservingAndLeavesTheResultForTheRecreatedView() = runScenario {
        val screen = Entry(SavedStateHandle())
        every { navController.currentBackStackEntry } returns screen.entry
        fragment.getBackNavigationResult(KEY) { value: String -> trace += "old view $value" }

        viewOwner.lifecycle.handleLifecycleEvent(Event.ON_DESTROY)
        screen.state[KEY] = "result"
        screen.emit(Event.ON_START)
        trace += "remaining ${screen.state.contains(KEY)}"

        every { fragment.viewLifecycleOwner } returns TestLifecycleOwner()
        fragment.getBackNavigationResult(KEY) { value: String -> trace += "new view $value" }
        screen.emit(Event.ON_RESUME)
    }.let { assertEquals(listOf("ON_START", "remaining true", "new view result", "ON_RESUME"), it) }

    @Test
    fun viewRecreatedUnderARestoredDialogObservesTheDialogEntry() = runScenario {
        val screen = Entry(SavedStateHandle())
        val dialog = Entry(SavedStateHandle())
        every { navController.currentBackStackEntry } returns dialog.entry
        fragment.getBackNavigationResult(KEY) { value: String -> trace += "delivered $value" }

        every { navController.previousBackStackEntry } returns screen.entry
        every { navController.popBackStack() } returns true
        fragment.setBackNavigationResult(KEY, "result")
        screen.emit(Event.ON_START, Event.ON_RESUME)
        dialog.emit(Event.ON_START, Event.ON_RESUME)
        trace += "screen keeps ${screen.state.get<String>(KEY)}"
    }.let { assertEquals(listOf("ON_START", "ON_RESUME", "ON_START", "ON_RESUME", "screen keeps result"), it) }

    @Test
    fun nullResultIsConsumedWithoutCallback() = runScenario {
        val screen = Entry(SavedStateHandle(mapOf(KEY to null)))
        every { navController.currentBackStackEntry } returns screen.entry
        fragment.getBackNavigationResult(KEY) { _: String? -> trace += "delivered" }
        screen.emit(Event.ON_START)
        trace += "remaining ${screen.state.contains(KEY)}"
    }.let { assertEquals(listOf("ON_START", "remaining false"), it) }

    @Test
    fun popIsStillRequestedWithoutAPreviousEntry() = runScenario {
        every { navController.previousBackStackEntry } returns null
        every { navController.popBackStack() } answers {
            trace += "pop requested"
            true
        }
        fragment.setBackNavigationResult(KEY, 42L)
    }.let { assertEquals(listOf("pop requested"), it) }

    private fun runScenario(scenario: Scenario.() -> Unit): List<String> = Scenario().apply(scenario).trace

    private class Scenario {
        val trace = mutableListOf<String>()
        val navController = mockk<NavController>()
        val viewOwner = TestLifecycleOwner()
        val fragment = mockk<Fragment> {
            every { findNavController() } returns navController
            every { viewLifecycleOwner } returns viewOwner
        }

        inner class Entry(val state: SavedStateHandle) {
            private val owner = TestLifecycleOwner()
            val entry = mockk<NavBackStackEntry> {
                every { lifecycle } returns owner.lifecycle
                every { savedStateHandle } returns state
            }

            fun emit(vararg events: Event) = events.forEach {
                trace += it.name
                owner.lifecycle.handleLifecycleEvent(it)
            }
        }
    }

    private class TestLifecycleOwner : LifecycleOwner {
        override val lifecycle = LifecycleRegistry.createUnsafe(this).apply { handleLifecycleEvent(Event.ON_CREATE) }
    }

    private companion object {
        const val KEY = "result"
    }
}
