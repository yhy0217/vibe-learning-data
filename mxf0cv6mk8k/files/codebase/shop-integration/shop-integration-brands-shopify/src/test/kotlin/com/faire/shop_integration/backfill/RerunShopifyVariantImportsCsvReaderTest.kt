package com.faire.shop_integration.backfill

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.shop_integration.backfill.RerunShopifyVariantImportsCsvReader.VariantImportRow
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

@TagProductArea(ProductArea.BRAND_SHOPIFY_VARIANT_IMPORT)
internal class RerunShopifyVariantImportsCsvReaderTest {

    private val brandLinkToken = Token.generate<RETAILER_POS_BRAND_LINK>()

    @ParameterizedTest
    @ValueSource(strings = ["brand_link_token,pos_product_id", "BRAND_LINK_TOKEN,pos_product_id"])
    fun `isHeaderLine identifies the header row`(line: String) {
        assertThat(RerunShopifyVariantImportsCsvReader.isHeaderLine(line)).isTrue()
    }

    @Test
    fun `isHeaderLine returns false for a data row`() {
        assertThat(RerunShopifyVariantImportsCsvReader.isHeaderLine("${brandLinkToken.id},400193931")).isFalse()
    }

    @Test
    fun `parseRow reads the brand link token and POS product id`() {
        assertThat(RerunShopifyVariantImportsCsvReader.parseRow(" ${brandLinkToken.id} , 400193931 "))
            .isEqualTo(VariantImportRow(brandLinkToken = brandLinkToken, posProductId = Id.of(400193931)))
    }

    @Test
    fun `parseRow returns null for invalid rows`() {
        val invalidLines = listOf(
            "   ",
            "not_a_token,400193931",
            brandLinkToken.id,
            "${brandLinkToken.id},400193931,extra",
            "${brandLinkToken.id},abc",
            "${brandLinkToken.id},0",
            "${brandLinkToken.id},-5",
            "${brandLinkToken.id},",
        )
        for (line in invalidLines) {
            assertThat(RerunShopifyVariantImportsCsvReader.parseRow(line)).`as`(line).isNull()
        }
    }
}
