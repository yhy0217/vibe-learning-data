package com.faire.shop_integration.backfill

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.toId
import com.faire.shop_integration.backfill.RepublishIncidentUnlistedProductsCsvReader.IncidentUnlistedProductRow
import com.faire.shop_integration.backfill.RepublishIncidentUnlistedProductsCsvReader.ParseResult
import com.faire.shop_integration.backfill.RepublishIncidentUnlistedProductsCsvReader.RowRejectionReason.INVALID_POS_LINK_TOKEN
import com.faire.shop_integration.backfill.RepublishIncidentUnlistedProductsCsvReader.RowRejectionReason.INVALID_POS_PRODUCT_ID
import com.faire.shop_integration.backfill.RepublishIncidentUnlistedProductsCsvReader.RowRejectionReason.INVALID_PRODUCT_TOKEN
import com.faire.shop_integration.backfill.RepublishIncidentUnlistedProductsCsvReader.RowRejectionReason.UNEXPECTED_COLUMN_COUNT
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_STATUS_SYNC)
internal class RepublishIncidentUnlistedProductsCsvReaderTest {
    private val productToken = Token.generate<PRODUCT>()
    private val posLinkToken = Token.generate<RETAILER_POS_LINK>()
    private val posProductId = 42L.toId<DbPosProduct>()

    @Test
    fun `isHeaderLine identifies the header row`() {
        assertThat(RepublishIncidentUnlistedProductsCsvReader.isHeaderLine("brand_token")).isTrue()
    }

    @Test
    fun `isHeaderLine is case-insensitive on the first cell`() {
        assertThat(
            RepublishIncidentUnlistedProductsCsvReader.isHeaderLine(
                "BRAND_TOKEN,product_token,pos_link_token,pos_product_id,shopify_product_id,import_as",
            ),
        ).isTrue()
    }

    @Test
    fun `isHeaderLine returns false for a data row`() {
        assertThat(RepublishIncidentUnlistedProductsCsvReader.isHeaderLine(wellFormedRow())).isFalse()
    }

    @Test
    fun `parseRow returns tokens and pos product id for a well-formed row`() {
        assertThat(RepublishIncidentUnlistedProductsCsvReader.parseRow(wellFormedRow()))
            .isEqualTo(
                ParseResult.Parsed(
                    IncidentUnlistedProductRow(
                        productToken = productToken,
                        posLinkToken = posLinkToken,
                        posProductId = posProductId,
                    ),
                ),
            )
    }

    @Test
    fun `parseRow trims surrounding whitespace`() {
        assertThat(RepublishIncidentUnlistedProductsCsvReader.parseRow(" b_brand , ${productToken.id} , ${posLinkToken.id} , 42 "))
            .isEqualTo(
                ParseResult.Parsed(
                    IncidentUnlistedProductRow(
                        productToken = productToken,
                        posLinkToken = posLinkToken,
                        posProductId = posProductId,
                    ),
                ),
            )
    }

    @Test
    fun `parseRow rejects a blank line`() {
        assertThat(RepublishIncidentUnlistedProductsCsvReader.parseRow("   ")).isEqualTo(ParseResult.Rejected(UNEXPECTED_COLUMN_COUNT))
    }

    @Test
    fun `parseRow rejects a malformed row with too few columns`() {
        assertThat(RepublishIncidentUnlistedProductsCsvReader.parseRow("${productToken.id},${posLinkToken.id}"))
            .isEqualTo(ParseResult.Rejected(UNEXPECTED_COLUMN_COUNT))
    }

    @Test
    fun `parseRow rejects an invalid product token`() {
        assertThat(RepublishIncidentUnlistedProductsCsvReader.parseRow("b_brand,not-a-product-token,${posLinkToken.id},42"))
            .isEqualTo(ParseResult.Rejected(INVALID_PRODUCT_TOKEN))
    }

    @Test
    fun `parseRow rejects an invalid pos link token`() {
        assertThat(RepublishIncidentUnlistedProductsCsvReader.parseRow("b_brand,${productToken.id},not-a-pos-link,42"))
            .isEqualTo(ParseResult.Rejected(INVALID_POS_LINK_TOKEN))
    }

    @Test
    fun `parseRow rejects a non-numeric pos product id`() {
        assertThat(RepublishIncidentUnlistedProductsCsvReader.parseRow("b_brand,${productToken.id},${posLinkToken.id},abc"))
            .isEqualTo(ParseResult.Rejected(INVALID_POS_PRODUCT_ID))
    }

    private fun wellFormedRow(): String {
        return "b_brand,${productToken.id},${posLinkToken.id},42,gid://shopify/Product/1,PUBLISHED"
    }
}
