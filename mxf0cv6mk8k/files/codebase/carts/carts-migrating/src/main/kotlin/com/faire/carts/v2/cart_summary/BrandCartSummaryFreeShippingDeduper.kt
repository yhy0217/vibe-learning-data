package com.faire.carts.v2.cart_summary

import com.faire.proto.data.BrandPromo

internal object BrandCartSummaryFreeShippingDeduper {
    fun dedupeFreeShipping(
        brandPromos: List<BrandPromo>,
        regenerateDescription: (BrandPromo) -> String?,
    ): List<BrandPromo> =
        brandPromos.mapNotNull { it.dedupeFreeShipping(regenerateDescription) }

    private fun BrandPromo.dedupeFreeShipping(regenerateDescription: (BrandPromo) -> String?): BrandPromo? {
        if (freeShipping == true && !hasMonetaryDiscount()) return null
        val withoutFreeShipping = if (freeShipping == true) copy(freeShipping = false) else this
        val description = regenerateDescription(withoutFreeShipping)
        return withoutFreeShipping.copy(shortDescription = description, longDescription = description)
    }

    private fun BrandPromo.hasMonetaryDiscount(): Boolean {
        val hasPercentDiscount = (discountBps ?: 0L) > 0L
        val hasAmountDiscount = (discountAmount?.amountCents ?: 0L) > 0L || (discountCents ?: 0L) > 0L
        val hasTieredAmountDiscount = discountAmounts.any { (it.discountAmount?.amountCents ?: 0L) > 0L }
        return hasPercentDiscount || hasAmountDiscount || hasTieredAmountDiscount
    }
}
