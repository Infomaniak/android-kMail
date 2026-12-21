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
import com.infomaniak.core.legacy.utils.getBackNavigationResult as legacyGet
import com.infomaniak.core.legacy.utils.setBackNavigationResult as legacySet

/**
 * Every scenario runs against both the Legacy helpers and the local adapter: the local adapter must deliver the same values,
 * at the same lifecycle events, and leave the saved state in the same shape.
 */
class BackNavigationResultTest {

    @Before
    fun setUp() = mockkStatic("androidx.navigation.fragment.FragmentKt")

    @After
    fun tearDown() = unmockkStatic("androidx.navigation.fragment.FragmentKt")

    @Test
    fun resultIsWrittenOnPreviousEntryBeforePopAndDeliveredOnceOnStart() = assertSameTrace { impl ->
        val screen = Entry(SavedStateHandle())
        every { navController.currentBackStackEntry } returns screen.entry
        impl.get(fragment, KEY) { value: Long -> trace += "delivered $value" }

        every { navController.previousBackStackEntry } returns screen.entry
        every { navController.popBackStack() } answers {
            trace += "pop with ${screen.state.get<Long>(KEY)}"
            true
        }
        impl.set(fragment, KEY, 42L)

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
    fun resultSetWhileStartedUnderADialogIsDeliveredOnResume() = assertSameTrace { impl ->
        val screen = Entry(SavedStateHandle())
        every { navController.currentBackStackEntry } returns screen.entry
        screen.emit(Event.ON_START, Event.ON_RESUME)
        impl.get(fragment, KEY) { value: String -> trace += "delivered $value" }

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
    fun pendingResultIsDeliveredImmediatelyWhenRegisteringOnAnAlreadyResumedEntry() = assertSameTrace { impl ->
        val screen = Entry(SavedStateHandle(mapOf(KEY to true)))
        every { navController.currentBackStackEntry } returns screen.entry
        screen.emit(Event.ON_START, Event.ON_RESUME)

        impl.get(fragment, KEY) { value: Boolean -> trace += "delivered $value" }
        trace += "remaining ${screen.state.contains(KEY)}"
    }.let { assertEquals(listOf("ON_START", "ON_RESUME", "delivered true", "remaining false"), it) }

    @Test
    fun destroyedViewStopsObservingAndLeavesTheResultForTheRecreatedView() = assertSameTrace { impl ->
        val screen = Entry(SavedStateHandle())
        every { navController.currentBackStackEntry } returns screen.entry
        impl.get(fragment, KEY) { value: String -> trace += "old view $value" }

        viewOwner.lifecycle.handleLifecycleEvent(Event.ON_DESTROY)
        screen.state[KEY] = "result"
        screen.emit(Event.ON_START)
        trace += "remaining ${screen.state.contains(KEY)}"

        every { fragment.viewLifecycleOwner } returns TestLifecycleOwner()
        impl.get(fragment, KEY) { value: String -> trace += "new view $value" }
        screen.emit(Event.ON_RESUME)
    }.let { assertEquals(listOf("ON_START", "remaining true", "new view result", "ON_RESUME"), it) }

    @Test
    fun viewRecreatedUnderARestoredDialogObservesTheDialogEntry() = assertSameTrace { impl ->
        val screen = Entry(SavedStateHandle())
        val dialog = Entry(SavedStateHandle())
        every { navController.currentBackStackEntry } returns dialog.entry
        impl.get(fragment, KEY) { value: String -> trace += "delivered $value" }

        every { navController.previousBackStackEntry } returns screen.entry
        every { navController.popBackStack() } returns true
        impl.set(fragment, KEY, "result")
        screen.emit(Event.ON_START, Event.ON_RESUME)
        dialog.emit(Event.ON_START, Event.ON_RESUME)
        trace += "screen keeps ${screen.state.get<String>(KEY)}"
    }.let { assertEquals(listOf("ON_START", "ON_RESUME", "ON_START", "ON_RESUME", "screen keeps result"), it) }

    @Test
    fun nullResultIsConsumedWithoutCallback() = assertSameTrace { impl ->
        val screen = Entry(SavedStateHandle(mapOf(KEY to null)))
        every { navController.currentBackStackEntry } returns screen.entry
        impl.get(fragment, KEY) { _: String? -> trace += "delivered" }
        screen.emit(Event.ON_START)
        trace += "remaining ${screen.state.contains(KEY)}"
    }.let { assertEquals(listOf("ON_START", "remaining false"), it) }

    private fun assertSameTrace(scenario: Scenario.(Impl) -> Unit): List<String> {
        val legacy = Scenario().apply { scenario(Impl.Legacy) }.trace
        val local = Scenario().apply { scenario(Impl.Local) }.trace
        assertEquals(legacy, local)
        return local
    }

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

    private enum class Impl {
        Legacy {
            override fun <T> get(fragment: Fragment, key: String, onResult: (T) -> Unit) = fragment.legacyGet(key, onResult)
            override fun <T> set(fragment: Fragment, key: String, value: T) = fragment.legacySet(key, value)
        },
        Local {
            override fun <T> get(fragment: Fragment, key: String, onResult: (T) -> Unit) {
                fragment.getBackNavigationResult(key, onResult)
            }
            override fun <T> set(fragment: Fragment, key: String, value: T) = fragment.setBackNavigationResult(key, value)
        };

        abstract fun <T> get(fragment: Fragment, key: String, onResult: (T) -> Unit)
        abstract fun <T> set(fragment: Fragment, key: String, value: T)
    }

    private class TestLifecycleOwner : LifecycleOwner {
        override val lifecycle = LifecycleRegistry.createUnsafe(this).apply { handleLifecycleEvent(Event.ON_CREATE) }
    }

    private companion object {
        const val KEY = "result"
    }
}
