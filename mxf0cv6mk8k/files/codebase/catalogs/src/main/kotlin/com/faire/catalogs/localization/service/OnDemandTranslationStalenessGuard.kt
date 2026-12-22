package com.faire.catalogs.localization.service

import com.faire.localization.LocaleKey
import com.faire.localization.TranslationSourceHash

/**
 * Decides whether an on-demand translation still matches the source it was produced from.
 *
 * The producer hashes the raw source it translated; an exact text match here means the source has not changed
 * since. We also require the source locale to be unchanged, so that an edit which swaps the source language
 * without altering the bytes (hash still matches) does not let a translation of the old language persist. Any
 * mismatch means the brand edited the source between the triggering read and this write, so we drop the write
 * and let the next view re-translate against the new source.
 */
internal object OnDemandTranslationStalenessGuard {
    fun matchesCurrentSource(
        currentSource: String?,
        currentSourceLocaleKey: LocaleKey?,
        expectedHash: String,
        expectedSourceLocaleKey: LocaleKey,
    ): Boolean {
        if (currentSourceLocaleKey != expectedSourceLocaleKey) return false
        val source = currentSource?.takeIf { it.isNotBlank() } ?: return false
        return TranslationSourceHash.of(source) == expectedHash
    }
}
