package com.faire.shop_integration.link.brand.preorder_sync.date

import com.faire.address.Country
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.languages.Language
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.EnumSource

@TagProductArea(ProductArea.PREORDERS)
internal class NumericDateOrderResolverTest {
    @ParameterizedTest
    @CsvSource(
        textBlock = """
            USA, ENG, MONTH_FIRST
            USA, FRA, MONTH_FIRST
            USA,    , MONTH_FIRST
            CAN, FRA, DAY_FIRST
            CAN, ENG, MONTH_FIRST
            CAN,    , MONTH_FIRST
               , DEU, DAY_FIRST
               , ENG, MONTH_FIRST
            JPN, ENG, MONTH_FIRST
            JPN, SPA, DAY_FIRST""",
    )
    fun `resolves the numeric date order from the brand country, then the shop language`(
        country: Country?,
        shopLanguage: Language?,
        expectedOrder: NumericDateOrder,
    ) {
        val order = NumericDateOrderResolver.resolve(BrandLocale(country = country, shopLanguage = shopLanguage))

        assertThat(order).isEqualTo(expectedOrder)
    }

    @ParameterizedTest
    @EnumSource(
        names = [
            "GBR",
            "IRL",
            "AUS",
            "NZL",
            "FRA",
            "DEU",
            "AUT",
            "CHE",
            "LIE",
            "BEL",
            "LUX",
            "NLD",
            "ITA",
            "ESP",
            "PRT",
            "GRC",
            "CYP",
            "MLT",
            "SWE",
            "DNK",
            "NOR",
            "FIN",
            "EST",
            "LVA",
            "POL",
            "CZE",
            "SVK",
            "SVN",
            "HRV",
            "ROU",
            "BGR",
        ],
    )
    fun `reads numeric dates day first for day-first countries whatever the shop language`(country: Country) {
        val order = NumericDateOrderResolver.resolve(BrandLocale(country = country, shopLanguage = Language.ENG))

        assertThat(order).isEqualTo(NumericDateOrder.DAY_FIRST)
    }

    @Test
    fun `reads numeric dates month first when neither the country nor the shop language is known`() {
        assertThat(NumericDateOrderResolver.resolve(BrandLocale.UNKNOWN)).isEqualTo(NumericDateOrder.MONTH_FIRST)
    }
}
