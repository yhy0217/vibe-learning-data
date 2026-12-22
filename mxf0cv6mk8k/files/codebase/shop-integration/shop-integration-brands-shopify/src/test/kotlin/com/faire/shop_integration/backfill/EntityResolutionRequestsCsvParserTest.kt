package com.faire.shop_integration.backfill

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ENTITY_RESOLUTION_REQUEST
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.backfill.EntityResolutionRequestsCsvParser.RejectionReason
import com.faire.shop_integration.backfill.EntityResolutionRequestsCsvParser.RequestRow
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class EntityResolutionRequestsCsvParserTest {

    private val requestToken = Token.generate<BRAND_ENTITY_RESOLUTION_REQUEST>()
    private val brandLinkToken = Token.generate<RETAILER_POS_BRAND_LINK>()

    @Test
    fun `parses every column`() {
        val result = EntityResolutionRequestsCsvParser.parseColumns(
            row(scheduledAt = "2026-11-13T15:30:00.123Z", shopifyOptionCount = "4", faireOptionCount = "7"),
        )

        assertThat(result).isEqualTo(
            EntityResolutionCsvParseResult.Parsed(
                RequestRow(
                    token = requestToken,
                    brandLinkToken = brandLinkToken,
                    scheduledAt = DateTime(2026, 11, 13, 15, 30, 0, 123, DateTimeZone.UTC),
                    shopifyOptionCount = 4,
                    faireOptionCount = 7,
                ),
            ),
        )
    }

    @Test
    fun `converts an offset scheduled time to UTC`() {
        val result = EntityResolutionRequestsCsvParser.parseColumns(row(scheduledAt = "2026-11-13T10:30:00-05:00"))

        val scheduledAt = (result as EntityResolutionCsvParseResult.Parsed).row.scheduledAt
        assertThat(scheduledAt).isEqualTo(DateTime(2026, 11, 13, 15, 30, DateTimeZone.UTC))
    }

    @Test
    fun `rejects the wrong number of columns`() {
        assertRejected(listOf(requestToken.id, brandLinkToken.id), RejectionReason.UNEXPECTED_COLUMN_COUNT)
    }

    @Test
    fun `rejects a token of another type`() {
        assertRejected(row(token = brandLinkToken.id), RejectionReason.INVALID_TOKEN)
    }

    @Test
    fun `rejects a brand link token of another type`() {
        assertRejected(row(brandLinkToken = requestToken.id), RejectionReason.INVALID_BRAND_LINK_TOKEN)
    }

    @ParameterizedTest
    @ValueSource(strings = ["", "2026-11-13", "2026-11-13T15:30:00", "yesterday"])
    fun `rejects a scheduled time without a full UTC instant`(scheduledAt: String) {
        assertRejected(row(scheduledAt = scheduledAt), RejectionReason.INVALID_SCHEDULED_AT)
    }

    @ParameterizedTest
    @ValueSource(strings = ["-1", "1.5", "abc", ""])
    fun `rejects a bad shopify option count`(count: String) {
        assertRejected(row(shopifyOptionCount = count), RejectionReason.INVALID_SHOPIFY_OPTION_COUNT)
    }

    @ParameterizedTest
    @ValueSource(strings = ["-1", "1.5", "abc", ""])
    fun `rejects a bad faire option count`(count: String) {
        assertRejected(row(faireOptionCount = count), RejectionReason.INVALID_FAIRE_OPTION_COUNT)
    }

    private fun row(
        token: String = requestToken.id,
        brandLinkToken: String = this.brandLinkToken.id,
        scheduledAt: String = "2026-11-13T15:30:00Z",
        shopifyOptionCount: String = "1",
        faireOptionCount: String = "1",
    ) = listOf(token, brandLinkToken, scheduledAt, shopifyOptionCount, faireOptionCount)

    private fun assertRejected(columns: List<String>, reason: RejectionReason) {
        assertThat(EntityResolutionRequestsCsvParser.parseColumns(columns))
            .isEqualTo(EntityResolutionCsvParseResult.Rejected(reason))
    }
}
