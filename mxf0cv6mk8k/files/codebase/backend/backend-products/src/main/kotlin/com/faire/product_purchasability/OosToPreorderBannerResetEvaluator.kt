package com.faire.product_purchasability

import com.faire.proto.data.Product

/**
 * Decides whether a product option's sale-state transition should reset the
 * BRAND_OOS_TO_PREORDER_BANNER_DISMISSED milestone.
 *
 * Only resets when the option is actually paused from sale (FOR_SALE -> SALES_PAUSED). Does NOT
 * reset for "continue selling when OOS" products, where brand_availability = OUT_OF_STOCK but
 * state remains FOR_SALE.
 */
internal object OosToPreorderBannerResetEvaluator {
    fun shouldReset(oldState: Product.State?, newState: Product.State?): Boolean {
        if (oldState == null || newState == null) {
            return false
        }

        if (oldState == newState) {
            return false
        }

        if (oldState != Product.State.FOR_SALE || newState != Product.State.SALES_PAUSED) {
            return false
        }

        return true
    }
}
