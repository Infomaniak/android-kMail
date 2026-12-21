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

import androidx.annotation.IdRes
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle.Event
import androidx.lifecycle.LifecycleEventObserver
import androidx.navigation.fragment.findNavController

internal fun <T> Fragment.setBackNavigationResult(key: String, value: T) {
    val navController = findNavController()
    navController.previousBackStackEntry?.savedStateHandle?.set(key, value)
    navController.popBackStack()
}

internal fun <T> Fragment.getBackNavigationResult(@IdRes destinationId: Int, key: String, onResult: (T) -> Unit) {
    val navController = findNavController()
    // The top entry can be a dialog when the receiving fragment's view is recreated.
    val entry = navController.getBackStackEntry(destinationId)
    val viewLifecycle = viewLifecycleOwner.lifecycle
    val observer = LifecycleEventObserver { _, event ->
        if ((event == Event.ON_START || event == Event.ON_RESUME) && navController.currentBackStackEntry === entry) {
            entry.savedStateHandle.remove<T>(key)?.let(onResult)
        }
    }

    viewLifecycle.addObserver(LifecycleEventObserver { _, event ->
        if (event == Event.ON_DESTROY) entry.lifecycle.removeObserver(observer)
    })
    entry.lifecycle.addObserver(observer)
}
