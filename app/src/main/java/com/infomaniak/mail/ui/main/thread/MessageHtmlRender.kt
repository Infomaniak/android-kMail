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

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class MessageHtmlRender(private val worker: CoroutineDispatcher = htmlDispatcher) {
    private var job: Job? = null
    val isRunning: Boolean get() = job?.isActive == true

    fun start(scope: CoroutineScope, prepare: () -> String, onFailure: (RuntimeException) -> Unit, onReady: (String) -> Unit) {
        cancel()
        job = scope.launch {
            val html = try {
                withContext(worker) { prepare() }
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: RuntimeException) {
                ensureActive()
                onFailure(exception)
                return@launch
            }
            onReady(html)
        }
    }

    fun cancel() {
        job?.cancel()
        job = null
    }

    private companion object {
        val htmlDispatcher = Dispatchers.Default.limitedParallelism(2)
    }
}
