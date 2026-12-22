@file:TagProductArea(ProductArea.CHECKOUT)

package com.faire.carts.v2

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.sumByFaireMoney
import com.faire.core.money.sumOrNull
import com.faire.core.protos.ShippingWindow
import com.faire.localization.DateFormatter
import com.faire.localization.FaireDateFormat
import com.faire.localization.StringTranslator
import com.faire.orders.CalculatedOrder
import com.faire.orders.isEveryShipmentGuaranteed
import com.faire.orders.isEveryShipmentUpmFaireFundedGuaranteedShipping
import com.faire.proto.carts.GuaranteedShippingCostBreakdown
import com.faire.proto.carts.GuaranteedShippingCostBreakdown.Type.ESTIMATE
import com.faire.proto.carts.GuaranteedShippingCostBreakdown.Type.FAIRE_FUNDED
import com.faire.proto.carts.GuaranteedShippingCostBreakdown.Type.FREE
import com.faire.proto.carts.GuaranteedShippingCostBreakdown.Type.GUARANTEED
import com.faire.proto.carts.GuaranteedShippingCostBreakdown.Type.TYPE_UNKNOWN
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.YearMonth

/**
 * This class is used to calculate the shipping cost breakdown for guaranteed shipping.
 */
@Singleton
class GuaranteedShippingCostBreakdownCalculator @Inject internal constructor(
    private val dateFormatter: DateFormatter,
    private val stringTranslator: StringTranslator,
) {
    fun calculate(calculatedOrder: CalculatedOrder): GuaranteedShippingCostBreakdown {
        val isMultiBrand = calculatedOrder.brandOrdersGroups.values.size > 1
        val brandOrders = calculatedOrder.brandOrdersGroups.values.flatMap { it.brandOrders }
        val isEveryShipmentGuaranteed = calculatedOrder.isEveryShipmentGuaranteed()
        val isEveryShipmentUpmFaireFundedGuaranteedShipping = calculatedOrder.isEveryShipmentUpmFaireFundedGuaranteedShipping()
        val hasUpmFaireFundedGuaranteedShipping = brandOrders.any {
            it.isEveryShipmentUpmFaireFundedGuaranteedShipping()
        }
        val totalShippingCost = calculatedOrder.brandOrdersGroups.values
            .flatMap { brandOrderGroup ->
                brandOrderGroup.brandOrders.map { brandOrder ->
                    brandOrder.shipments.sumByFaireMoney(brandOrder.retailerCurrency) { it.retailerCost }
                }
            }.sumOrNull()

        val title = stringTranslator.get("checkout_shipping_breakdown.title.mixed_shipping")

        val description = getGuaranteedShippingDescriptionNewRetailerUI(
            isEveryShipmentGuaranteed = isEveryShipmentGuaranteed,
            isEveryShipmentUpmFaireFundedGuaranteedShipping = isEveryShipmentUpmFaireFundedGuaranteedShipping,
            hasUpmFaireFundedGuaranteedShipping = hasUpmFaireFundedGuaranteedShipping,
            isMultiBrand = isMultiBrand,
        )

        val sections = calculatedOrder.brandOrdersGroups.values
            .asSequence()
            .flatMap { brandOrderGroup ->
                brandOrderGroup.brandOrders.map { brandOrder ->
                    val shippingCost = brandOrder.shipments.sumByFaireMoney(brandOrder.retailerCurrency) { it.retailerCost }
                    val type = when {
                        shippingCost.amountCents == null || shippingCost.amountCents == 0L -> FREE
                        brandOrder.shipments.all { it.isUpmarketPlusFaireFundedGuaranteedShipping() } -> FAIRE_FUNDED
                        brandOrder.shipments.all { it.isGuaranteed() } -> GUARANTEED
                        else -> ESTIMATE
                    }
                    brandOrder.shippingWindow to GuaranteedShippingCostBreakdown.LineItem(
                        brandName = brandOrder.brandName,
                        type = type,
                        typeName = formatLineItemTypeName(type),
                        amount = shippingCost,
                    )
                }
            }
            .groupBy({ it.first }) { it.second }
            .toSortedMap(compareBy { it?.start })
            .map { (shippingWindow, lineItems) ->
                GuaranteedShippingCostBreakdown.Section(
                    title = getTitleFromShippingWindow(shippingWindow),
                    lineItems = lineItems,
                )
            }

        return GuaranteedShippingCostBreakdown(
            title = title,
            description = description,
            shippingTotal = totalShippingCost,
            sections = sections,
        )
    }

    private fun getGuaranteedShippingDescriptionNewRetailerUI(
        isEveryShipmentGuaranteed: Boolean,
        isEveryShipmentUpmFaireFundedGuaranteedShipping: Boolean,
        hasUpmFaireFundedGuaranteedShipping: Boolean,
        isMultiBrand: Boolean,
    ): String {
        return when {
            isEveryShipmentUpmFaireFundedGuaranteedShipping ->
                stringTranslator.get("checkout.shipping_method.faire_funded_fixed.description")
            hasUpmFaireFundedGuaranteedShipping ->
                stringTranslator.get("checkout.shipping_method.faire_funded_mixed_fixed.description")
            isEveryShipmentGuaranteed && isMultiBrand ->
                stringTranslator.get("checkout_shipping_breakdown.description.guaranteed_shipping.multi_brand_flat_rate")
            isEveryShipmentGuaranteed && !isMultiBrand ->
                stringTranslator.get("checkout_shipping_breakdown.description.guaranteed_shipping.single_brand_flat_rate")
            else -> // Mixed shipping is always multi brand
                stringTranslator.get("checkout_shipping_breakdown.description.mixed_shipping.multi_brand_flat_rate")
        }
    }

    private fun getTitleFromShippingWindow(shippingWindow: ShippingWindow?): String {
        if (shippingWindow == null) {
            return stringTranslator.get("checkout_shipping_breakdown.section_title.ships_asap")
        }

        val shippingRange = shippingWindow.getSpannedYearMonths()

        return if (shippingRange.size == 1) {
            val targetDate = formatYearMonth(shippingRange.first())
            stringTranslator.get("checkout_shipping_breakdown.section_title.ships_later.single_month", targetDate)
        } else {
            val start = formatYearMonth(shippingRange.first())
            val end = formatYearMonth(shippingRange.last())
            stringTranslator.get("checkout_shipping_breakdown.section_title.ships_later.multiple_months", start, end)
        }
    }

    private fun formatYearMonth(yearMonth: YearMonth): String {
        return dateFormatter.format(yearMonth.toLocalDate(1), FaireDateFormat.LONG_MONTH_AND_YEAR)
    }

    private fun formatLineItemTypeName(type: GuaranteedShippingCostBreakdown.Type): String {
        return when (type) {
            ESTIMATE ->
                stringTranslator.get("checkout_shipping_breakdown.shipping_type_name.estimated")
            FREE ->
                stringTranslator.get("checkout_shipping_breakdown.shipping_type_name.free")
            GUARANTEED ->
                stringTranslator.get("checkout_shipping_breakdown.shipping_type_name.flat_rate")
            FAIRE_FUNDED ->
                stringTranslator.get("checkout_shipping_breakdown.shipping_type_name.faire_fixed")
            TYPE_UNKNOWN -> stringTranslator.get("checkout_shipping_breakdown.shipping_type_name.unknown")
        }
    }
}
