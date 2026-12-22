package com.faire.shop_integration.backfill

import com.faire.api.common.isTokenOf
import com.faire.api.common.toValidatedToken
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER_POS_BRAND_IMPORT_RULE
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.faire.brand.catalog.import_rules.ImportRuleUpsert

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_PREFERENCES)

internal object ImportRulesCsvReader {
    private const val DELIMITER = ","
    private const val BRAND_TOKEN_HEADER = "brand_token"
    private val RULE_COLUMN_COUNTS = 6..7

    private object RuleIndexes {
        const val BRAND_TOKEN = 0
        const val FIELD = 1
        const val CONDITION_TYPE = 2
        const val CONDITION_VALUE = 3
        const val FIELD_VALUE = 4
        const val POSITION = 5
        const val RULE_TOKEN = 6
    }

    fun isHeaderLine(line: String): Boolean {
        return firstCell(line).equals(BRAND_TOKEN_HEADER, ignoreCase = true)
    }

    fun parseBrandToken(rawLine: String): Token<BRAND>? {
        return parseBrandTokenCell(firstCell(rawLine), rawLine)
    }

    fun parseRuleRow(rawLine: String): ImportRuleUpsert? {
        val line = rawLine.trim()
        val columns = line.split(DELIMITER).map { it.trim() }
        if (columns.size !in RULE_COLUMN_COUNTS) {
            logSkip("expected $RULE_COLUMN_COUNTS columns but found ${columns.size}", line)
            return null
        }
        val brandToken = parseBrandTokenCell(columns[RuleIndexes.BRAND_TOKEN], line) ?: return null
        val position = columns[RuleIndexes.POSITION].toIntOrNull()?.takeIf { it >= 0 }
        if (position == null) {
            logSkip("position must be a whole number from 0", line)
            return null
        }
        val ruleTokenStr = columns.getOrNull(RuleIndexes.RULE_TOKEN).orEmpty()
        if (ruleTokenStr.isNotEmpty() && !ruleTokenStr.isTokenOf(RETAILER_POS_BRAND_IMPORT_RULE)) {
            logSkip("invalid rule token", line)
            return null
        }
        return ImportRuleUpsert(
            brandToken = brandToken,
            field = columns[RuleIndexes.FIELD],
            conditionType = columns[RuleIndexes.CONDITION_TYPE],
            conditionValue = columns[RuleIndexes.CONDITION_VALUE].ifEmpty { null },
            fieldValue = columns[RuleIndexes.FIELD_VALUE],
            position = position,
            ruleToken = ruleTokenStr.ifEmpty { null }?.toValidatedToken(),
        )
    }

    private fun firstCell(line: String): String = line.substringBefore(DELIMITER).trim()

    private fun parseBrandTokenCell(brandTokenStr: String, rawLine: String): Token<BRAND>? {
        if (!brandTokenStr.isTokenOf(BRAND)) {
            logSkip("invalid brand token", rawLine)
            return null
        }
        return brandTokenStr.toValidatedToken()
    }

    private fun logSkip(reason: String, rawLine: String) {
        logger.warn(
            "ImportRulesCsvReader: skipping row",
            mapOf("reason" to reason, "rawLine" to rawLine.trim()),
        )
    }
}
