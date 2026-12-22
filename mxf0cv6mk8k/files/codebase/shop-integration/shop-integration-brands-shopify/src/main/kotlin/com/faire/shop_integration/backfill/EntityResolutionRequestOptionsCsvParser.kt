package com.faire.shop_integration.backfill

import com.faire.api.common.isTokenOf
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ENTITY_RESOLUTION_REQUEST
import com.faire.common.TokenType.BRAND_ENTITY_RESOLUTION_REQUEST_OPTION
import com.faire.common.toToken
import com.faire.shop_integration.backfill.EntityResolutionCsvParseResult.Rejected

internal object EntityResolutionRequestOptionsCsvParser {
    private const val TOKEN_INDEX = 0
    private const val REQUEST_TOKEN_INDEX = 1
    private const val SHOPIFY_VARIANT_ID_INDEX = 2
    private const val COLUMN_COUNT = 3

    data class RequestOptionRow(
        val token: Token<BRAND_ENTITY_RESOLUTION_REQUEST_OPTION>,
        val requestToken: Token<BRAND_ENTITY_RESOLUTION_REQUEST>,
        val shopifyVariantId: Long,
    )

    enum class RejectionReason {
        UNEXPECTED_COLUMN_COUNT,
        INVALID_TOKEN,
        INVALID_REQUEST_TOKEN,
        INVALID_SHOPIFY_VARIANT_ID,
    }

    fun parseColumns(columns: List<String>): EntityResolutionCsvParseResult<RequestOptionRow> {
        if (columns.size != COLUMN_COUNT) return Rejected(RejectionReason.UNEXPECTED_COLUMN_COUNT)

        val token = columns[TOKEN_INDEX]
        if (!token.isTokenOf(BRAND_ENTITY_RESOLUTION_REQUEST_OPTION)) return Rejected(RejectionReason.INVALID_TOKEN)

        val requestToken = columns[REQUEST_TOKEN_INDEX]
        if (!requestToken.isTokenOf(BRAND_ENTITY_RESOLUTION_REQUEST)) return Rejected(RejectionReason.INVALID_REQUEST_TOKEN)

        val shopifyVariantId = columns[SHOPIFY_VARIANT_ID_INDEX].toLongOrNull()?.takeIf { it > 0 }
            ?: return Rejected(RejectionReason.INVALID_SHOPIFY_VARIANT_ID)

        return EntityResolutionCsvParseResult.Parsed(
            RequestOptionRow(
                token = token.toToken(),
                requestToken = requestToken.toToken(),
                shopifyVariantId = shopifyVariantId,
            ),
        )
    }
}
