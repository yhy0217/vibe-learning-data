package com.faire.catalogs.localization.service.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit
import com.faire.proto.languages.Language

/**
 * A retry of a failed job shares the key of its first attempt, so it counts as a repeat too. Labels are limited to
 * languages; the full key is logged at debug.
 */
internal object OnDemandTranslationRefinementRepeatMetric :
    LongCounterMetric<OnDemandTranslationRefinementRepeatMetric>(
        MetricDefinition(
            name = "faire.translator.business.on_demand.refinement_repeat_attempt",
            description = """
                Refinement model calls whose entity, field, target locale and source hash already made a model call
                within the last 15 minutes, by source and target language. Includes retries of failed jobs.
            """.trimIndent(),
            unit = MetricUnit.UNIT,
            productArea = ProductArea.TRANSLATIONS,
            labels = listOf(
                Labels.SOURCE_LANGUAGE,
                Labels.TARGET_LANGUAGE,
            ),
        ),
    ) {
    object Labels : MetricLabels<OnDemandTranslationRefinementRepeatMetric>() {
        val SOURCE_LANGUAGE = enumLabel<Language>("source_language")
        val TARGET_LANGUAGE = enumLabel<Language>("target_language")
    }
}
