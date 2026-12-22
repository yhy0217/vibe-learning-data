package com.faire.shop_integration.backfill

import com.faire.api.common.isTokenOf
import com.faire.api.common.toValidatedToken
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.faire.brand.catalog.PriceConversionSetting

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_PRICE_SYNC)

internal object FaireBrandPushAllPricesCsvReader {
    private const val DELIMITER = ","
    private const val BRAND_TOKEN_HEADER = "brand_token"

    data class BrandPushAllPricesRow(
        val brandToken: Token<BRAND>,
        val useDefaultMargin: Boolean,
        val customMarginToPreserve: PriceConversionSetting? = null,
    )

    fun isHeaderLine(line: String): Boolean {
        val firstCell = line.trim().substringBefore(DELIMITER).trim()
        return firstCell.equals(BRAND_TOKEN_HEADER, ignoreCase = true)
    }

    fun parseRow(rawLine: String): BrandPushAllPricesRow? {
        val line = rawLine.trim()
        if (line.isEmpty()) return null

        val columns = line.split(DELIMITER)
        val brandTokenStr = columns.first().trim()
        if (!brandTokenStr.isTokenOf(BRAND)) {
            logger.warn(
                "FaireBrandPushAllPricesS3Backfill: invalid brand token, skipping row",
                mapOf("brandToken" to brandTokenStr, "rawLine" to line),
            )
            return null
        }

        val useDefaultMarginStr = columns.getOrNull(1)?.trim()
        val useDefaultMargin = useDefaultMarginStr?.toBooleanStrictOrNull()
        if (useDefaultMargin == null) {
            logger.warn(
                "FaireBrandPushAllPricesS3Backfill: invalid or missing use_default_margin, skipping row",
                mapOf(
                    "useDefaultMargin" to (useDefaultMarginStr ?: ""),
                    "rawLine" to line,
                ),
            )
            return null
        }

        val wholesalePercentageStr = columns.getOrNull(2)?.trim().orEmpty()
        val retailPercentageStr = columns.getOrNull(3)?.trim().orEmpty()
        if (useDefaultMargin && (wholesalePercentageStr.isNotEmpty() || retailPercentageStr.isNotEmpty())) {
            logger.warn(
                "FaireBrandPushAllPricesS3Backfill: custom margins cannot be used with default margin, skipping row",
                mapOf(
                    "wholesalePercentageToPreserve" to wholesalePercentageStr,
                    "retailPercentageToPreserve" to retailPercentageStr,
                    "rawLine" to line,
                ),
            )
            return null
        }

        val customMarginParseResult = parseCustomMarginToPreserve(
            wholesalePercentageStr = wholesalePercentageStr,
            retailPercentageStr = retailPercentageStr,
        )
        if (customMarginParseResult == CustomMarginParseResult.Invalid) {
            logger.warn(
                "FaireBrandPushAllPricesS3Backfill: invalid custom margin percentages, skipping row",
                mapOf(
                    "wholesalePercentageToPreserve" to wholesalePercentageStr,
                    "retailPercentageToPreserve" to retailPercentageStr,
                    "rawLine" to line,
                ),
            )
            return null
        }
        val customMarginToPreserve = if (customMarginParseResult is CustomMarginParseResult.Present) {
            customMarginParseResult.setting
        } else {
            null
        }

        return BrandPushAllPricesRow(
            brandToken = brandTokenStr.toValidatedToken(),
            useDefaultMargin = useDefaultMargin,
            customMarginToPreserve = customMarginToPreserve,
        )
    }

    private fun parseCustomMarginToPreserve(
        wholesalePercentageStr: String,
        retailPercentageStr: String,
    ): CustomMarginParseResult {
        val wholesaleBlank = wholesalePercentageStr.isEmpty()
        val retailBlank = retailPercentageStr.isEmpty()

        if (wholesaleBlank && retailBlank) {
            return CustomMarginParseResult.Absent
        }

        if (wholesaleBlank || retailBlank) {
            return CustomMarginParseResult.Invalid
        }

        val wholesalePercentage = wholesalePercentageStr.toLongOrNull()
        val retailPercentage = retailPercentageStr.toLongOrNull()
        if (wholesalePercentage == null || retailPercentage == null) {
            return CustomMarginParseResult.Invalid
        }

        if (wholesalePercentage <= 0 || retailPercentage <= 0) {
            return CustomMarginParseResult.Invalid
        }

        val setting = PriceConversionSetting(
            retailPricePercentage = retailPercentage,
            wholesalePricePercentage = wholesalePercentage,
        )
        if (!setting.isRetailPriceSourceOfTruth() && !setting.isWholesalePriceSourceOfTruth()) {
            return CustomMarginParseResult.Invalid
        }

        return CustomMarginParseResult.Present(setting)
    }

    private sealed class CustomMarginParseResult {
        data object Absent : CustomMarginParseResult()
        data object Invalid : CustomMarginParseResult()
        data class Present(val setting: PriceConversionSetting) : CustomMarginParseResult()
    }
}
