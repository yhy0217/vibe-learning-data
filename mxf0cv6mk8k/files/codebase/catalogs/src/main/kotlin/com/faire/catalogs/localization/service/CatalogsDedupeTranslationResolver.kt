package com.faire.catalogs.localization.service

import com.faire.common.mapToSet
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.localization.TranslationSource
import com.faire.translator.client.LocalTranslationAvailable
import com.faire.translator.client.LocalTranslationResult
import com.faire.translator.client.MachineTranslationIdentifier
import com.faire.translator.client.MachineTranslationRequest
import com.faire.translator.client.NoLocalTranslationAvailable
import com.faire.translator.client.util.FieldIdentifier
import org.joda.time.DateTime

private val logger = Logger.getLogger(ProductArea.TRANSLATIONS)

internal object CatalogsDedupeTranslationResolver {
    data class TranslationProjection(
        val localeKey: LocaleKey,
        val source: TranslationSource,
        val text: String,
        val createdAt: DateTime,
    )

    fun resolve(
        requests: Set<MachineTranslationRequest>,
        segregatedTranslationSources: Set<TranslationSource>,
        loadSiblings: (FieldIdentifier, LocaleKey, Set<LocaleKey>) -> List<TranslationProjection>?,
    ): Map<MachineTranslationIdentifier, LocalTranslationResult> {
        val results = mutableMapOf<MachineTranslationIdentifier, LocalTranslationResult>()
        val requestsByField = requests.groupBy {
            FieldIdentifier.from(it.fieldIdentifier) to it.sourceLocaleKey
        }

        for ((key, fieldRequests) in requestsByField) {
            val (fieldIdentifier, sourceLocaleKey) = key
            if (fieldIdentifier == null) {
                for (request in fieldRequests) {
                    logger.error("No backend field identifier for ${request.fieldIdentifier}")
                    results[request.toMachineTranslationIdentifier()] = NoLocalTranslationAvailable
                }
                continue
            }

            val targetLocaleKeys = fieldRequests.mapToSet { it.targetLocaleKey }
            val siblings = loadSiblings(fieldIdentifier, sourceLocaleKey, targetLocaleKeys)
            if (siblings == null) {
                logger.warn("No source=USER for ${fieldRequests.first().fieldIdentifier}")
            }

            for (request in fieldRequests) {
                results[request.toMachineTranslationIdentifier()] = match(
                    siblings = siblings ?: listOf(),
                    targetLocaleKey = request.targetLocaleKey,
                    requestedSource = request.translationSourceToUse,
                    segregatedTranslationSources = segregatedTranslationSources,
                )
            }
        }

        return results
    }

    internal fun match(
        siblings: List<TranslationProjection>,
        targetLocaleKey: LocaleKey,
        requestedSource: TranslationSource,
        segregatedTranslationSources: Set<TranslationSource>,
    ): LocalTranslationResult {
        val duplicate = siblings.filter { translation ->
            translation.localeKey == targetLocaleKey &&
                (requestedSource !in segregatedTranslationSources || translation.source == requestedSource)
        }.maxByOrNull { it.createdAt }
        return if (duplicate == null) {
            NoLocalTranslationAvailable
        } else {
            // Reuse the duplicate's translated text; keep its source as provenance (the bytes came from that model).
            LocalTranslationAvailable(duplicate.text, duplicate.source)
        }
    }
}
