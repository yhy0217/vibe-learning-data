package com.faire.catalogs.products.localization

import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.products.localization.jobs.DynamoKickStartProductLocalizationJob
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.localization.LocalizableStringExtractor
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.DynamoLocalizableWriter
import com.faire.persistence.Transactor
import com.faire.translator.client.TranslationClient
import com.faire.translator.client.TranslationFanoutRequest
import com.faire.translator.client.util.TargetLocaleSetProvider
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Builds translation requests for a freshly-published product and its customizations and pushes
 * them directly to [TranslationClient]. Bypasses the Hibernate entity listener entirely so no
 * `session.update` is needed — the entity isn't modified, so its `@Version` isn't bumped and
 * downstream listeners (search index, change history, product event emission) don't fire on what
 * is logically just a "request translations" signal.
 *
 * This handler publishes fan-out requests for all annotated fields on first publish. The translator
 * service recovers source content and source locale server-side from the canonical `source = USER`
 * row written by [com.faire.translator.client.entity_listeners.LocalizationUpdateListener].
 */
@TagProductArea(ProductArea.TRANSLATIONS)
@Singleton
internal class DynamoKickStartProductLocalizationJobHandler @Inject constructor(
    private val transactor: Transactor,
    private val extractor: LocalizableStringExtractor,
    private val targetLocaleSetProvider: TargetLocaleSetProvider,
    private val translationClient: TranslationClient,
) : JobHandler<DynamoKickStartProductLocalizationJob> {
    override fun handle(job: DynamoKickStartProductLocalizationJob): JobRun {
        transactor.callPrimary { session ->
            val product = ProductQueries.findByToken(session, job.productToken)
            requestTranslationsFor(product)
            for (customization in product.getCustomizationsIncludingInactive()) {
                requestTranslationsFor(customization)
                for (allowedValue in customization.allAllowedValues) {
                    requestTranslationsFor(allowedValue)
                }
            }
        }
        return JobRun.done()
    }

    private fun requestTranslationsFor(entity: DynamoLocalizableWriter) {
        if (!entity.shouldBeTranslated()) return
        val metadata = extractor.getFieldMetadata(entity::class)
        if (metadata.isEmpty()) return

        val identifiers = extractor.extract(entity)
        val updateEntries = identifiers.entries.toList()
        if (updateEntries.isEmpty()) return

        val requests = updateEntries.mapNotNull { (stringId, _) ->
            val targetLocaleKeys = targetLocaleSetProvider.getLocaleKeysToTranslateTo(entity, stringId.field)
            if (targetLocaleKeys.isEmpty()) return@mapNotNull null
            TranslationFanoutRequest(
                localizableStringId = stringId,
                sourceVersion = entity.version,
                targetLocaleKeys = targetLocaleKeys.toList(),
                targetTranslationSource = null,
            )
        }
        if (requests.isEmpty()) return
        translationClient.enqueueTranslationsForLocales(requests)
    }
}
