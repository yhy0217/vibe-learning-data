package com.faire.catalogs.localization.service

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.TranslationSource
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.TRANSLATIONS)
internal class CatalogTranslationOverrideSourceValidatorTest {
    @Test
    fun `canOverrideSource returns false for USER source and true otherwise`() {
        assertThat(CatalogTranslationOverrideSourceValidator.canOverrideSource(TranslationSource.USER)).isFalse()
        assertThat(CatalogTranslationOverrideSourceValidator.canOverrideSource(TranslationSource.AMAZON)).isTrue()
        assertThat(CatalogTranslationOverrideSourceValidator.canOverrideSource(TranslationSource.OVERRIDE)).isTrue()
    }

    @Test
    fun `requireCanOverrideSource throws for USER source`() {
        assertThatThrownBy {
            CatalogTranslationOverrideSourceValidator.requireCanOverrideSource(
                source = TranslationSource.USER,
                translationId = 42L,
            )
        }.isInstanceOf(IllegalArgumentException::class.java)
            .hasMessageContaining("Cannot override USER source translation")
            .hasMessageContaining("42")
    }

    @Test
    fun `requireCanOverrideSource allows machine translation sources`() {
        assertThatCode {
            CatalogTranslationOverrideSourceValidator.requireCanOverrideSource(
                source = TranslationSource.AMAZON,
                translationId = 1L,
            )
        }.doesNotThrowAnyException()

        assertThatCode {
            CatalogTranslationOverrideSourceValidator.requireCanOverrideSource(
                source = TranslationSource.FAKE,
                translationId = 2L,
            )
        }.doesNotThrowAnyException()
    }
}
