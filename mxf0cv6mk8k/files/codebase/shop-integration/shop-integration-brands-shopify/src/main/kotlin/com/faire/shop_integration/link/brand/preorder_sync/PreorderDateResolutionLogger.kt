package com.faire.shop_integration.link.brand.preorder_sync

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.link.brand.preorder_sync.date.PreorderDateResolution

private const val MAX_LOGGED_SKIPPED_DATES = 10

private val logger = Logger.getLogger(ProductArea.PREORDERS)

internal object PreorderDateResolutionLogger {
    fun logEach(
        resolutions: List<PreorderDateResolution>,
        brandToken: Token<BRAND>,
        productDetails: Map<String, Any>,
    ) {
        for (resolution in resolutions) {
            logger.info(
                "Resolved preorder dates for a product option",
                CustomLogDetails.metadata(
                    productDetails + mapOf(
                        "resolution" to resolution::class.java.simpleName,
                        "posProductOptionId" to resolution.posProductOptionId.toString(),
                    ) + resolutionDetails(resolution),
                ) + mapOf(LogMetadataKeys.BRAND_TOKEN to brandToken.id),
            )
        }
    }

    private fun resolutionDetails(resolution: PreorderDateResolution): Map<String, Any> {
        return when (resolution) {
            is PreorderDateResolution.Preorder -> listOfNotNull(
                "shipWindowStart" to resolution.shipWindow.interval.start.toString(),
                "shipWindowEnd" to resolution.shipWindow.interval.end.toString(),
                "shipWindowSource" to resolution.shipWindow.source.name,
                resolution.orderDeadline?.let { "orderDeadline" to it.date.toString() },
                resolution.shipWindow.textMatch?.let { "shipWindowPattern" to it.patternName.name },
                resolution.shipWindow.textMatch?.let { "shipWindowKeyword" to it.compactKeyword },
                resolution.shipWindow.textMatch?.let { "shipWindowKeywordOrigin" to it.keywordOrigin.name },
                resolution.orderDeadline?.let { "orderDeadlineSource" to it.source.name },
                resolution.orderDeadline?.textMatch?.let { "orderDeadlinePattern" to it.patternName.name },
                resolution.orderDeadline?.textMatch?.let { "orderDeadlineKeyword" to it.compactKeyword },
                resolution.orderDeadline?.textMatch?.let { "orderDeadlineKeywordOrigin" to it.keywordOrigin.name },
                resolution.skippedDates.takeIf { it.isNotEmpty() }?.let { skippedDates ->
                    "skippedDates" to skippedDates.take(MAX_LOGGED_SKIPPED_DATES)
                },
            ).toMap()
            is PreorderDateResolution.KeepFairePreorderDates -> mapOf()
            is PreorderDateResolution.NeedsBrandReview -> mapOf(
                "reason" to resolution.reason.name,
                "skippedDates" to resolution.skippedDates.take(MAX_LOGGED_SKIPPED_DATES),
            )
        }
    }
}
