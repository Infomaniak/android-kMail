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
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program. If not, see <http://www.gnu.org/licenses/>.
 */
package com.infomaniak.mail.data.cache.mailboxInfo

import com.infomaniak.mail.data.models.MailTemplate
import com.infomaniak.mail.di.MailboxInfoRealm
import com.infomaniak.mail.utils.extensions.findFirstSuspend
import io.realm.kotlin.Realm
import io.realm.kotlin.ext.query
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class MailTemplateController @Inject constructor(
    @MailboxInfoRealm private val mailboxInfoRealm: Realm,
) {

    //region Get data
    fun getTemplatesAsync(mailboxObjectId: String): Flow<List<MailTemplate>> {
        return mailboxInfoRealm.query<MailTemplate>("mailboxObjectId == $0", mailboxObjectId).asFlow().map { it.list }
    }

    suspend fun getTemplate(mailboxObjectId: String, id: String): MailTemplate? {
        return mailboxInfoRealm.query<MailTemplate>("mailboxObjectId == $0 AND id == $1", mailboxObjectId, id)
            .findFirstSuspend()
    }
    //endregion
}
