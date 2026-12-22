package com.faire.carts.metrics

import com.faire.carts.v2.BrandCartShipments
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object BackInStockFeaturedBrandCartMetric : LongCounterMetric<BackInStockFeaturedBrandCartMetric>(
    MetricDefinition(
        name = "faire.carts.back_in_stock_item.featured_brand_cart",
        description = """
            Counts each back-in-stock cart item lookup that features an item, by whether the featured brand cart could
            be checked out as it is, by how many shipments it splits into (none, one or several), and by whether the
            card describes the restocked item's shipment rather than the whole brand cart. It is recorded once with
            every ITEM outcome, so it gives the share of featured items whose brand cart is checkout-ready, the share
            on multi-shipment brand carts, and among those the share whose card describes the item's shipment.
        """.trimIndent(),
        unit = MetricUnit.UNIT,
        productArea = ProductArea.PRODUCT_PURCHASABILITY,
        labels = listOf(
            Labels.CHECKOUT_READY,
            Labels.SHIPMENTS,
            Labels.DESCRIBES_SHIPMENT,
        ),
    ),
) {
    /** How many shipments the featured brand cart's stats split it into, whether or not one holds the restocked item. */
    enum class Shipments {
        /** The stats carry no shipments, as for a brand cart without separate order minimums. */
        NONE,

        /** Exactly one shipment. */
        ONE,

        /** Two or more shipments. */
        SEVERAL,
        ;

        companion object {
            fun of(brandCartShipments: BrandCartShipments?): Shipments {
                return when (brandCartShipments?.shipments.orEmpty().size) {
                    0 -> NONE
                    1 -> ONE
                    else -> SEVERAL
                }
            }
        }
    }

    object Labels : MetricLabels<BackInStockFeaturedBrandCartMetric>() {
        val CHECKOUT_READY = booleanLabel("checkout_ready")
        val SHIPMENTS = enumLabel<Shipments>("shipments")

        /**
         * True only when the card describes the restocked item's shipment, so always false with [Shipments.NONE] and
         * [Shipments.ONE], and false with [Shipments.SEVERAL] when no shipment holds the item.
         */
        val DESCRIBES_SHIPMENT = booleanLabel("describes_shipment")
    }

    fun record(checkoutReady: Boolean, brandCartShipments: BrandCartShipments?, describesShipment: Boolean) {
        increment(
            Labels.CHECKOUT_READY withValue checkoutReady,
            Labels.SHIPMENTS withValue Shipments.of(brandCartShipments),
            Labels.DESCRIBES_SHIPMENT withValue describesShipment,
        )
    }
}
