package com.faire.catalogs.localization.service.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit
import com.faire.localization.TranslationSource
import com.faire.proto.languages.Language

/**
 * Why an on-demand machine translation produced at page load did or did not get persisted.
 *
 * Every outcome other than [WriteBackOutcome.WRITTEN] and [WriteBackOutcome.WRITTEN_AFTER_CREATING_LOCALE_ROW] means
 * the next view of that entity pays for the same vendor call again, so the ratio between them is the difference
 * between a one-time translation cost and an unbounded one.
 * Most of these paths were previously silent returns, which made a permanent re-translation loop indistinguishable
 * from ordinary first-view traffic without a database query.
 */
internal object OnDemandTranslationWriteBackMetric : LongCounterMetric<OnDemandTranslationWriteBackMetric>(
    MetricDefinition(
        name = "faire.translator.business.on_demand.write_back",
        description = "Outcomes of persisting an on-demand machine translation, by target language. " +
            "WRITTEN: the translation was persisted, so future views serve it for free. " +
            "WRITTEN_AFTER_CREATING_LOCALE_ROW: the same, and the target locale row had to be created first. " +
            "Every SKIPPED_* outcome means nothing was persisted and the next view will re-translate.",
        unit = MetricUnit.UNIT,
        productArea = ProductArea.TRANSLATIONS,
        labels = listOf(
            Labels.OUTCOME,
            Labels.TARGET_LANGUAGE,
            Labels.TRANSLATION_SOURCE,
        ),
    ),
) {
    enum class WriteBackOutcome {
        WRITTEN,

        /** The translation was persisted, and the write-back first had to create the missing target locale row. */
        WRITTEN_AFTER_CREATING_LOCALE_ROW,

        /**
         * The entity has no localized-data row for the target locale and the write-back could not create one
         * (the product does not target that locale, e.g. unpublished or E2E, it has no source-locale row, or machine
         * translations cannot be requested for it). The write-back normally creates the row through the standard
         * new-locale pipeline, so any remaining count here re-translates on every view.
         */
        SKIPPED_NO_LOCALE_ROW,

        /** The source text or its locale changed between the triggering read and this write. */
        SKIPPED_SOURCE_CHANGED,

        /** The target already holds a user-authored translation, which machine translation must never overwrite. */
        SKIPPED_USER_OWNED_TARGET,

        /** The target's existing translation source is not eligible to be replaced by machine translation. */
        SKIPPED_INELIGIBLE_TARGET_SOURCE,

        /** The target already holds an up-to-date GPT translation, which an Amazon translation must never replace. */
        SKIPPED_AMAZON_OVER_GPT,

        /** The entity no longer exists. */
        SKIPPED_ENTITY_NOT_FOUND,

        /** The event carried an entity token that could not be parsed. */
        SKIPPED_INVALID_ENTITY_TOKEN,

        /** The event was for a field the write-back does not know how to persist. */
        SKIPPED_UNSUPPORTED_FIELD,
    }

    object Labels : MetricLabels<OnDemandTranslationWriteBackMetric>() {
        val OUTCOME = enumLabel<WriteBackOutcome>("outcome")
        val TARGET_LANGUAGE = enumLabel<Language>("target_language")
        val TRANSLATION_SOURCE = enumLabel<TranslationSource>("translation_source")
    }
}
