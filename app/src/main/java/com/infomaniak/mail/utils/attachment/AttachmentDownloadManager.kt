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
package com.infomaniak.mail.utils.attachment

import androidx.annotation.StringRes
import com.infomaniak.core.common.cancellable
import com.infomaniak.core.common.dynamicLazyMapOfSharedFlow
import com.infomaniak.core.common.flowForKey
import com.infomaniak.core.sentry.SentryLog
import com.infomaniak.mail.data.models.Attachment
import com.infomaniak.mail.data.models.mailbox.Mailbox
import com.infomaniak.mail.di.IoDispatcher
import com.infomaniak.mail.utils.NetworkManager
import dagger.hilt.android.scopes.ActivityScoped
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import kotlin.time.Duration.Companion.minutes
import com.infomaniak.core.common.R as RCore
import com.infomaniak.core.network.R as RCoreNetwork

@ActivityScoped
class AttachmentDownloadManager @Inject constructor(
    private val networkManager: NetworkManager,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
    private val attachmentOperations: AttachmentOperations,
) {

    private val downloadScope = CoroutineScope(SupervisorJob() + ioDispatcher)

    private val downloads = downloadScope.dynamicLazyMapOfSharedFlow { target: DownloadTarget -> createDownloadStates(target) }

    private val downloadJobs = ConcurrentHashMap<String, Deferred<DownloadResult>>()
    private val _downloadingUuids = MutableStateFlow(emptySet<String>())
    val downloadingUuids = _downloadingUuids.asStateFlow()

    /**
     * Keeps a download alive independently of the opening request. Re-selecting another attachment
     * only cancels the opening waiter, not this observer. Failures are returned to the opening layer,
     * which decides whether the request is still relevant before displaying feedback.
     */
    internal fun downloadAttachment(
        localUuid: String,
        scope: CoroutineScope,
        draft: DraftAttachment? = null,
    ): Deferred<DownloadResult> {
        val job = scope.async(start = CoroutineStart.LAZY) {
            downloads.flowForKey(DownloadTarget(localUuid, draft))
                .onEach { state ->
                    if (state is DownloadState.Downloading) _downloadingUuids.update { it + localUuid }
                }
                .filterIsInstance<DownloadState.Finished>()
                .first().result
        }
        val existingJob = downloadJobs.putIfAbsent(localUuid, job)
        if (existingJob != null) {
            job.cancel()
            return existingJob
        }

        job.invokeOnCompletion {
            if (downloadJobs.remove(localUuid, job)) _downloadingUuids.update { it - localUuid }
        }
        job.start()
        return job
    }

    fun cancelDownload(localUuid: String) {
        downloadJobs[localUuid]?.cancel()
    }

    private fun createDownloadStates(target: DownloadTarget): Flow<DownloadState> = flow {
        val result = runCatching {
            val attachment = target.draft?.attachment ?: attachmentOperations.getAttachment(target.localUuid)
                ?: return@runCatching DownloadResult.Failed(downloadErrorRes())
            val mailbox = target.draft?.mailbox

            if (!attachmentOperations.isCached(attachment, mailbox)) {
                emit(DownloadState.Downloading)
                val isSuccess = withTimeoutOrNull(DOWNLOAD_TIMEOUT) { attachmentOperations.download(attachment, mailbox) }
                if (isSuccess != true) return@runCatching DownloadResult.Failed(downloadErrorRes())
            }
            DownloadResult.Ready(attachment, mailbox)
        }.cancellable().getOrElse {
            SentryLog.e(TAG, "Attachment download failed for ${target.localUuid}", it)
            DownloadResult.Failed(downloadErrorRes())
        }
        emit(DownloadState.Finished(result))
    }

    @StringRes
    private fun downloadErrorRes() = if (networkManager.hasNetwork) RCore.string.anErrorHasOccurred else RCoreNetwork.string.noConnection

    private sealed interface DownloadState {
        data object Downloading : DownloadState
        data class Finished(val result: DownloadResult) : DownloadState
    }

    internal sealed interface DownloadResult {
        data class Ready(val attachment: Attachment, val mailbox: Mailbox? = null) : DownloadResult
        data class Failed(@StringRes val errorRes: Int) : DownloadResult
    }

    internal data class DraftAttachment(val attachment: Attachment, val mailbox: Mailbox)

    private data class DownloadTarget(val localUuid: String, val draft: DraftAttachment?)

    companion object {
        internal val DOWNLOAD_TIMEOUT = 2.minutes
        private const val TAG = "AttachmentDownloadManager"
    }
}
