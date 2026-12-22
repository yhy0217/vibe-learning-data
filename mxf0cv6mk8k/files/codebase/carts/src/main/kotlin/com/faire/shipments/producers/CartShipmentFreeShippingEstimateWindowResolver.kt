package com.faire.shipments.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.protos.ShippingWindow
import com.faire.core.protos.hasPreorderShipWindowEndedBy
import com.faire.shipments.cost_prediction.ProductOptionShippingWindowCombiner
import com.faire.shipments.cost_prediction.ShippingCostEstimator.ProductOptionShippingInfo
import org.joda.time.DateTime

internal object CartShipmentFreeShippingEstimateWindowResolver {
    fun resolve(
        brandsWithCombinedShipmentWindows: Set<Token<BRAND>>,
        items: List<CartShipmentFreeShippingEstimateItem>,
    ): List<ProductOptionShippingInfo> {
        if (brandsWithCombinedShipmentWindows.isEmpty()) {
            return items.map { it.productOptionShippingInfo }
        }

        val (itemsToCombine, passthroughItems) = items.partition { item ->
            item.productOptionShippingInfo.brandToken in brandsWithCombinedShipmentWindows
        }

        return ProductOptionShippingWindowCombiner.combine(
            itemsToCombine.map { item ->
                ProductOptionShippingWindowCombiner.Item(
                    productOptionShippingInfo = item.productOptionShippingInfo,
                    isPreorder = item.isActivePreorderShipment,
                )
            },
        ) + passthroughItems.map { it.productOptionShippingInfo }
    }

    fun isActivePreorderShipment(
        useCombinedShipmentWindows: Boolean,
        expectedShipDate: Long?,
        expectedShipWindowDays: Long?,
        preordered: Boolean,
        now: DateTime,
    ): Boolean {
        val expectedShippingWindow = ShippingWindow.from(expectedShipDate, expectedShipWindowDays)
        if (!useCombinedShipmentWindows) {
            return expectedShippingWindow != null && !expectedShippingWindow.hasPreorderShipWindowEndedBy(now)
        }
        return preordered && !expectedShippingWindow.hasPreorderShipWindowEndedBy(now)
    }

    data class CartShipmentFreeShippingEstimateItem(
        val productOptionShippingInfo: ProductOptionShippingInfo,
        val isActivePreorderShipment: Boolean,
    )
}
