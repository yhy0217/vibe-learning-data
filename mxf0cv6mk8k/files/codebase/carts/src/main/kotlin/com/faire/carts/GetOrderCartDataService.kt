package com.faire.carts

import com.faire.carts.availability.CartItemAvailabilityResolver
import com.faire.carts.persistence.CartQueries
import com.faire.carts.persistence.DbBrandCartTable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.mapNotNullToSet
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class GetOrderCartDataService @Inject constructor(
    private val transactor: Transactor,
    private val orderCartValidators: MutableSet<OrderCartValidator>,
    private val validateCartItemsForOrderService: ValidateCartItemsForOrderService,
    private val wireAdapter: WireAdapter,
    private val availabilityResolver: CartItemAvailabilityResolver,
) {
    fun get(
        cartToken: Token<CART>,
        brandTokens: Collection<Token<BRAND>>,
        includeOnlySelectedItems: Boolean,
    ): OrderCartData {
        val availabilityFilter = availabilityResolver.resolveForCart(cartToken, brandTokens)

        val (leanCart, items, validationParams) = transactor.callPrimaryReadOnly { session: ReadSession ->
            val dbCart = CartQueries.findByToken(session, cartToken)
            val dbBrandCarts = session.createYawnCriteria(DbBrandCartTable) { brandCarts ->
                addEq(brandCarts.cartToken, dbCart.token)
                if (brandTokens.isNotEmpty()) {
                    addIn(brandCarts.brandToken, brandTokens)
                }
            }.list()

            val dbCartItems = CartQueries.getCartItemsForBrands(
                session = session,
                cartToken = cartToken,
                brandTokens = brandTokens,
                availabilityFilter = availabilityFilter,
                excludeSavedForLater = true,
                includeOnlySelectedItems = includeOnlySelectedItems,
            )
            val items = wireAdapter.toWire(dbCartItems)
            val customizedCartItemTokens = items.mapNotNullToSet { item ->
                item.cartItem?.takeIf { it.customizations.isNotEmpty() }?.token?.toToken<CART_ITEM>()
            }

            val leanCart = dbCart.toLeanCart(
                filteredBrandCarts = dbBrandCarts,
                prefilteredCartItems = dbCartItems,
                customizedCartItemTokens = customizedCartItemTokens,
            )

            val validationParams = validateCartItemsForOrderService.loadValidationParams(
                session = session,
                dbCart = dbCart,
                dbCartItems = dbCartItems,
                itemTokensToValidate = dbCartItems.map { it.token },
            )

            Triple(leanCart, items, validationParams)
        }

        // TODO(sumit): we can likely use producer framework on the validators
        val validationResult = orderCartValidators.firstNotNullOfOrNull { it.validateCartItemsForOrder(validationParams) }

        return OrderCartData(
            leanCart = leanCart,
            itemsWithoutProductFields = items,
            cartOrderValidationFailure = validationResult,
            includeOnlySelectedItems = includeOnlySelectedItems,
        )
    }
}
