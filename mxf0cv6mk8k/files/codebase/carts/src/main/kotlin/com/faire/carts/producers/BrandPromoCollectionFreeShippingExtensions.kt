package com.faire.carts.producers

import com.faire.proto.data.BrandPromoCollection

internal fun BrandPromoCollection.removeBrandFreeShipping(): BrandPromoCollection? {
    val promos = this.promos
        .filter { it.discountBps != null || it.discountAmount != null }
        .map { it.copy(freeShipping = false) }

    if (promos.isEmpty()) return null

    return this.copy(promos = promos)
}
