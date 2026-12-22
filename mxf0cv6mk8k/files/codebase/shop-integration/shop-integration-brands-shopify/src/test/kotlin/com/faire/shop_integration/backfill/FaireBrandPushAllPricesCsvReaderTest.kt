package com.faire.shop_integration.backfill

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.faire.brand.catalog.PriceConversionSetting
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_SHOPIFY_PRICE_SYNC)
internal class FaireBrandPushAllPricesCsvReaderTest {

    private val brandToken = Token.generate<BRAND>()

    @Test
    fun `isHeaderLine identifies the header row`() {
        assertThat(FaireBrandPushAllPricesCsvReader.isHeaderLine("brand_token")).isTrue()
    }

    @Test
    fun `isHeaderLine is case-insensitive on the first cell`() {
        assertThat(
            FaireBrandPushAllPricesCsvReader.isHeaderLine(
                "BRAND_TOKEN,use_default_margin,wholesale_percentage_to_preserve,retail_percentage_to_preserve",
            ),
        ).isTrue()
    }

    @Test
    fun `isHeaderLine returns false for a data row`() {
        assertThat(FaireBrandPushAllPricesCsvReader.isHeaderLine("${brandToken.id},true")).isFalse()
    }

    @Test
    fun `parseRow returns brand token and useDefaultMargin true`() {
        assertThat(FaireBrandPushAllPricesCsvReader.parseRow("${brandToken.id},true"))
            .isEqualTo(
                FaireBrandPushAllPricesCsvReader.BrandPushAllPricesRow(
                    brandToken = brandToken,
                    useDefaultMargin = true,
                ),
            )
    }

    @Test
    fun `parseRow returns brand token and useDefaultMargin false`() {
        assertThat(FaireBrandPushAllPricesCsvReader.parseRow("${brandToken.id},false"))
            .isEqualTo(
                FaireBrandPushAllPricesCsvReader.BrandPushAllPricesRow(
                    brandToken = brandToken,
                    useDefaultMargin = false,
                ),
            )
    }

    @Test
    fun `parseRow trims surrounding whitespace`() {
        assertThat(FaireBrandPushAllPricesCsvReader.parseRow(" ${brandToken.id} , true "))
            .isEqualTo(
                FaireBrandPushAllPricesCsvReader.BrandPushAllPricesRow(
                    brandToken = brandToken,
                    useDefaultMargin = true,
                ),
            )
    }

    @Test
    fun `parseRow returns null for a blank line`() {
        assertThat(FaireBrandPushAllPricesCsvReader.parseRow("   ")).isNull()
    }

    @Test
    fun `parseRow returns null for an invalid brand token`() {
        assertThat(FaireBrandPushAllPricesCsvReader.parseRow("not-a-brand-token,true")).isNull()
    }

    @Test
    fun `parseRow returns null when use_default_margin is missing`() {
        assertThat(FaireBrandPushAllPricesCsvReader.parseRow(brandToken.id)).isNull()
    }

    @Test
    fun `parseRow returns null when use_default_margin is invalid`() {
        assertThat(FaireBrandPushAllPricesCsvReader.parseRow("${brandToken.id},maybe")).isNull()
    }

    @Test
    fun `parseRow returns custom margin when both percentages are valid`() {
        assertThat(FaireBrandPushAllPricesCsvReader.parseRow("${brandToken.id},false,40,100"))
            .isEqualTo(
                FaireBrandPushAllPricesCsvReader.BrandPushAllPricesRow(
                    brandToken = brandToken,
                    useDefaultMargin = false,
                    customMarginToPreserve = PriceConversionSetting(
                        retailPricePercentage = 100L,
                        wholesalePricePercentage = 40L,
                    ),
                ),
            )
    }

    @Test
    fun `parseRow allows blank optional custom margin columns`() {
        assertThat(FaireBrandPushAllPricesCsvReader.parseRow("${brandToken.id},false,,"))
            .isEqualTo(
                FaireBrandPushAllPricesCsvReader.BrandPushAllPricesRow(
                    brandToken = brandToken,
                    useDefaultMargin = false,
                ),
            )
    }

    @Test
    fun `parseRow returns null when default margin is combined with custom margin columns`() {
        assertThat(FaireBrandPushAllPricesCsvReader.parseRow("${brandToken.id},true,55,100")).isNull()
        assertThat(FaireBrandPushAllPricesCsvReader.parseRow("${brandToken.id},true,abc,xyz")).isNull()
    }

    @Test
    fun `parseRow returns null for a partial custom margin pair`() {
        assertThat(FaireBrandPushAllPricesCsvReader.parseRow("${brandToken.id},false,40,")).isNull()
        assertThat(FaireBrandPushAllPricesCsvReader.parseRow("${brandToken.id},false,,100")).isNull()
    }

    @Test
    fun `parseRow returns null for non-numeric custom margin percentages`() {
        assertThat(FaireBrandPushAllPricesCsvReader.parseRow("${brandToken.id},false,abc,100")).isNull()
        assertThat(FaireBrandPushAllPricesCsvReader.parseRow("${brandToken.id},false,40,xyz")).isNull()
    }

    @Test
    fun `parseRow returns null for non-positive custom margin percentages`() {
        assertThat(FaireBrandPushAllPricesCsvReader.parseRow("${brandToken.id},false,0,100")).isNull()
        assertThat(FaireBrandPushAllPricesCsvReader.parseRow("${brandToken.id},false,40,-1")).isNull()
    }

    @Test
    fun `parseRow returns null when custom margin pair has no source of truth percentage`() {
        assertThat(FaireBrandPushAllPricesCsvReader.parseRow("${brandToken.id},false,40,50")).isNull()
    }
}
