package com.faire.pdp.producers

import com.faire.pricing_parity.VerifiedExternalPrice
import com.faire.pricing_parity.VerifiedExternalPriceBadgeType.VERIFIED_PRICE
import com.faire.pricing_parity.VerifiedExternalPriceBadgeType.VERIFIED_WSP_PRICE
import com.faire.pricing_parity.VerifiedExternalPriceSource
import org.joda.time.DateTime

/**
 * Shared by the monolith's PDP producers and Layout's ports of them, so the combination rules for an
 * option verified on both prices have exactly one definition: [VerifiedPriceBadge.verifiedAt] is the
 * **oldest** of the verifications, while [VerifiedPriceBadge.source] comes from the MSRP row when there
 * is one. Reading either off a single `firstOrNull()` verification silently gets both wrong.
 */
object VerifiedPriceBadgeResolver {
    fun resolve(verifications: List<VerifiedExternalPrice>): VerifiedPriceBadge? {
        val msrpVerification = verifications.find { it.badgeType == VERIFIED_PRICE }
        val wspVerification = verifications.find { it.badgeType == VERIFIED_WSP_PRICE }
        val primaryVerification = msrpVerification ?: wspVerification ?: return null

        return VerifiedPriceBadge(
            isMsrpVerified = msrpVerification != null,
            isWspVerified = wspVerification != null,
            verifiedAt = verifications.minOf { it.externalObservedAt },
            source = primaryVerification.source,
        )
    }

    data class VerifiedPriceBadge(
        val isMsrpVerified: Boolean,
        val isWspVerified: Boolean,
        val verifiedAt: DateTime,
        val source: VerifiedExternalPriceSource,
    )
}
