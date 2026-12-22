package com.faire.carts

import com.faire.core.money.compareTo
import com.faire.core.money.isZero
import com.faire.core.money.minus
import com.faire.proto.carts.BrandCartV2
import com.faire.proto.data.FaireMoney

/**
 * Utility object for updating carts.
 */
object ReachedMinimumCalculator {
    fun calculateJustReachedMinimum(brandCart: BrandCartV2, amountAdded: FaireMoney): Boolean {
        if (brandCart.featuredShipmentGroupIdentifier != null) {
            return false
        }

        return calculateJustReachedMinimum(
            amountBefore = brandCart.total!! - amountAdded,
            minimumOrderAmount = brandCart.minimumOrderAmount!!,
            isAboveMinimum = isAboveMinimum(brandCart),
        )
    }

    fun calculateJustReachedMinimum(total: FaireMoney, minimumOrderAmount: FaireMoney, amountAdded: FaireMoney): Boolean {
        return calculateJustReachedMinimum(
            amountBefore = total - amountAdded,
            minimumOrderAmount = minimumOrderAmount,
            isAboveMinimum = total >= minimumOrderAmount,
        )
    }

    fun isAboveMinimum(brandCart: BrandCartV2): Boolean {
        return brandCart.amountBelowMinimum!!.amountCents!! <= 0
    }

    private fun calculateJustReachedMinimum(
        amountBefore: FaireMoney,
        minimumOrderAmount: FaireMoney,
        isAboveMinimum: Boolean,
    ): Boolean {
        // If minimum is zero, we only need to check if we were at zero before
        if (minimumOrderAmount.isZero()) {
            return amountBefore.isZero()
        }

        // Otherwise check if we were below minimum before and are now above
        return amountBefore < minimumOrderAmount && isAboveMinimum
    }
}
