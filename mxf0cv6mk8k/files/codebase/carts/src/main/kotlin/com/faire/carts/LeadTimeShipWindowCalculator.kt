package com.faire.carts

import com.faire.carts.v2.CartBrand
import com.faire.common.DateTimes
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.DateFormatter
import com.faire.localization.FaireDateFormat
import com.faire.localization.StringTranslator
import com.faire.product.LeadTimeBounds
import com.faire.product.ProductLeadTimeBoundsResolver
import jakarta.inject.Inject

private val logger = Logger.getLogger(ProductArea.CUSTOMIZABLE_PRODUCTS)
private val slowLogger = SlowLogger(logger)

internal class LeadTimeShipWindowCalculator @Inject private constructor(
    private val stringTranslator: StringTranslator,
    private val dateFormatter: DateFormatter,
) {
    fun getLeadTime(
        brand: CartBrand,
        productLeadTimeOverride: LeadTimeBounds?,
        requestedShipDate: Long?,
    ): String? {
        val bounds = ProductLeadTimeBoundsResolver.resolveEffectiveBoundsForItems(
            brandLowerBoundLeadTimeDays = brand.lowerBoundLeadTimeDays,
            brandUpperBoundLeadTimeDays = brand.upperBoundLeadTimeDays,
            productOverrides = listOfNotNull(productLeadTimeOverride),
        )
        maybeLogResolution(brand = brand, productLeadTimeOverride = productLeadTimeOverride, chosen = bounds)
        return getLeadTime(bounds, requestedShipDate)
    }

    fun getLeadTime(
        leadTimeBounds: LeadTimeBounds,
        requestedShipDate: Long?,
    ): String? {
        return getLeadTime(
            leadTimeBounds.lowerBoundLeadTimeDays,
            leadTimeBounds.upperBoundLeadTimeDays,
            requestedShipDate,
        )
    }

    private fun maybeLogResolution(
        brand: CartBrand,
        productLeadTimeOverride: LeadTimeBounds?,
        chosen: LeadTimeBounds,
    ) {
        if (productLeadTimeOverride == null) {
            return
        }
        val overrideApplied = chosen.lowerBoundLeadTimeDays != brand.lowerBoundLeadTimeDays ||
            chosen.upperBoundLeadTimeDays != brand.upperBoundLeadTimeDays
        slowLogger.info(
            key = "custom-lead-time-cart-window-resolved",
            messageSupplier = { "Resolved custom lead-time cart window" },
        ) {
            CustomLogDetails.metadata(
                buildMap<String, Any> {
                    put("brandToken", brand.token.id)
                    put("overrideApplied", overrideApplied)
                    brand.lowerBoundLeadTimeDays?.let { put("brandLowerBoundLeadTimeDays", it) }
                    brand.upperBoundLeadTimeDays?.let { put("brandUpperBoundLeadTimeDays", it) }
                    productLeadTimeOverride.lowerBoundLeadTimeDays?.let { put("productOverrideLowerBoundLeadTimeDays", it) }
                    productLeadTimeOverride.upperBoundLeadTimeDays?.let { put("productOverrideUpperBoundLeadTimeDays", it) }
                    chosen.lowerBoundLeadTimeDays?.let { put("chosenLowerBoundLeadTimeDays", it) }
                    chosen.upperBoundLeadTimeDays?.let { put("chosenUpperBoundLeadTimeDays", it) }
                },
            )
        }
    }

    private fun getLeadTime(
        lowerBoundLeadTimeDays: Long?,
        upperBoundLeadTimeDays: Long?,
        requestedShipDate: Long?,
    ): String? {
        return when {
            requestedShipDate != null -> {
                val dateRange = dateFormatter.format(
                    date = DateTimes.fromMillis(requestedShipDate),
                    format = FaireDateFormat.LONG_DATE_WITH_YEAR,
                )
                stringTranslator.get("cart.ships", dateRange)
            }
            lowerBoundLeadTimeDays == 0L && upperBoundLeadTimeDays == 0L ->
                stringTranslator.get("cart.lead_time.today")
            upperBoundLeadTimeDays != null && lowerBoundLeadTimeDays == upperBoundLeadTimeDays
                || lowerBoundLeadTimeDays == 0L -> {
                val key = if (upperBoundLeadTimeDays == 1L) {
                    "cart.lead_time.no_range.single"
                } else {
                    "cart.lead_time.no_range.plural"
                }
                stringTranslator.get(key, upperBoundLeadTimeDays!!)
            }
            lowerBoundLeadTimeDays != null && upperBoundLeadTimeDays != null ->
                stringTranslator.get("cart.lead_time.range", lowerBoundLeadTimeDays, upperBoundLeadTimeDays)
            else -> stringTranslator.get("brand_page.filter.preorder.ships_asap")
        }
    }
}
