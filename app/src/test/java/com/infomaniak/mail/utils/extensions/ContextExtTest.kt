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

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class ContextExtTest {

    @Test
    fun acceptsSupportedLanguageInLastLocaleRegardlessOfRegion() {
        assertTrue(hasSupportedLocale(sequenceOf(Locale.JAPAN, Locale.CANADA_FRENCH)))
    }

    @Test
    fun rejectsUnsupportedLanguages() {
        assertFalse(hasSupportedLocale(sequenceOf(Locale.JAPAN, Locale.KOREA)))
    }

    @Test
    fun rejectsEmptyLocaleList() {
        assertFalse(hasSupportedLocale(emptySequence()))
    }
}
