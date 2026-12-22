package com.faire.carts.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object BackInStockDroppedBrandCartMetric : LongCounterMetric<BackInStockDroppedBrandCartMetric>(
    MetricDefinition(
        name = "faire.carts.back_in_stock_item.dropped_brand_cart",
        description = "Counts each candidate brand cart a back-in-stock cart item lookup drops before picking, " +
            "by the reason it was dropped. One request can drop several brand carts and still feature an item.",
        unit = MetricUnit.UNIT,
        productArea = ProductArea.PRODUCT_PURCHASABILITY,
        labels = listOf(
            Labels.REASON,
        ),
    ),
) {
    enum class Reason {
        /**
         * The brand or its brand cart was not in the cart data loaded after the candidate query, for example
         * because the brand cart was emptied or checked out between the two reads, or because the load left out each
         * of its lines for a missing product or option row.
         */
        CART_DATA_MISSING,

        /**
         * The whole brand cart is saved for later, so the retailer has set it aside. This is the brand cart's own
         * state, separate from the saved-for-later flag on each item.
         */
        SAVED_FOR_LATER,

        /** The brand is on vacation, which blocks checkout of its brand cart on the cart page. */
        ON_VACATION,

        /**
         * No candidate is still a buyable item of its loaded brand cart, for example because each one was removed,
         * saved for later or became unavailable after the candidate query, so there is no item to feature.
         */
        NO_AVAILABLE_CANDIDATE,

        /**
         * What the retailer can buy in the brand cart totals more than the brand's order maximum, which blocks
         * checkout on the cart page.
         */
        ABOVE_MAXIMUM,
    }

    object Labels : MetricLabels<BackInStockDroppedBrandCartMetric>() {
        val REASON = enumLabel<Reason>("reason")
    }

    fun record(reason: Reason) {
        increment(Labels.REASON withValue reason)
    }
}
