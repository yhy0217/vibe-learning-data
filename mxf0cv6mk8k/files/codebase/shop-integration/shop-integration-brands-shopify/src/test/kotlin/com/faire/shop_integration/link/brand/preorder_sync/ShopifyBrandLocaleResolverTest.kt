package com.faire.shop_integration.link.brand.preorder_sync

import com.faire.address.Country
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.languages.Language
import com.faire.shop_integration.link.brand.preorder_sync.date.BrandLocale
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

@TagProductArea(ProductArea.PREORDERS)
internal class ShopifyBrandLocaleResolverTest {
    @ParameterizedTest
    @CsvSource("GBR", "GB", "gbr")
    fun `reads the brand country from an alpha-3 or alpha-2 code`(brandCountryCode: String) {
        val brandLocale = ShopifyBrandLocaleResolver.resolve(brandCountryCode = brandCountryCode, shopLocale = null)

        assertThat(brandLocale.country).isEqualTo(Country.GBR)
    }

    @Test
    fun `leaves the brand country unknown for an unknown code`() {
        val brandLocale = ShopifyBrandLocaleResolver.resolve(brandCountryCode = "XYZW", shopLocale = null)

        assertThat(brandLocale.country).isNull()
    }

    @ParameterizedTest
    @CsvSource("fr, FRA", "fr-CA, FRA", "pt-BR, POR", "en, ENG")
    fun `reads the shop language from the shop locale, ignoring its region`(shopLocale: String, language: Language) {
        val brandLocale = ShopifyBrandLocaleResolver.resolve(brandCountryCode = null, shopLocale = shopLocale)

        assertThat(brandLocale.shopLanguage).isEqualTo(language)
    }

    @Test
    fun `leaves the shop language unknown for an unknown locale`() {
        val brandLocale = ShopifyBrandLocaleResolver.resolve(brandCountryCode = null, shopLocale = "xx")

        assertThat(brandLocale.shopLanguage).isNull()
    }

    @Test
    fun `is unknown when neither the country nor the locale is known`() {
        assertThat(ShopifyBrandLocaleResolver.resolve(brandCountryCode = null, shopLocale = null))
            .isEqualTo(BrandLocale.UNKNOWN)
    }
}
