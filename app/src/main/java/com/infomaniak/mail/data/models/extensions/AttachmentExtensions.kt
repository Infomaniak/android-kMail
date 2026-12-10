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
@file:OptIn(InternalModelProperties::class)

package com.infomaniak.mail.data.models.extensions

import androidx.core.net.toFile
import androidx.core.net.toUri
import com.infomaniak.core.sentry.SentryLog
import com.infomaniak.mail.data.models.Attachment
import com.infomaniak.mail.data.models.AttachmentDisposition
import com.infomaniak.mail.data.models.AttachmentUploadStatus
import com.infomaniak.mail.data.models.InternalModelProperties
import com.infomaniak.mail.data.models.draft.Draft
import com.infomaniak.mail.utils.attachment.AttachableMimeTypeUtils
import com.infomaniak.mail.utils.SentryDebug
import com.infomaniak.mail.utils.toSafeFileName

private const val FOLDER_PATH_SEGMENT = "folder/"

val Attachment.isCalendarEvent: Boolean get() = AttachableMimeTypeUtils.calendarMatches.contains(mimeType)

fun Attachment.setUploadStatus(attachmentUploadStatus: AttachmentUploadStatus, draft: Draft? = null, step: String = "") {
    draft?.let { SentryDebug.addDraftBreadcrumbs(it, step) }
    _uploadStatus = attachmentUploadStatus.name
}

/**
 * After uploading an Attachment, we replace the local version with the remote one.
 * The remote one doesn't know about local data, so we have to backup them.
 */
fun Attachment.backupLocalData(oldAttachment: Attachment, draft: Draft) {
    localUuid = oldAttachment.localUuid
    uploadLocalUri = oldAttachment.uploadLocalUri
    contentId = oldAttachment.contentId
    if (oldAttachment.disposition == AttachmentDisposition.INLINE) {
        oldAttachment.contentId?.let { markAsInline(it) }
    }
    setUploadStatus(AttachmentUploadStatus.UPLOADED, draft, "backupLocalData -> setUploadStatus")
}

fun Attachment.getUploadLocalFile() = uploadLocalUri?.toUri()?.toFile()

internal fun Attachment.extractPathFromResource(): String? {
    val attachmentResource = resource ?: return ""
    if (FOLDER_PATH_SEGMENT in attachmentResource) {
        return attachmentResource.substringAfter(FOLDER_PATH_SEGMENT).replace(Regex("(message|attachment)/"), "")
    }

    val attachmentUuid = uuid
    if (attachmentUuid.isBlank() || attachmentUuid != attachmentUuid.toSafeFileName()) {
        SentryLog.e("AttachmentCache", "Remote attachment UUID is missing or invalid for its cache path")
        return null
    }

    return "remote/$attachmentUuid"
}
