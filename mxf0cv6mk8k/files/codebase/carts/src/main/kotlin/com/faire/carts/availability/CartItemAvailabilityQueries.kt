package com.faire.carts.availability

import com.faire.carts.persistence.CrdbConstants
import com.faire.carts.persistence.DbBrandCartTable
import com.faire.carts.persistence.DbCartItemTable
import com.faire.carts.persistence.DbCartTable
import com.faire.carts.persistence.DbProductCollectionItemTable
import com.faire.carts.persistence.DbRetailerTable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.carts.BrandCart
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCollection
import com.faire.yawn.project.YawnProjection

/**
 * Projection-only queries that load the minimum cart-item data the availability graph needs.
 * Skips the tax-detail / customization fetch-joins that callers don't need before the graph
 * runs, so the pre-graph round-trip is cheap.
 */
internal object CartItemAvailabilityQueries {
    fun loadFilterInputs(
        session: ReadSession,
        cartToken: Token<CART>,
        brandTokens: Collection<Token<BRAND>> = listOf(),
    ): List<FilterInputData> {
        return session.createYawnProjectedCriteria(DbCartItemTable) { cartItems ->
            addEq(cartItems.cartToken, cartToken)
            addEq(cartItems.hasPositiveQuantity, true)
            addIsNull(cartItems.checkedOutAt)
            if (brandTokens.isNotEmpty()) {
                addIn(cartItems.brandToken, brandTokens)
            }
            addEq(cartItems.savedForLater, false)
            project(
                FilterInputDataProjection.create(
                    cartItemToken = cartItems.token,
                    productOptionToken = cartItems.productOptionToken,
                    productToken = cartItems.productToken,
                    productCollectionToken = cartItems.productCollectionToken,
                ),
            )
        }.list()
    }

    /**
     * Batch variant for [CartItemAvailabilityResolver.resolveForCarts]. Returns one
     * filter input row per matching cart item, including its owning cart token.
     */
    fun loadFilterInputsByCartTokens(
        session: ReadSession,
        cartTokens: Collection<Token<CART>>,
    ): List<FilterInputDataWithCart> {
        if (cartTokens.isEmpty()) return listOf()
        return session.createYawnProjectedCriteria(DbCartItemTable) { cartItems ->
            addIn(cartItems.cartToken, cartTokens)
            addEq(cartItems.hasPositiveQuantity, true)
            addIsNull(cartItems.checkedOutAt)
            project(
                FilterInputDataWithCartProjection.create(
                    cartToken = cartItems.cartToken,
                    cartItemToken = cartItems.token,
                    productOptionToken = cartItems.productOptionToken,
                    productToken = cartItems.productToken,
                    productCollectionToken = cartItems.productCollectionToken,
                ),
            )
        }.list()
    }

    /**
     * Variant for [CartItemAvailabilityResolver.resolveForActiveBrandCart]. Resolves the
     * retailer's active cart, then the latest non-checked-out brand cart for that
     * (cart, brand), then projects filter inputs for the brand cart's items. Returns
     * `null` if the retailer has no active cart or no active brand cart for [brandToken];
     * returns a result with the resolved cart token and items (possibly empty) otherwise.
     */
    fun loadFilterInputsForActiveBrandCart(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
    ): ActiveBrandCartFilterResult? {
        val cartToken = session.createYawnProjectedCriteria(DbRetailerTable) { retailers ->
            addEq(retailers.token, retailerToken)
            project(retailers.cartToken)
        }.uniqueResult() ?: return null

        val activeBrandCartToken = session.createYawnProjectedCriteria(DbBrandCartTable) { brandCarts ->
            addEq(brandCarts.cartToken, cartToken)
            addEq(brandCarts.brandToken, brandToken)
            addNotEq(brandCarts.state, BrandCart.State.CHECKED_OUT)
            addEq(brandCarts.hasPositiveQuantityItem, true)
            orderDesc(brandCarts.updatedAt)
            project(brandCarts.token)
        }.first() ?: return null

        val items = session.createYawnProjectedCriteria(DbCartItemTable) { cartItems ->
            addEq(cartItems.brandCartToken, activeBrandCartToken)
            addEq(cartItems.hasPositiveQuantity, true)
            addIsNull(cartItems.checkedOutAt)
            project(
                FilterInputDataProjection.create(
                    cartItemToken = cartItems.token,
                    productOptionToken = cartItems.productOptionToken,
                    productToken = cartItems.productToken,
                    productCollectionToken = cartItems.productCollectionToken,
                ),
            )
        }.list()

        return ActiveBrandCartFilterResult(cartToken = cartToken, items = items)
    }

    fun loadActivePrepackItems(
        session: ReadSession,
        prepackTokens: Collection<Token<PREPACK>>,
    ): List<ActivePrepackItem> {
        return prepackTokens.chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE).flatMap { chunk ->
            session.createYawnProjectedCriteria(DbProductCollectionItemTable) { collectionItems ->
                val productCollections = join(collectionItems.productCollection)
                val productOptions = join(collectionItems.productOption)
                addIn(productCollections.token, chunk)
                addEq(productCollections.type, ProductCollection.Type.PREPACK)
                addEq(productCollections.state, ProductCollection.State.PUBLISHED)
                addNotEq(productOptions.lifecycleState, Product.LifecycleState.SOFT_DELETED)
                project(
                    ActivePrepackItemProjection.create(
                        prepackToken = productCollections.token,
                        productOptionToken = productOptions.token,
                        quantityPerPack = collectionItems.quantity,
                    ),
                )
            }.list()
        }
    }

    fun findRetailerTokenForCartItem(session: ReadSession, cartItemToken: Token<CART_ITEM>): Token<RETAILER>? {
        return session.createYawnProjectedCriteria(DbCartItemTable) { cartItems ->
            addEq(cartItems.token, cartItemToken)
            val carts = join(cartItems.cart)
            project(carts.retailerToken)
        }.uniqueResult()
    }

    fun loadCartRetailerTokens(
        session: ReadSession,
        cartTokens: Collection<Token<CART>>,
    ): Map<Token<CART>, Token<RETAILER>?> {
        if (cartTokens.isEmpty()) return mapOf()
        return session.createYawnProjectedCriteria(DbCartTable) { cart ->
            addIn(cart.token, cartTokens)
            project(
                CartRetailerProjection.create(
                    cartToken = cart.token,
                    retailerToken = cart.retailerToken,
                ),
            )
        }.list().associate { it.cartToken to it.retailerToken }
    }
}

@YawnProjection
internal data class FilterInputData(
    override val cartItemToken: Token<CART_ITEM>,
    override val productOptionToken: Token<PRODUCT_OPTION>,
    override val productToken: Token<PRODUCT>,
    override val productCollectionToken: Token<PREPACK>?,
) : CartItemAvailabilityFilterInput

@YawnProjection
internal data class FilterInputDataWithCart(
    val cartToken: Token<CART>,
    override val cartItemToken: Token<CART_ITEM>,
    override val productOptionToken: Token<PRODUCT_OPTION>,
    override val productToken: Token<PRODUCT>,
    override val productCollectionToken: Token<PREPACK>?,
) : CartItemAvailabilityFilterInput

@YawnProjection
internal data class CartRetailer(
    val cartToken: Token<CART>,
    val retailerToken: Token<RETAILER>?,
)

@YawnProjection
internal data class ActivePrepackItem(
    val prepackToken: Token<PREPACK>,
    val productOptionToken: Token<PRODUCT_OPTION>,
    val quantityPerPack: Long,
)

internal data class ActiveBrandCartFilterResult(
    val cartToken: Token<CART>,
    val items: List<FilterInputData>,
)
