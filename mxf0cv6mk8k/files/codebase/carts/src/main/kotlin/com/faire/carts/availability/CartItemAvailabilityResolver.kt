package com.faire.carts.availability

import com.faire.carts.persistence.CartQueries
import com.faire.carts.v2.BrandInvoiceCartChecker
import com.faire.carts.v2.PurchaseOrderCartChecker
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.RETAILER
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Single front door for runtime cart-item availability resolution.
 *
 * Owns the "open a short read transaction → load filter inputs as a projection → run the
 * availability graph outside the transaction" discipline. The graph runs its own internal
 * read transactions on its own executor, so we deliberately close the loader transaction
 * before invoking it; nesting them would hold the outer connection open across the graph
 * call.
 *
 * Callers should run their pass-2 entity load in a separate transaction, filtering by the
 * returned [AvailabilityFilter]. Cart-item query helpers accept the filter as a required
 * parameter and push it into the SQL via `NOT IN`.
 */
@Singleton
internal class CartItemAvailabilityResolver @Inject constructor(
    private val transactor: Transactor,
    private val filterService: CartItemUnavailableFilterService,
    private val brandInvoiceCartChecker: BrandInvoiceCartChecker,
    private val purchaseOrderCartChecker: PurchaseOrderCartChecker,
) {
    /**
     * Resolves unavailable items for a cart, looking up the retailer from the cart row. Use when the
     * caller does not already have the retailer in scope.
     */
    fun resolveForCart(
        cartToken: Token<CART>,
        brandTokens: Collection<Token<BRAND>> = listOf(),
    ): AvailabilityFilter {
        val (retailerToken, filterInputs) = transactor.callPrimaryReadOnly { session ->
            val retailerToken = CartQueries.getRetailerTokenFromCartOrNull(session, cartToken)
            retailerToken to CartItemAvailabilityQueries.loadFilterInputs(
                session = session,
                cartToken = cartToken,
                brandTokens = brandTokens,
            )
        }
        return resolveForLoadedItems(cartToken, retailerToken, filterInputs)
    }

    /**
     * Resolves unavailable items for a cart when the caller already has the retailer (e.g. from session
     * data). Skips the cart-row lookup.
     */
    fun resolveForCart(
        cartToken: Token<CART>,
        retailerToken: Token<RETAILER>,
        brandTokens: Collection<Token<BRAND>> = listOf(),
    ): AvailabilityFilter {
        val filterInputs = transactor.callPrimaryReadOnly { session ->
            CartItemAvailabilityQueries.loadFilterInputs(
                session = session,
                cartToken = cartToken,
                brandTokens = brandTokens,
            )
        }
        return resolveForLoadedItems(cartToken, retailerToken, filterInputs)
    }

    /**
     * Batch variant: resolves unavailable items for many carts in a single pass. Groups items by retailer
     * so the availability graph runs once per unique retailer rather than once per cart.
     */
    fun resolveForCarts(cartTokens: Collection<Token<CART>>): Map<Token<CART>, AvailabilityFilter> {
        if (cartTokens.isEmpty()) return mapOf()

        val exemptCartTokens = cartTokens.filterTo(mutableSetOf()) { isExemptFromAvailabilityFilter(it) }
        val nonExemptCartTokens = cartTokens.filterNot { it in exemptCartTokens }

        val (retailerByCart, inputsByCart) = if (nonExemptCartTokens.isEmpty()) {
            mapOf<Token<CART>, Token<RETAILER>?>() to mapOf<Token<CART>, List<FilterInputDataWithCart>>()
        } else {
            transactor.callPrimaryReadOnly { session ->
                val retailerByCart = CartItemAvailabilityQueries.loadCartRetailerTokens(session, nonExemptCartTokens)
                val inputsByCart = CartItemAvailabilityQueries
                    .loadFilterInputsByCartTokens(session, nonExemptCartTokens)
                    .groupBy { it.cartToken }
                retailerByCart to inputsByCart
            }
        }

        val cartsByRetailer = retailerByCart.entries
            .filter { it.value != null }
            .groupBy({ it.value!! }, { it.key })
        val filtersByRetailer = cartsByRetailer.mapValues { (_, cartsForRetailer) ->
            val items = cartsForRetailer.flatMap { inputsByCart[it].orEmpty() }
            filterService.getFilter(items.map { it.toAvailabilityCheck() })
        }

        return cartTokens.associateWith { cartToken ->
            if (cartToken in exemptCartTokens) {
                AvailabilityFilter.NONE
            } else {
                val retailerToken = retailerByCart[cartToken]
                filtersByRetailer[retailerToken] ?: AvailabilityFilter.NONE
            }
        }
    }

    /**
     * Resolves unavailable items for the retailer's active brand cart for [brandToken]. Reads from
     * replica — the context-panel display path is the only caller and tolerates eventual
     * consistency.
     */
    fun resolveForActiveBrandCart(
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
    ): AvailabilityFilter {
        val result = transactor.callReplicaReadOnly { session ->
            CartItemAvailabilityQueries.loadFilterInputsForActiveBrandCart(session, retailerToken, brandToken)
        }
        val cartToken = result?.cartToken ?: return AvailabilityFilter.NONE
        return resolveForLoadedItems(cartToken, retailerToken, result.items)
    }

    /**
     * Resolves unavailable items from cart-item data the caller has already loaded as part of its own
     * pass-1 query. Avoids the extra projection round-trip when the caller's pass-1 read
     * already includes the four fields required by [CartItemAvailabilityFilterInput].
     */
    fun resolveForLoadedItems(
        cartToken: Token<CART>,
        retailerToken: Token<RETAILER>?,
        filterInputs: Collection<CartItemAvailabilityFilterInput>,
    ): AvailabilityFilter {
        if (retailerToken == null || filterInputs.isEmpty()) return AvailabilityFilter.NONE
        if (isExemptFromAvailabilityFilter(cartToken)) return AvailabilityFilter.NONE
        return filterService.getFilter(items = filterInputs.map { it.toAvailabilityCheck() })
    }

    private fun CartItemAvailabilityFilterInput.toAvailabilityCheck(): CartItemForAvailabilityCheck =
        CartItemForAvailabilityCheck(
            cartItemToken = cartItemToken,
            productToken = productToken,
            productOptionToken = productOptionToken,
            prepackToken = productCollectionToken,
        )

    /** Brand-invoice and purchase-order carts are exempt from live-availability filtering. */
    private fun isExemptFromAvailabilityFilter(cartToken: Token<CART>): Boolean {
        return purchaseOrderCartChecker.isCartForPurchaseOrder(cartToken) ||
            brandInvoiceCartChecker.isCartForBrandInvoice(cartToken)
    }
}
