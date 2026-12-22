package com.faire.promocodes

import com.faire.carts.persistence.DbOrderPromoCodeTable
import com.faire.carts.persistence.DbOrderTable
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.Order.State.CANCELED
import com.faire.proto.data.Order.State.PROCESSING
import com.faire.yawn.Yawn
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Read consistency: replica. Matches [com.faire.promocodes.BackendPromoCodeUsageChecker] (the
 * monolith's implementation of this same interface) field for field: both key off
 * [com.faire.orders.PromoCodeQueries.hasUsedPromoCode]'s code-string matching and order-state
 * gating — a non-strict single-use code is releasable once its order is canceled, while a
 * [PromoCodeType.STRICT_SINGLE_USE_PROMO_CODE_STRINGS] code stays consumed through cancellation
 * (to avoid double-dipping on a credit that gets moved back to the retailer's balance).
 *
 * This interface is never called with a brand-scoped code today — every current caller
 * ([com.faire.retailers.amex.RealAmexSignupDiscountChecker]) passes a reserved [PromoCodeType]
 * name — so the code-string matching here is not a precision loss relative to the monolith. The token-precise
 * [com.faire.orders.PromoCodeQueries.hasUsedPromoCodeByToken] is a separate call path used only by
 * [com.faire.promocodes.RealPromoCodeCartItemValidator]'s own per-candidate check, which has no
 * carts equivalent yet.
 */
@Singleton
internal class CartsPromoCodeUsageChecker @Inject constructor(
    private val transactor: Transactor,
) : PromoCodeUsageChecker {
    override fun hasUsedPromoCode(retailerToken: Token<RETAILER>, promoCode: String): Boolean {
        val qualifyingStates = if (promoCode in PromoCodeType.STRICT_SINGLE_USE_PROMO_CODE_STRINGS) {
            setOf(PROCESSING, CANCELED)
        } else {
            setOf(PROCESSING)
        }

        val orderTokensCriteria = Yawn.createProjectedDetachedCriteria(DbOrderPromoCodeTable) { orderPromoCode ->
            addEq(orderPromoCode.retailerToken, retailerToken)
            addEq(orderPromoCode.cid.code, promoCode)
            project(orderPromoCode.cid.orderToken)
        }

        return transactor.callReplicaReadOnly { session ->
            session.createYawnCriteria(DbOrderTable) { orders ->
                addIn(orders.token, orderTokensCriteria)
                addIn(orders.state, qualifyingStates)
            }.exists()
        }
    }
}
