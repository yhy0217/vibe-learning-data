package com.faire.shop_integration.backfill

import com.faire.api.common.isTokenOf
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ENTITY_RESOLUTION_REQUEST
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.common.toDateTime
import com.faire.common.toToken
import com.faire.shop_integration.backfill.EntityResolutionCsvParseResult.Rejected
import org.joda.time.DateTime
import java.time.Instant

internal object EntityResolutionRequestsCsvParser {
    private const val TOKEN_INDEX = 0
    private const val BRAND_LINK_TOKEN_INDEX = 1
    private const val SCHEDULED_AT_INDEX = 2
    private const val SHOPIFY_OPTION_COUNT_INDEX = 3
    private const val FAIRE_OPTION_COUNT_INDEX = 4
    private const val COLUMN_COUNT = 5

    data class RequestRow(
        val token: Token<BRAND_ENTITY_RESOLUTION_REQUEST>,
        val brandLinkToken: Token<RETAILER_POS_BRAND_LINK>,
        val scheduledAt: DateTime,
        val shopifyOptionCount: Int,
        val faireOptionCount: Int,
    )

    enum class RejectionReason {
        UNEXPECTED_COLUMN_COUNT,
        INVALID_TOKEN,
        INVALID_BRAND_LINK_TOKEN,
        INVALID_SCHEDULED_AT,
        INVALID_SHOPIFY_OPTION_COUNT,
        INVALID_FAIRE_OPTION_COUNT,
    }

    fun parseColumns(columns: List<String>): EntityResolutionCsvParseResult<RequestRow> {
        if (columns.size != COLUMN_COUNT) return Rejected(RejectionReason.UNEXPECTED_COLUMN_COUNT)

        val token = columns[TOKEN_INDEX]
        if (!token.isTokenOf(BRAND_ENTITY_RESOLUTION_REQUEST)) return Rejected(RejectionReason.INVALID_TOKEN)

        val brandLinkToken = columns[BRAND_LINK_TOKEN_INDEX]
        if (!brandLinkToken.isTokenOf(RETAILER_POS_BRAND_LINK)) return Rejected(RejectionReason.INVALID_BRAND_LINK_TOKEN)

        val scheduledAt = parseUtcDateTime(columns[SCHEDULED_AT_INDEX])
            ?: return Rejected(RejectionReason.INVALID_SCHEDULED_AT)
        val shopifyOptionCount = parseNonNegativeInt(columns[SHOPIFY_OPTION_COUNT_INDEX])
            ?: return Rejected(RejectionReason.INVALID_SHOPIFY_OPTION_COUNT)
        val faireOptionCount = parseNonNegativeInt(columns[FAIRE_OPTION_COUNT_INDEX])
            ?: return Rejected(RejectionReason.INVALID_FAIRE_OPTION_COUNT)

        return EntityResolutionCsvParseResult.Parsed(
            RequestRow(
                token = token.toToken(),
                brandLinkToken = brandLinkToken.toToken(),
                scheduledAt = scheduledAt,
                shopifyOptionCount = shopifyOptionCount,
                faireOptionCount = faireOptionCount,
            ),
        )
    }

    private fun parseNonNegativeInt(value: String): Int? = value.toIntOrNull()?.takeIf { it >= 0 }

    private fun parseUtcDateTime(value: String): DateTime? =
        runCatching { Instant.parse(value) }.getOrNull()?.toDateTime()
}
