package com.faire.catalogs.localization.service.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit
import com.faire.proto.languages.Language

/**
 * Outcomes of the refinement pass of two-step on-demand translation, which replaces a stored Amazon translation
 * with a higher-quality model translation of the full source text.
 *
 * Only [TranslationRefinementOutcome.TRANSLATED] and [TranslationRefinementOutcome.FAILED] paid for a model call.
 * Every SKIPPED_* outcome was decided before calling the model.
 */
internal object OnDemandTranslationRefinementMetric : LongCounterMetric<OnDemandTranslationRefinementMetric>(
    MetricDefinition(
        name = "faire.translator.business.on_demand.refinement",
        description = "Outcomes of the refinement pass of two-step on-demand translation, by target language. " +
            "TRANSLATED: the model returned a translation, which was handed to the guarded on-demand write. " +
            "FAILED: the model returned no translation and the job will retry. " +
            "SKIPPED_*: the model was not called.",
        unit = MetricUnit.UNIT,
        productArea = ProductArea.TRANSLATIONS,
        labels = listOf(
            Labels.OUTCOME,
            Labels.TARGET_LANGUAGE,
        ),
    ),
) {
    enum class TranslationRefinementOutcome {
        TRANSLATED,

        /** The model returned an error or an empty translation. The job retries until its queue dead-letters it. */
        FAILED,

        /** The source text or its locale changed since the Amazon translation was produced. */
        SKIPPED_SOURCE_CHANGED,

        /** The refinement was turned off for the target locale after the job was enqueued. */
        SKIPPED_LOCALE_NOT_ENABLED,

        /** The entity no longer exists. */
        SKIPPED_ENTITY_NOT_FOUND,

        /** The job carried an entity token that could not be parsed. */
        SKIPPED_INVALID_ENTITY_TOKEN,

        /** The job was for a field the refinement does not translate. */
        SKIPPED_UNSUPPORTED_FIELD,
    }

    object Labels : MetricLabels<OnDemandTranslationRefinementMetric>() {
        val OUTCOME = enumLabel<TranslationRefinementOutcome>("outcome")
        val TARGET_LANGUAGE = enumLabel<Language>("target_language")
    }
}
