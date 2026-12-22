package com.faire.shop_integration.backfill

import com.faire.api.common.isTokenOf
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.toId
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct

/**
 * Parses one row of the CG-4808 remediation file into the three identifiers the republish job needs.
 *
 * Rejections are returned rather than logged so the caller can aggregate them across a batch: a corrupted
 * input file would otherwise produce one log line per row.
 */
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_STATUS_SYNC)
internal object RepublishIncidentUnlistedProductsCsvReader {
    private const val DELIMITER = ","
    private const val BRAND_TOKEN_HEADER = "brand_token"
    private const val PRODUCT_TOKEN_INDEX = 1
    private const val POS_LINK_TOKEN_INDEX = 2
    private const val POS_PRODUCT_ID_INDEX = 3
    private const val MIN_COLUMN_COUNT = 4

    data class IncidentUnlistedProductRow(
        val productToken: Token<PRODUCT>,
        val posLinkToken: Token<RETAILER_POS_LINK>,
        val posProductId: Id<DbPosProduct>,
    )

    enum class RowRejectionReason {
        UNEXPECTED_COLUMN_COUNT,
        INVALID_PRODUCT_TOKEN,
        INVALID_POS_LINK_TOKEN,
        INVALID_POS_PRODUCT_ID,
    }

    sealed interface ParseResult {
        data class Parsed(val row: IncidentUnlistedProductRow) : ParseResult
        data class Rejected(val reason: RowRejectionReason) : ParseResult
    }

    fun isHeaderLine(line: String): Boolean {
        val firstCell = line.trim().substringBefore(DELIMITER).trim()
        return firstCell.equals(BRAND_TOKEN_HEADER, ignoreCase = true)
    }

    fun parseRow(rawLine: String): ParseResult {
        val columns = rawLine.trim().split(DELIMITER)
        if (columns.size < MIN_COLUMN_COUNT) {
            return ParseResult.Rejected(RowRejectionReason.UNEXPECTED_COLUMN_COUNT)
        }

        val productToken = columns[PRODUCT_TOKEN_INDEX].trim()
        if (!productToken.isTokenOf(PRODUCT)) {
            return ParseResult.Rejected(RowRejectionReason.INVALID_PRODUCT_TOKEN)
        }

        val posLinkToken = columns[POS_LINK_TOKEN_INDEX].trim()
        if (!posLinkToken.isTokenOf(RETAILER_POS_LINK)) {
            return ParseResult.Rejected(RowRejectionReason.INVALID_POS_LINK_TOKEN)
        }

        val posProductId = columns[POS_PRODUCT_ID_INDEX].trim().toLongOrNull()
            ?: return ParseResult.Rejected(RowRejectionReason.INVALID_POS_PRODUCT_ID)

        return ParseResult.Parsed(
            IncidentUnlistedProductRow(
                productToken = productToken.toToken(),
                posLinkToken = posLinkToken.toToken(),
                posProductId = posProductId.toId(),
            ),
        )
    }
}
