package com.faire.carts.v2

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.proto.carts.BrandCart
import com.faire.proto.data.BrandPromoCollection
import org.joda.time.DateTime
import java.time.Duration
import java.time.Instant

internal sealed interface Candidate {
    val priority: Long
}

internal data class BrandCandidate(
    val brandCart: BrandCart,
    override val priority: Long,
) : Candidate

internal data class FaireSourceCandidate(
    val constituentCarts: List<BrandCart>,
    override val priority: Long,
) : Candidate {
    init {
        require(constituentCarts.size >= 2) {
            "FaireSourceCandidate requires at least 2 constituent carts"
        }
    }
}

internal object AbandonedBrandCartNudgeCandidates {
    // If an active brand cart with an active promotion has been abandoned within 24 hours of the most
    // recent abandoned cart overall, show a nudge for the most recent abandoned active brand cart with an active promo
    const val PROMOTION_BRAND_MILLISECOND_ADDITION = 86400000L

    private const val NO_PROMO_RANK = 0
    private const val ANY_PROMO_RANK = 1
    private const val PROMO_STARTED_AFTER_TOUCH_RANK = 2
    private val TOUCHED_3_TO_14_DAYS_MIN_AGE = Duration.ofDays(3)
    private val TOUCHED_3_TO_14_DAYS_MAX_AGE = Duration.ofDays(14)

    val candidateComparator: Comparator<Candidate> =
        compareBy<Candidate> { it.priority }
            .thenBy { it is FaireSourceCandidate }

    fun mostRecentlyTouchedPromo24hHeadStart(candidates: List<Candidate>): Candidate =
        candidates.maxWith(candidateComparator)

    fun touched3To14DaysPromoFirst(
        candidates: List<Candidate>,
        brandPromoCollections: Map<Token<BRAND>, List<BrandPromoCollection>>,
        requestedAt: Instant,
    ): Candidate {
        val touchedSince = requestedAt.minus(TOUCHED_3_TO_14_DAYS_MAX_AGE).toEpochMilli()
        val touchedBefore = requestedAt.minus(TOUCHED_3_TO_14_DAYS_MIN_AGE).toEpochMilli()
        return candidates
            .filter { touchedAt(it) >= touchedSince && touchedAt(it) < touchedBefore }
            .maxWithOrNull(
                compareBy<Candidate> { promoRank(it, brandPromoCollections) }
                    .thenBy { touchedAt(it) }
                    .thenBy { it is FaireSourceCandidate },
            )
            ?: mostRecentlyTouchedPromo24hHeadStart(candidates)
    }

    fun brandCandidate(
        brandCart: BrandCart,
        brandPromoCollections: Map<Token<BRAND>, List<BrandPromoCollection>>,
    ): BrandCandidate {
        return BrandCandidate(
            brandCart = brandCart,
            priority = brandCartPriority(brandCart, brandPromoCollections),
        )
    }

    fun faireSourceCandidate(constituentCarts: List<BrandCart>): FaireSourceCandidate {
        return FaireSourceCandidate(
            constituentCarts = constituentCarts,
            priority = constituentCarts.maxOf { it.lastUpdatedByRetailerAt!! },
        )
    }

    fun isDismissalAtOrAfterCartTouch(
        dismissedAt: DateTime?,
        faireSourceLastUpdatedByRetailerAt: Long,
    ): Boolean = dismissedAt != null && dismissedAt.millis >= faireSourceLastUpdatedByRetailerAt

    fun brandCartPriority(
        brandCart: BrandCart,
        brandPromoCollections: Map<Token<BRAND>, List<BrandPromoCollection>>,
    ): Long {
        return brandCart.lastUpdatedByRetailerAt!!.plus(
            if (brandPromoCollections.containsKey(brandCart.brandToken!!.toToken())) {
                PROMOTION_BRAND_MILLISECOND_ADDITION
            } else {
                0
            },
        )
    }

    private fun touchedAt(candidate: Candidate): Long {
        return when (candidate) {
            is BrandCandidate -> candidate.brandCart.lastUpdatedByRetailerAt!!
            is FaireSourceCandidate -> candidate.constituentCarts.maxOf { it.lastUpdatedByRetailerAt!! }
        }
    }

    private fun promoRank(
        candidate: Candidate,
        brandPromoCollections: Map<Token<BRAND>, List<BrandPromoCollection>>,
    ): Int {
        if (candidate !is BrandCandidate) return NO_PROMO_RANK
        val promoCollections = brandPromoCollections[candidate.brandCart.brandToken!!.toToken<BRAND>()]
            ?: return NO_PROMO_RANK
        val touchedAt = touchedAt(candidate)
        return if (promoCollections.any { it.startAt?.let { startAt -> startAt > touchedAt } == true }) {
            PROMO_STARTED_AFTER_TOUCH_RANK
        } else {
            ANY_PROMO_RANK
        }
    }
}
