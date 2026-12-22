package com.faire.shop_integration.backfill

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.faire.brand.catalog.PriceConversionSetting
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_SHOPIFY_PRICE_SYNC)
internal class FaireBrandPushProductPricesCsvReaderTest {

    private val productToken = Token.generate<PRODUCT>()

    @Test
    fun `isHeaderLine identifies the header row`() {
        assertThat(FaireBrandPushProductPricesCsvReader.isHeaderLine("product_token")).isTrue()
    }

    @Test
    fun `isHeaderLine is case-insensitive on the first cell`() {
        assertThat(
            FaireBrandPushProductPricesCsvReader.isHeaderLine(
                "PRODUCT_TOKEN,use_default_margin,wholesale_percent_to_preserve,retail_percent_to_preserve",
            ),
        ).isTrue()
    }

    @Test
    fun `isHeaderLine returns false for a data row`() {
        assertThat(FaireBrandPushProductPricesCsvReader.isHeaderLine("${productToken.id},true")).isFalse()
    }

    @Test
    fun `parseRow returns product token and useDefaultMargin true`() {
        assertThat(FaireBrandPushProductPricesCsvReader.parseRow("${productToken.id},true"))
            .isEqualTo(
                FaireBrandPushProductPricesCsvReader.ProductPushPricesRow(
                    productToken = productToken,
                    useDefaultMargin = true,
                ),
            )
    }

    @Test
    fun `parseRow returns product token and useDefaultMargin false`() {
        assertThat(FaireBrandPushProductPricesCsvReader.parseRow("${productToken.id},false"))
            .isEqualTo(
                FaireBrandPushProductPricesCsvReader.ProductPushPricesRow(
                    productToken = productToken,
                    useDefaultMargin = false,
                ),
            )
    }

    @Test
    fun `parseRow trims surrounding whitespace`() {
        assertThat(FaireBrandPushProductPricesCsvReader.parseRow(" ${productToken.id} , true "))
            .isEqualTo(
                FaireBrandPushProductPricesCsvReader.ProductPushPricesRow(
                    productToken = productToken,
                    useDefaultMargin = true,
                ),
            )
    }

    @Test
    fun `parseRow returns null for a blank line`() {
        assertThat(FaireBrandPushProductPricesCsvReader.parseRow("   ")).isNull()
    }

    @Test
    fun `parseRow returns null for an invalid product token`() {
        assertThat(FaireBrandPushProductPricesCsvReader.parseRow("not-a-product-token,true")).isNull()
    }

    @Test
    fun `parseRow returns null when use_default_margin is missing`() {
        assertThat(FaireBrandPushProductPricesCsvReader.parseRow(productToken.id)).isNull()
    }

    @Test
    fun `parseRow returns null when use_default_margin is invalid`() {
        assertThat(FaireBrandPushProductPricesCsvReader.parseRow("${productToken.id},maybe")).isNull()
    }

    @Test
    fun `parseRow returns custom margin when both percentages are valid`() {
        assertThat(FaireBrandPushProductPricesCsvReader.parseRow("${productToken.id},false,40,100"))
            .isEqualTo(
                FaireBrandPushProductPricesCsvReader.ProductPushPricesRow(
                    productToken = productToken,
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
        assertThat(FaireBrandPushProductPricesCsvReader.parseRow("${productToken.id},false,,"))
            .isEqualTo(
                FaireBrandPushProductPricesCsvReader.ProductPushPricesRow(
                    productToken = productToken,
                    useDefaultMargin = false,
                ),
            )
    }

    @Test
    fun `parseRow returns null when default margin is combined with custom margin columns`() {
        assertThat(FaireBrandPushProductPricesCsvReader.parseRow("${productToken.id},true,55,100")).isNull()
        assertThat(FaireBrandPushProductPricesCsvReader.parseRow("${productToken.id},true,abc,xyz")).isNull()
    }

    @Test
    fun `parseRow returns null for a partial custom margin pair`() {
        assertThat(FaireBrandPushProductPricesCsvReader.parseRow("${productToken.id},false,40,")).isNull()
        assertThat(FaireBrandPushProductPricesCsvReader.parseRow("${productToken.id},false,,100")).isNull()
    }

    @Test
    fun `parseRow returns null for non-numeric custom margin percentages`() {
        assertThat(FaireBrandPushProductPricesCsvReader.parseRow("${productToken.id},false,abc,100")).isNull()
        assertThat(FaireBrandPushProductPricesCsvReader.parseRow("${productToken.id},false,40,xyz")).isNull()
    }

    @Test
    fun `parseRow returns null for non-positive custom margin percentages`() {
        assertThat(FaireBrandPushProductPricesCsvReader.parseRow("${productToken.id},false,0,100")).isNull()
        assertThat(FaireBrandPushProductPricesCsvReader.parseRow("${productToken.id},false,40,-1")).isNull()
    }

    @Test
    fun `parseRow returns null when custom margin pair has no source of truth percentage`() {
        assertThat(FaireBrandPushProductPricesCsvReader.parseRow("${productToken.id},false,40,50")).isNull()
    }
}
