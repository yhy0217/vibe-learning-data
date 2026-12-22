package com.faire.catalogs.product_listing_quality.real_time_recommendation

import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.LocalizedCategoryExampleFallbacks
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class LocalizedCategoryExampleFallbacksTest {
    @Test
    fun `every supported locale provides at least two usable translation examples`() {
        val supportedLocales = listOf(
            LocaleKey.FRENCH,
            LocaleKey.FRENCH_CA,
            LocaleKey.GERMAN,
            LocaleKey.ITALIAN,
            LocaleKey.SPANISH,
            LocaleKey.DUTCH,
            LocaleKey.PORTUGUESE,
            LocaleKey.SWEDISH,
            LocaleKey.DANISH,
            LocaleKey.POLISH,
        )

        for (locale in supportedLocales) {
            val examples = LocalizedCategoryExampleFallbacks.forLocale(locale)

            assertThat(examples).hasSizeGreaterThanOrEqualTo(2)
            assertThat(examples).allSatisfy { example ->
                assertThat(example.name).isNotBlank()
                assertThat(example.description).isNotBlank()
                assertThat(example.originalLocalizedDescription).isNotNull().isNotBlank()
            }
        }
    }

    @Test
    fun `the default translation source locale provides usable examples`() {
        val examples = LocalizedCategoryExampleFallbacks.forLocale(LocaleKey.DEFAULT_TRANSLATION_SOURCE_LOCALE)

        assertThat(examples).hasSizeGreaterThanOrEqualTo(2)
        assertThat(examples).allSatisfy { example ->
            assertThat(example.name).isNotBlank()
            assertThat(example.description).isNotBlank()
            assertThat(example.originalLocalizedDescription).isNotNull().isNotBlank()
        }
    }

    @Test
    fun `unknown locale returns an empty list`() {
        assertThat(LocalizedCategoryExampleFallbacks.forLocale(LocaleKey.ENGLISH)).isEmpty()
    }
}
