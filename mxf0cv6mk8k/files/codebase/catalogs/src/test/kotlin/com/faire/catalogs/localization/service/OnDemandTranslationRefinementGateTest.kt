package com.faire.catalogs.localization.service

import com.faire.catalogs.localization.service.metrics.OnDemandTranslationWriteBackMetric.WriteBackOutcome
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.localization.TranslationSource
import com.faire.settings.FakeSettings
import com.faire.settings.LocalizationSetting
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.TRANSLATIONS)
internal class OnDemandTranslationRefinementGateTest {
    private lateinit var settings: FakeSettings
    private val productToken = Token.generate<PRODUCT>()

    @BeforeEach
    fun setUp() {
        settings = FakeSettings.create(definitions = setOf(LocalizationSetting))
        enable(onDemand = setOf(LocaleKey.POLISH, LocaleKey.FRENCH), gptLeg = setOf(LocaleKey.POLISH))
    }

    @Test
    fun `is enabled for a locale with the GPT leg on`() {
        assertThat(OnDemandTranslationRefinementGate.isEnabledFor(settings, productToken, LocaleKey.POLISH)).isTrue()
    }

    @Test
    fun `is disabled for a locale served on demand without the GPT leg`() {
        assertThat(OnDemandTranslationRefinementGate.isEnabledFor(settings, productToken, LocaleKey.FRENCH)).isFalse()
    }

    @Test
    fun `is enabled for a GPT leg locale that is not in the global on-demand set`() {
        enable(onDemand = setOf(LocaleKey.FRENCH), gptLeg = setOf(LocaleKey.POLISH))

        assertThat(OnDemandTranslationRefinementGate.isEnabledFor(settings, productToken, LocaleKey.POLISH)).isTrue()
        assertThat(OnDemandTranslationRefinementGate.isEnabledFor(settings, productToken, LocaleKey.FRENCH)).isFalse()
    }

    @Test
    fun `is disabled when no locale has the GPT leg on`() {
        enable(onDemand = setOf(LocaleKey.POLISH), gptLeg = setOf())

        assertThat(OnDemandTranslationRefinementGate.isEnabledFor(settings, productToken, LocaleKey.POLISH)).isFalse()
    }

    @Test
    fun `enqueues after an Amazon write to an existing locale row`() {
        assertThat(shouldEnqueue(WriteBackOutcome.WRITTEN)).isTrue()
    }

    @Test
    fun `enqueues after an Amazon write that created the target locale row`() {
        assertThat(shouldEnqueue(WriteBackOutcome.WRITTEN_AFTER_CREATING_LOCALE_ROW)).isTrue()
    }

    @Test
    fun `does not enqueue when nothing was persisted`() {
        val skipped = WriteBackOutcome.entries.filterNot {
            it == WriteBackOutcome.WRITTEN || it == WriteBackOutcome.WRITTEN_AFTER_CREATING_LOCALE_ROW
        }

        assertThat(skipped).isNotEmpty()
        assertThat(skipped.filter { shouldEnqueue(it) }).isEmpty()
    }

    @Test
    fun `does not enqueue after a write that is not from Amazon`() {
        assertThat(shouldEnqueue(WriteBackOutcome.WRITTEN, TranslationSource.GPT5_MINI)).isFalse()
        assertThat(shouldEnqueue(WriteBackOutcome.WRITTEN_AFTER_CREATING_LOCALE_ROW, TranslationSource.GPT5_MINI))
            .isFalse()
    }

    @Test
    fun `does not enqueue for either written outcome when the locale gate is closed`() {
        assertThat(shouldEnqueue(WriteBackOutcome.WRITTEN, targetLocaleKey = LocaleKey.FRENCH)).isFalse()
        assertThat(
            shouldEnqueue(WriteBackOutcome.WRITTEN_AFTER_CREATING_LOCALE_ROW, targetLocaleKey = LocaleKey.FRENCH),
        ).isFalse()
    }

    @Test
    fun `Danish GPT leg runs only for products with Danish in the GPT leg setting`() {
        enable(onDemand = setOf(LocaleKey.POLISH), gptLeg = setOf(LocaleKey.DANISH))
        assertThat(OnDemandTranslationRefinementGate.isEnabledFor(settings, productToken, LocaleKey.DANISH)).isTrue()
        assertThat(shouldEnqueue(WriteBackOutcome.WRITTEN, targetLocaleKey = LocaleKey.DANISH)).isTrue()

        enable(onDemand = setOf(LocaleKey.POLISH, LocaleKey.DANISH), gptLeg = setOf())
        assertThat(OnDemandTranslationRefinementGate.isEnabledFor(settings, productToken, LocaleKey.DANISH)).isFalse()
        assertThat(shouldEnqueue(WriteBackOutcome.WRITTEN, targetLocaleKey = LocaleKey.DANISH)).isFalse()
    }

    @Test
    fun `the GPT leg never runs for a non-product entity`() {
        val brandToken = Token.generate<BRAND>()

        assertThat(OnDemandTranslationRefinementGate.isEnabledFor(settings, brandToken, LocaleKey.POLISH)).isFalse()
    }

    private fun shouldEnqueue(
        outcome: WriteBackOutcome,
        translationSource: TranslationSource = TranslationSource.AMAZON,
        targetLocaleKey: LocaleKey = LocaleKey.POLISH,
    ): Boolean {
        return OnDemandTranslationRefinementGate.shouldEnqueueAfterWriteBack(
            settings = settings,
            entityToken = productToken,
            outcome = outcome,
            translationSource = translationSource,
            targetLocaleKey = targetLocaleKey,
        )
    }

    private fun enable(onDemand: Set<LocaleKey>, gptLeg: Set<LocaleKey>) {
        settings.writeSingleValue(
            setting = LocalizationSetting.ON_DEMAND_DESCRIPTION_LOCALES,
            value = onDemand.mapToSet { it.toLocaleId() },
        )
        settings.writeSingleValue(
            setting = LocalizationSetting.ON_DEMAND_DESCRIPTION_TWO_STEP_LOCALES,
            value = gptLeg.mapToSet { it.toLocaleId() },
        )
    }
}
