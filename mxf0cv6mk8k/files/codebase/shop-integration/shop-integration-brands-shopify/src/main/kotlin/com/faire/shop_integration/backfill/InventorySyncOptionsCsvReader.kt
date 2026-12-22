package com.faire.shop_integration.backfill

import com.faire.api.common.isTokenOf
import com.faire.api.common.toValidatedToken
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_INVENTORY_SYNC)

internal object InventorySyncOptionsCsvReader {
    private const val DELIMITER = ","
    private const val BRAND_TOKEN_HEADER = "brand_token"
    private const val EXPECTED_COLUMNS = 3

    private object Indexes {
        const val BRAND_TOKEN = 0
        const val OPTION = 1
        const val VALUE = 2
    }

    enum class InventorySyncOption {
        UNTRACKED_INVENTORY,
        CONTINUE_SELLING_WHEN_OUT_OF_STOCK,
    }

    data class InventorySyncOptionRow(
        val brandToken: Token<BRAND>,
        val option: InventorySyncOption,
        val value: Boolean,
    )

    fun isHeaderLine(line: String): Boolean {
        val firstCell = line.trim().substringBefore(DELIMITER).trim()
        return firstCell.equals(BRAND_TOKEN_HEADER, ignoreCase = true)
    }

    fun parseRow(rawLine: String): InventorySyncOptionRow? {
        val line = rawLine.trim()
        if (line.isEmpty()) return null

        val columns = line.split(DELIMITER).map { it.trim() }
        if (columns.size != EXPECTED_COLUMNS) {
            logger.warn(
                "InventorySyncOptionsS3Backfill: unexpected column count, skipping row",
                mapOf("columnCount" to columns.size.toString(), "rawLine" to line),
            )
            return null
        }

        val brandTokenStr = columns[Indexes.BRAND_TOKEN]
        if (!brandTokenStr.isTokenOf(BRAND)) {
            logger.warn(
                "InventorySyncOptionsS3Backfill: invalid brand token, skipping row",
                mapOf("brandToken" to brandTokenStr, "rawLine" to line),
            )
            return null
        }

        val optionStr = columns[Indexes.OPTION]
        val option = InventorySyncOption.entries.firstOrNull { it.name.equals(optionStr, ignoreCase = true) }
        if (option == null) {
            logger.warn(
                "InventorySyncOptionsS3Backfill: unknown inventory sync option, skipping row",
                mapOf("option" to optionStr, "rawLine" to line),
            )
            return null
        }

        val value = columns[Indexes.VALUE].lowercase().toBooleanStrictOrNull()
        if (value == null) {
            logger.warn(
                "InventorySyncOptionsS3Backfill: invalid boolean value, skipping row",
                mapOf("value" to columns[Indexes.VALUE], "rawLine" to line),
            )
            return null
        }

        return InventorySyncOptionRow(
            brandToken = brandTokenStr.toValidatedToken(),
            option = option,
            value = value,
        )
    }
}
