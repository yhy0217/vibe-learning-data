package com.faire.catalogs.persistence.translations.service

import com.faire.localization.LocaleKey

/**
 * The locale ids to seed batched translation lookups with, and the fallback order to pick a
 * translation from the result: exact locale first, then the broadened locale. Callers fall back
 * to the entity's base (English) text when [pick] returns null.
 */
internal data class SeededLocaleIds(
    val primary: String,
    val broadened: String?,
) {
    val allIds: Set<String> = setOfNotNull(primary, broadened)

    fun pick(byLocale: Map<String, String>): String? {
        return byLocale[primary] ?: broadened?.let { byLocale[it] }
    }

    companion object {
        fun forLocale(rawLocaleKey: LocaleKey): SeededLocaleIds {
            val localeKey = if (rawLocaleKey == LocaleKey.GIBBERISH || rawLocaleKey == LocaleKey.STRING_ID) {
                LocaleKey.ENGLISH
            } else {
                rawLocaleKey
            }
            return SeededLocaleIds(
                primary = localeKey.toLocaleId(),
                broadened = localeKey.broadenKeyScope()?.toLocaleId(),
            )
        }
    }
}
