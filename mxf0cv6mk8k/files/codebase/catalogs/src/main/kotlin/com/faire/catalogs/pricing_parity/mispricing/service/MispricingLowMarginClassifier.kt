package com.faire.catalogs.pricing_parity.mispricing.service

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import java.math.BigDecimal
import java.math.RoundingMode

private const val FOOD_AND_BEVERAGE_LOW_MARGIN_THRESHOLD_PERCENT = 35
private const val GENERIC_LOW_MARGIN_THRESHOLD_PERCENT = 50
private const val MARGIN_SCALE = 2

@TagProductArea(ProductArea.PRICING_PARITY)
internal object MispricingLowMarginClassifier {
    fun thresholdPercent(isFoodAndBeverage: Boolean): Int =
        if (isFoodAndBeverage) FOOD_AND_BEVERAGE_LOW_MARGIN_THRESHOLD_PERCENT else GENERIC_LOW_MARGIN_THRESHOLD_PERCENT

    fun isLowMargin(retailPriceCents: Long?, wholesalePriceCents: Long?, thresholdPercent: Int): Boolean {
        if (retailPriceCents == null || retailPriceCents == 0L || wholesalePriceCents == null) return false
        val margin = BigDecimal.valueOf(retailPriceCents - wholesalePriceCents)
            .divide(BigDecimal.valueOf(retailPriceCents), MARGIN_SCALE, RoundingMode.HALF_EVEN)
        return margin < BigDecimal.valueOf(thresholdPercent.toLong(), MARGIN_SCALE)
    }
}
