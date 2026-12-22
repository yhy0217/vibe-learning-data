package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.protos.ShippingWindow
import com.faire.core.protos.formatWindow
import com.faire.core.protos.getExpectedShippingWindow
import com.faire.core.protos.hasPreorderShipWindowEndedBy
import com.faire.core.time.Clock
import com.faire.localization.DateFormatter
import com.faire.product_detail_page.LayoutProductToProductConverter.hasMixedShipDatesAcrossNonDeletedOptions
import com.faire.product_detail_page.producers.ProductLeadTimeBoundsResolver.EffectiveLeadTime
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOrderabilityCounts
import com.faire.shipments.ShippingTimeRangeEstimator
import com.faire.shipments.data.ShippingCostAddressData
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * The delivery window shown for a product: the brand's expected ship window for an active preorder, otherwise the
 * carrier estimate over the product's effective lead time.
 *
 * Preorderable products aren't in stock yet, so the carrier estimate is meaningless (and misleadingly near-term)
 * for them. Once the window elapses the product reverts to a normal listing and gets the usual estimate. Mixed
 * listings keep the carrier estimate at the product level: variant switching is client-side, so a product-level
 * preorder window would show on in-stock options (FD-357005).
 */
@Singleton
internal class ProductDeliveryWindowResolver @Inject constructor(
    private val shippingTimeRangeEstimator: ShippingTimeRangeEstimator,
    private val clock: Clock,
    private val dateFormatter: DateFormatter,
) {
    private fun isActivePreorder(product: Product, hidesPreorders: Boolean): Boolean {
        return isActivePreorder(
            expectedShippingWindow = product.getExpectedShippingWindow(),
            preorderable = product.preorderable,
            hasMixedShipDates = product.hasMixedShipDates,
            hidesPreorders = hidesPreorders,
        )
    }

    private fun isActivePreorder(
        expectedShippingWindow: ShippingWindow?,
        preorderable: Boolean?,
        hasMixedShipDates: Boolean?,
        hidesPreorders: Boolean,
    ): Boolean {
        return !hidesPreorders &&
            hasMixedShipDates != true &&
            preorderable == true &&
            !expectedShippingWindow.hasPreorderShipWindowEndedBy(clock.currentDateTime())
    }

    fun activePreorderShipWindow(product: Product, hidesPreorders: Boolean): ShippingWindow? {
        return product.getExpectedShippingWindow()?.takeIf { isActivePreorder(product, hidesPreorders) }
    }

    /** Matches the [Product] overload on `product.toProductProto(orderabilityCounts)` without building it. */
    fun activePreorderShipWindow(
        product: LayoutProduct,
        orderabilityCounts: ProductOrderabilityCounts?,
        hidesPreorders: Boolean,
    ): ShippingWindow? {
        val expectedShippingWindow = ShippingWindow.from(product.expectedShipDate, product.expectedShipWindowDays)
        return expectedShippingWindow?.takeIf { window ->
            isActivePreorder(
                expectedShippingWindow = window,
                preorderable = product.preorderable,
                hasMixedShipDates = product.hasMixedShipDatesAcrossNonDeletedOptions(orderabilityCounts),
                hidesPreorders = hidesPreorders,
            )
        }
    }

    fun resolve(
        product: Product,
        hidesPreorders: Boolean,
        leadTime: EffectiveLeadTime,
        shipsFrom: ShippingCostAddressData?,
        shipsTo: ShippingCostAddressData?,
        retailerToken: Token<RETAILER>?,
    ): String? {
        val preorderShipWindow = activePreorderShipWindow(product, hidesPreorders)
        if (preorderShipWindow != null) return dateFormatter.formatWindow(preorderShipWindow)
        return shippingTimeRangeEstimator.renderedShippingDeliveryTimeEstimate(
            lowerBoundLeadTimeDays = leadTime.lowerBoundLeadTimeDays,
            upperBoundLeadTimeDays = leadTime.upperBoundLeadTimeDays,
            leadTimeDays = leadTime.leadTimeDays,
            shipsFrom = shipsFrom,
            shipsTo = shipsTo,
            retailerToken = retailerToken,
        )
    }
}
