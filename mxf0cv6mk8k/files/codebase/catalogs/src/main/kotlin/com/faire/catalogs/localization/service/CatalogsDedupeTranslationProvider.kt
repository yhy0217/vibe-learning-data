package com.faire.catalogs.localization.service

import com.faire.catalogs.localization.service.CatalogsDedupeTranslationResolver.TranslationProjection
import com.faire.catalogs.persistence.translations.queries.CatalogTranslationQueries
import com.faire.localization.LocaleKey
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.settings.LocalizationSetting.DEDUPE_TRANSLATION_MAX_CANDIDATES
import com.faire.settings.LocalizationSetting.SEGREGATED_TRANSLATIONSOURCES
import com.faire.settings.Settings
import com.faire.translations.metrics.MachineTranslationDedupeLookupCounter
import com.faire.translations.metrics.MachineTranslationDedupeLookupCounter.Labels.DEDUPE_HIT
import com.faire.translations.metrics.MachineTranslationLabelScope.Labels.TARGET_LANGUAGE
import com.faire.translator.client.LocalTranslationAvailable
import com.faire.translator.client.LocalTranslationProvider
import com.faire.translator.client.LocalTranslationResult
import com.faire.translator.client.MachineTranslationIdentifier
import com.faire.translator.client.MachineTranslationRequest
import com.faire.translator.client.util.FieldIdentifier
import jakarta.inject.Inject

class CatalogsDedupeTranslationProvider @Inject internal constructor(
    private val settings: Settings,
    private val transactor: Transactor,
) : LocalTranslationProvider {

    override fun priority(): Int = 1

    override fun getLocalTranslations(
        requests: Set<MachineTranslationRequest>,
    ): Map<MachineTranslationIdentifier, LocalTranslationResult> {
        val segregatedTranslationSources = settings.get(SEGREGATED_TRANSLATIONSOURCES)
        val maxCandidates = settings.get(DEDUPE_TRANSLATION_MAX_CANDIDATES)
        val results = transactor.callPrimaryReadOnly { session ->
            CatalogsDedupeTranslationResolver.resolve(
                requests = requests,
                segregatedTranslationSources = segregatedTranslationSources,
                loadSiblings = { fieldIdentifier, sourceLocaleKey, targetLocaleKeys ->
                    loadSiblings(session, fieldIdentifier, sourceLocaleKey, targetLocaleKeys, maxCandidates)
                },
            )
        }
        recordDedupeLookups(results)
        return results
    }

    private fun recordDedupeLookups(results: Map<MachineTranslationIdentifier, LocalTranslationResult>) {
        val countsByLabels = results.entries
            .groupingBy { it.key.targetLocaleKey.language to (it.value is LocalTranslationAvailable) }
            .eachCount()

        for ((labels, count) in countsByLabels) {
            val (language, reused) = labels
            MachineTranslationDedupeLookupCounter.record(
                count,
                TARGET_LANGUAGE withValue language,
                DEDUPE_HIT withValue reused,
            )
        }
    }

    private fun loadSiblings(
        session: ReadSession,
        fieldIdentifier: FieldIdentifier,
        sourceLocaleKey: LocaleKey,
        targetLocaleKeys: Set<LocaleKey>,
        maxCandidates: Int,
    ): List<TranslationProjection>? {
        val dbUserSourceTranslation = CatalogTranslationQueries.singleOrNullByFieldIdentifierAndLocale(
            session = session,
            fieldIdentifier = fieldIdentifier,
            localeKey = sourceLocaleKey,
        ) ?: return null

        return CatalogTranslationQueries.getReusableTranslations(
            session = session,
            dbTranslation = dbUserSourceTranslation,
            maxCandidates = maxCandidates,
            targetLocaleKeys = targetLocaleKeys,
        )
            .sortedByDescending { it.createdAt }
            .distinctBy { it.localeKey to it.source }
            .map { TranslationProjection(it.localeKey, it.source, it.text, it.createdAt) }
    }
}
