package com.faire.catalogs.localization.service

import com.faire.catalogs.localization.service.metrics.OnDemandTranslationWriteBackMetric.WriteBackOutcome
import com.faire.common.Token
import com.faire.localization.LocaleKey
import com.faire.localization.TranslationSource
import com.faire.settings.Settings
import com.faire.settings.onDemandDescriptionGptLegLocales

internal object OnDemandTranslationRefinementGate {
    fun isEnabledFor(settings: Settings, entityToken: Token<*>, targetLocaleKey: LocaleKey): Boolean {
        return onDemandDescriptionGptLegLocales(settings, entityToken).any { targetLocaleKey.hasSameLanguageAs(it) }
    }

    fun shouldEnqueueAfterWriteBack(
        settings: Settings,
        entityToken: Token<*>,
        outcome: WriteBackOutcome,
        translationSource: TranslationSource,
        targetLocaleKey: LocaleKey,
    ): Boolean {
        return outcome in PERSISTED_OUTCOMES &&
            translationSource == TranslationSource.AMAZON &&
            isEnabledFor(settings, entityToken, targetLocaleKey)
    }

    private val PERSISTED_OUTCOMES = setOf(
        WriteBackOutcome.WRITTEN,
        WriteBackOutcome.WRITTEN_AFTER_CREATING_LOCALE_ROW,
    )
}
