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

import android.content.Context
import android.os.Build.VERSION.SDK_INT
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.app.LocaleManagerCompat
import androidx.core.os.LocaleListCompat
import java.util.Locale

// Keep in sync with androidResources.localeFilters in app/build.gradle.kts.
private val supportedLanguages = setOf("da", "de", "el", "en", "es", "fi", "fr", "it", "nb", "nl", "pl", "pt", "sv")

fun Context.getCurrentLanguageCode(): String {
    val defaultLanguage = "en"
    val appLocales = AppCompatDelegate.getApplicationLocales()

    val languageCode = if (!appLocales.isEmpty) {
        appLocales[0]?.language
    } else {
        resources.configuration.locales[0]?.language
    }

    val cleanCode = languageCode?.take(2)?.lowercase() ?: defaultLanguage

    return cleanCode
}

fun AppCompatActivity.setDefaultLocaleIfNeeded() {
    val systemLocales = LocaleManagerCompat.getSystemLocales(this)
    val locales = (0 until systemLocales.size()).asSequence().mapNotNull { systemLocales[it] }

    when {
        !hasSupportedLocale(locales) -> {
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.create(Locale.ENGLISH))
        }
        SDK_INT < 33 && !AppCompatDelegate.getApplicationLocales().isEmpty -> {
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.getEmptyLocaleList())
        }
    }
}

internal fun hasSupportedLocale(locales: Sequence<Locale>): Boolean {
    return locales.any { it.language in supportedLanguages }
}
