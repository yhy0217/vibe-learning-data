package com.faire.carts.availability

import com.faire.carts.availability.CartItemAvailabilityRules.UnavailableReason
import com.faire.carts.persistence.DbCartItem
import com.faire.carts.persistence.DbCartItemTableDef
import com.faire.common.Token
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapNotNullToSet
import com.faire.common.mapToSet
import com.faire.yawn.criteria.query.YawnQueryScopeWithWhere
import com.faire.yawn.query.YawnRestrictions

/**
 * Result of an availability resolution: the product-option tokens of unavailable single items and the
 * unavailable prepacks that should be filtered out of cart-item reads. Construct via
 * [CartItemAvailabilityResolver]; cart-item query helpers accept this type as a required parameter so
 * filtering cannot be skipped by accident.
 *
 * Use [AvailabilityFilter.NONE] only when the surrounding code path is not user-facing
 * (admin tools, backfills) — uses are grep-able and reviewable.
 */
internal data class AvailabilityFilter internal constructor(
    val unavailableProductOptionTokens: Set<Token<PRODUCT_OPTION>>,
    val unavailablePrepackTokens: Set<Token<PREPACK>>,
) {
    fun isEmpty(): Boolean = unavailableProductOptionTokens.isEmpty() && unavailablePrepackTokens.isEmpty()

    fun excludes(productOptionToken: Token<PRODUCT_OPTION>, prepackToken: Token<PREPACK>?): Boolean =
        productOptionToken in unavailableProductOptionTokens || prepackToken in unavailablePrepackTokens

    fun <T : CartItemAvailabilityFilterInput> apply(items: List<T>): List<T> =
        if (isEmpty()) items else items.filter { !excludes(it.productOptionToken, it.productCollectionToken) }

    companion object {
        val NONE: AvailabilityFilter = AvailabilityFilter(setOf(), setOf())

        fun unavailable(
            items: Collection<CartItemForAvailabilityCheck>,
            reasonsByCartItem: Map<Token<CART_ITEM>, UnavailableReason>,
        ): AvailabilityFilter {
            val unavailableItems = items.filter { it.cartItemToken in reasonsByCartItem }
            return AvailabilityFilter(
                unavailableProductOptionTokens = unavailableItems
                    .filter { it.prepackToken == null }
                    .mapToSet { it.productOptionToken },
                unavailablePrepackTokens = unavailableItems.mapNotNullToSet { it.prepackToken },
            )
        }
    }
}

internal fun <T : Any> YawnQueryScopeWithWhere<T, DbCartItem>.addAvailabilityFilter(
    cartItems: DbCartItemTableDef<T>,
    availabilityFilter: AvailabilityFilter,
) {
    if (availabilityFilter.unavailableProductOptionTokens.isNotEmpty()) {
        addNotIn(cartItems.productOptionToken, availabilityFilter.unavailableProductOptionTokens)
    }
    if (availabilityFilter.unavailablePrepackTokens.isNotEmpty()) {
        addOr(
            YawnRestrictions.isNull(cartItems.productCollectionToken),
            YawnRestrictions.notIn(cartItems.productCollectionToken, availabilityFilter.unavailablePrepackTokens),
        )
    }
}
