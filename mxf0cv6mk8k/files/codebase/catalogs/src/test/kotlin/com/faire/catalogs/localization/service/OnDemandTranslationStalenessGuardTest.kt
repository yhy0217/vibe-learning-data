package com.faire.catalogs.localization.service

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.localization.TranslationSourceHash
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.TRANSLATIONS)
internal class OnDemandTranslationStalenessGuardTest {
    private val source = "A hand-poured soy candle."
    private val hash = TranslationSourceHash.of(source)
    private val sourceLocaleKey = LocaleKey.ENGLISH

    @Test
    fun `matches when the current source and locale still match the expected values`() {
        assertThat(matches(source, sourceLocaleKey)).isTrue()
    }

    @Test
    fun `does not match when the source text has changed`() {
        assertThat(matches("Edited description", sourceLocaleKey)).isFalse()
    }

    @Test
    fun `does not match when the source locale has changed`() {
        assertThat(matches(source, LocaleKey.FRENCH)).isFalse()
    }

    @Test
    fun `does not match when the current source is null or blank`() {
        assertThat(matches(null, sourceLocaleKey)).isFalse()
        assertThat(matches("   ", sourceLocaleKey)).isFalse()
    }

    private fun matches(currentSource: String?, currentSourceLocaleKey: LocaleKey?): Boolean {
        return OnDemandTranslationStalenessGuard.matchesCurrentSource(
            currentSource = currentSource,
            currentSourceLocaleKey = currentSourceLocaleKey,
            expectedHash = hash,
            expectedSourceLocaleKey = sourceLocaleKey,
        )
    }
}
