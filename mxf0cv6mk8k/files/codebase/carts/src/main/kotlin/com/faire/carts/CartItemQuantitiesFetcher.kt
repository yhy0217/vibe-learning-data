package com.faire.carts

import com.faire.carts.CartItemIndividualOrMergedPrepackKey.CartItemMergedPrepackKey
import com.faire.carts.persistence.DbCartItemTable
import com.faire.carts.persistence.ProductCollectionQueries
import com.faire.carts.v2.getCartItemUniqueKey
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.core.cache.WireAdapter
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.ItemCustomization
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.sql.JoinType

@Singleton
internal class CartItemQuantitiesFetcher @Inject constructor(
    private val wireAdapter: WireAdapter,
) {
    fun getCartItemQuantitiesByKey(
        session: ReadSession,
        cartToken: Token<CART>,
        brandTokens: List<Token<BRAND>> = listOf(),
    ): Map<CartItemIndividualOrMergedPrepackKey, CartItemQuantity> {
        val unmergedCartItemQuantities = session.createYawnCriteria(DbCartItemTable) { cartItems ->
            join(cartItems.customizations, JoinType.LEFT_OUTER_JOIN) // eager load
            val brandCarts = join(cartItems.brandCart)
            addEq(brandCarts.cartToken, cartToken)
            addIn(brandCarts.brandToken, brandTokens)
        }.list().map { dbCartItem ->
            CartItemQuantity(
                cartItemKey = dbCartItem.getCartItemUniqueKey(),
                quantity = dbCartItem.quantity,
                customizations = dbCartItem.customizations.map { wireAdapter.toWire(it) },
            )
        }

        val (unmergedPrepackCartItemQuantities, individualCartItemQuantities) = unmergedCartItemQuantities
            .partition { quantity -> quantity.cartItemKey is CartItemMergedPrepackKey }
        val unmergedPrepackCartItemQuantitiesByKey = unmergedPrepackCartItemQuantities.groupBy {
            it.cartItemKey as CartItemMergedPrepackKey
        }

        val productCollectionTokens = unmergedPrepackCartItemQuantitiesByKey.map { (key, _) -> key.productCollectionToken }

        val itemQuantityPerPrepack = ProductCollectionQueries.getPrepackItemQuantityByToken(
            session = session,
            productCollectionTokens = productCollectionTokens,
        )

        val mergedPrepackQuantities = unmergedPrepackCartItemQuantitiesByKey
            .mapValues { (key, cartItemQuantities) ->
                val quantityPerPrepack = itemQuantityPerPrepack.getValue(key.productCollectionToken)
                val quantity = cartItemQuantities.sumOf { it.quantity } / quantityPerPrepack
                CartItemQuantity(
                    cartItemKey = key,
                    quantity = quantity,
                    customizations = cartItemQuantities.first().customizations,
                )
            }
        return mergedPrepackQuantities + individualCartItemQuantities.associateBy { it.cartItemKey }
    }

    data class CartItemQuantity(
        // unique identifiers
        val cartItemKey: CartItemIndividualOrMergedPrepackKey,
        val quantity: Long,
        // needed by callers to update the correct item as we don't use this key to determine customization uniqueness
        // in updateCart yet - we use the itemCustomizationToken instead
        val customizations: List<ItemCustomization>,
    )
}
