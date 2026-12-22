package com.faire.layout.translation

import com.faire.address.Country
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.localization.LocaleKey.Companion.ENGLISH
import com.faire.localization.LocaleKey.Companion.FRENCH
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class LayoutMadeInUserTranslationFetcherTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var fetcher: LayoutMadeInUserTranslationFetcher

    @Test
    fun `made-in resolves from Layout's string bundles for the viewer`() {
        val madeIn = fetcher.getUserTranslatedMadeIn(
            madeInCountry = Country.CAN,
            originalLocaleKey = null,
            userLocaleKey = ENGLISH,
        )

        with(madeIn) {
            assertThat(translated).isEqualTo("Made in Canada")
            assertThat(original).isNull()
        }
    }

    @Test
    fun `made-in keeps the brand's original when its language differs from the viewer's`() {
        val madeIn = fetcher.getUserTranslatedMadeIn(
            madeInCountry = Country.CAN,
            originalLocaleKey = FRENCH,
            userLocaleKey = ENGLISH,
        )

        with(madeIn) {
            assertThat(translated).isEqualTo("Made in Canada")
            assertThat(original).isEqualTo("Pays de fabrication\u00A0: Canada")
            assertThat(originalLocaleId).isEqualTo(FRENCH.toLocaleId())
        }
    }
}
