package com.faire.shop_integration.backfill

import com.faire.api.common.isTokenOf
import com.faire.api.common.toValidatedToken
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_VARIANT_IMPORT)
private const val MAX_LOGGED_VALUE_LENGTH = 64

internal object RerunShopifyVariantImportsCsvReader {
    private const val DELIMITER = ","
    private const val BRAND_LINK_TOKEN_HEADER = "brand_link_token"
    private const val EXPECTED_COLUMNS = 2

    private object Indexes {
        const val BRAND_LINK_TOKEN = 0
        const val POS_PRODUCT_ID = 1
    }

    data class VariantImportRow(
        val brandLinkToken: Token<RETAILER_POS_BRAND_LINK>,
        val posProductId: Id<DbPosProduct>,
    )

    fun isHeaderLine(line: String): Boolean {
        val firstCell = line.trim().substringBefore(DELIMITER).trim()
        return firstCell.equals(BRAND_LINK_TOKEN_HEADER, ignoreCase = true)
    }

    fun parseRow(rawLine: String): VariantImportRow? {
        val line = rawLine.trim()
        if (line.isEmpty()) return null

        val columns = line.split(DELIMITER).map { it.trim() }
        if (columns.size != EXPECTED_COLUMNS) {
            logger.warn(
                "RerunShopifyVariantImportsS3Backfill: unexpected column count, skipping row",
                CustomLogDetails.metadata("columnCount" to columns.size.toString()),
            )
            return null
        }

        val brandLinkTokenStr = columns[Indexes.BRAND_LINK_TOKEN]
        if (!brandLinkTokenStr.isTokenOf(RETAILER_POS_BRAND_LINK)) {
            logger.warn(
                "RerunShopifyVariantImportsS3Backfill: invalid brand link token, skipping row",
                CustomLogDetails.metadata("brandLinkToken" to brandLinkTokenStr.take(MAX_LOGGED_VALUE_LENGTH)),
            )
            return null
        }

        val posProductId = columns[Indexes.POS_PRODUCT_ID].toLongOrNull()?.takeIf { it > 0 }
        if (posProductId == null) {
            logger.warn(
                "RerunShopifyVariantImportsS3Backfill: invalid POS product id, skipping row",
                CustomLogDetails.metadata("posProductId" to columns[Indexes.POS_PRODUCT_ID].take(MAX_LOGGED_VALUE_LENGTH)),
            )
            return null
        }

        return VariantImportRow(
            brandLinkToken = brandLinkTokenStr.toValidatedToken(),
            posProductId = Id.of(posProductId),
        )
    }
}
