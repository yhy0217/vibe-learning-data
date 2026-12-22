package com.faire.shop_integration.backfill

import com.faire.api.common.isTokenOf
import com.faire.api.common.toValidatedToken
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.faire.brand.catalog.PriceConversionSetting

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_PRICE_SYNC)

internal object FaireBrandPushProductPricesCsvReader {
    private const val DELIMITER = ","
    private const val PRODUCT_TOKEN_HEADER = "product_token"

    data class ProductPushPricesRow(
        val productToken: Token<PRODUCT>,
        val useDefaultMargin: Boolean,
        val customMarginToPreserve: PriceConversionSetting? = null,
    )

    fun isHeaderLine(line: String): Boolean {
        val firstCell = line.trim().substringBefore(DELIMITER).trim()
        return firstCell.equals(PRODUCT_TOKEN_HEADER, ignoreCase = true)
    }

    fun parseRow(rawLine: String): ProductPushPricesRow? {
        val line = rawLine.trim()
        if (line.isEmpty()) return null

        val columns = line.split(DELIMITER)
        val productTokenStr = columns.first().trim()
        if (!productTokenStr.isTokenOf(PRODUCT)) {
            logger.warn(
                "FaireBrandPushProductPricesS3Backfill: invalid product token, skipping row",
                mapOf("productToken" to productTokenStr, "rawLine" to line),
            )
            return null
        }

        val useDefaultMarginStr = columns.getOrNull(1)?.trim()
        val useDefaultMargin = useDefaultMarginStr?.toBooleanStrictOrNull()
        if (useDefaultMargin == null) {
            logger.warn(
                "FaireBrandPushProductPricesS3Backfill: invalid or missing use_default_margin, skipping row",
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
                "FaireBrandPushProductPricesS3Backfill: custom margins cannot be used with default margin, skipping row",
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
                "FaireBrandPushProductPricesS3Backfill: invalid custom margin percentages, skipping row",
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

        return ProductPushPricesRow(
            productToken = productTokenStr.toValidatedToken(),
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
