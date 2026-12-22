package com.faire.shop_integration.backfill

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ENTITY_RESOLUTION_REQUEST
import com.faire.common.TokenType.BRAND_ENTITY_RESOLUTION_REQUEST_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.backfill.EntityResolutionRequestOptionsCsvParser.RejectionReason
import com.faire.shop_integration.backfill.EntityResolutionRequestOptionsCsvParser.RequestOptionRow
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class EntityResolutionRequestOptionsCsvParserTest {

    private val optionToken = Token.generate<BRAND_ENTITY_RESOLUTION_REQUEST_OPTION>()
    private val requestToken = Token.generate<BRAND_ENTITY_RESOLUTION_REQUEST>()

    @Test
    fun `parses every column`() {
        assertThat(EntityResolutionRequestOptionsCsvParser.parseColumns(row()))
            .isEqualTo(
                EntityResolutionCsvParseResult.Parsed(
                    RequestOptionRow(token = optionToken, requestToken = requestToken, shopifyVariantId = 44_000_000_001L),
                ),
            )
    }

    @Test
    fun `rejects the wrong number of columns`() {
        assertRejected(listOf(optionToken.id, requestToken.id), RejectionReason.UNEXPECTED_COLUMN_COUNT)
    }

    @Test
    fun `rejects a token of another type`() {
        assertRejected(row(token = requestToken.id), RejectionReason.INVALID_TOKEN)
    }

    @Test
    fun `rejects a request token of another type`() {
        assertRejected(row(requestToken = optionToken.id), RejectionReason.INVALID_REQUEST_TOKEN)
    }

    @ParameterizedTest
    @ValueSource(strings = ["", "0", "-5", "abc", "gid://shopify/ProductVariant/1"])
    fun `rejects a variant id that is not a positive integer`(variantId: String) {
        assertRejected(row(shopifyVariantId = variantId), RejectionReason.INVALID_SHOPIFY_VARIANT_ID)
    }

    private fun row(
        token: String = optionToken.id,
        requestToken: String = this.requestToken.id,
        shopifyVariantId: String = "44000000001",
    ) = listOf(token, requestToken, shopifyVariantId)

    private fun assertRejected(columns: List<String>, reason: RejectionReason) {
        assertThat(EntityResolutionRequestOptionsCsvParser.parseColumns(columns))
            .isEqualTo(EntityResolutionCsvParseResult.Rejected(reason))
    }
}
