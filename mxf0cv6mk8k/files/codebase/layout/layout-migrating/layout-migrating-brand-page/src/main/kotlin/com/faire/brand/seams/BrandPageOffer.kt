package com.faire.brand.seams

import org.joda.time.DateTime

/**
 * A retailer offer from a brand. Mirrors the fields of `DbOffer` that the brand page reads.
 *
 * [expireAt] is null for an offer that never expires.
 */
data class BrandPageOffer(
    val discountBps: Long?,
    val expireAt: DateTime?,
    val recurring: Boolean,
)
