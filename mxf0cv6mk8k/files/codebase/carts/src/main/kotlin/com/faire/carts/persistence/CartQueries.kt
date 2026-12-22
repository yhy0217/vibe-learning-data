package com.faire.carts.persistence

import com.faire.carts.BrandCartProtoDataProjection
import com.faire.carts.availability.AvailabilityFilter
import com.faire.carts.availability.addAvailabilityFilter
import com.faire.carts.persistence.BrandCartQueries.addBrandCartSorting
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.protos.ShippingWindow
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.carts.BrandCart
import com.faire.proto.carts.BrandCartWithoutItemsField
import com.faire.proto.carts.BrandCartsSortBy
import com.faire.proto.data.FulfilledByFaireBenefitsType
import com.faire.shipments.CartItemForShippingCostEstimation
import com.faire.yawn.project.YawnProjection
import com.faire.yawn.query.YawnRestrictions
import org.hibernate.sql.JoinType
import org.joda.money.CurrencyUnit

internal object CartQueries : EntityWithTokenQueries<DbCart, CART>(DbCart::class.java) {
    fun getCartItemsByProductOptions(
        session: ReadSession,
        dbCart: DbCart,
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
    ): List<DbCartItem> {
        // We make 2 queries to allow us to use an index
        val positiveQuantityItems = session.createYawnCriteria(DbCartItemTable) { cartItems ->
            addEq(cartItems.cartToken, dbCart.token)
            addEq(cartItems.hasPositiveQuantity, true)
            addIn(cartItems.productOptionToken, productOptionTokens)
            addIsNull(cartItems.checkedOutAt)
        }.list()
        val nonPositiveQuantityItems = session.createYawnCriteria(DbCartItemTable) { cartItems ->
            addEq(cartItems.cartToken, dbCart.token)
            addEq(cartItems.hasPositiveQuantity, false)
            addIn(cartItems.productOptionToken, productOptionTokens)
            addIsNull(cartItems.checkedOutAt)
        }.list()
        return positiveQuantityItems + nonPositiveQuantityItems
    }

    fun getBrandCarts(
        session: ReadSession,
        cartToken: Token<CART>,
        brandCartTokens: Collection<Token<BRAND_CART>> = listOf(),
        brandTokens: Collection<Token<BRAND>> = listOf(),
    ): Set<DbBrandCart> {
        return session.createYawnCriteria(DbBrandCartTable) { brandCarts ->
            addEq(brandCarts.cartToken, cartToken)
            addIsNull(brandCarts.checkedOutAt)
            addOr(
                YawnRestrictions.`in`(brandCarts.token, brandCartTokens),
                YawnRestrictions.`in`(brandCarts.brandToken, brandTokens),
            )
        }.set()
    }

    fun findAllItemsWithPositiveQuantityForBrands(
        session: ReadSession,
        cartToken: Token<CART>,
        brandTokens: Collection<Token<BRAND>>,
    ): List<DbCartItem> {
        return session.createYawnCriteria(DbCartItemTable) { cartItems ->
            // Eager load related entities
            join(cartItems.brand)
            join(cartItems.product)
            join(cartItems.productOption)
            join(cartItems.productCollection, joinType = JoinType.LEFT_OUTER_JOIN)

            addEq(cartItems.hasPositiveQuantity, true)
            addEq(cartItems.cartToken, cartToken)
            addIn(cartItems.brandToken, brandTokens)
        }.list()
    }

    fun findAllItemsWithPositiveQuantityForBrandsLight(
        session: ReadSession,
        cartToken: Token<CART>,
        brandTokens: Collection<Token<BRAND>>,
    ): List<CartEstimateInfo> {
        return session.createYawnProjectedCriteria(DbCartItemTable) { cartItems ->
            addEq(cartItems.hasPositiveQuantity, true)
            addEq(cartItems.cartToken, cartToken)
            addIn(cartItems.brandToken, brandTokens)
            addIsNull(cartItems.checkedOutAt)

            project(
                CartEstimateInfoProjection.create(
                    cartToken = cartItems.cartToken,
                    brandToken = cartItems.brandToken,
                    token = cartItems.token,
                    productOptionToken = cartItems.productOptionToken,
                    productToken = cartItems.productToken,
                    quantity = cartItems.quantity,
                ),
            )
        }.list()
    }

    fun getCartItemProductOptionTokensByProductOptions(
        session: ReadSession,
        dbCart: DbCart,
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
    ): Set<Token<PRODUCT_OPTION>> {
        // We make 2 queries to allow us to use an index
        val positiveQuantityItems = session.createYawnProjectedCriteria(DbCartItemTable) { cartItems ->
            addEq(cartItems.cartToken, dbCart.token)
            addEq(cartItems.hasPositiveQuantity, true)
            addIn(cartItems.productOptionToken, productOptionTokens)
            project(cartItems.productOptionToken)
        }.list()
        val nonPositiveQuantityItems = session.createYawnProjectedCriteria(DbCartItemTable) { cartItems ->
            addEq(cartItems.cartToken, dbCart.token)
            addEq(cartItems.hasPositiveQuantity, false)
            addIn(cartItems.productOptionToken, productOptionTokens)
            project(cartItems.productOptionToken)
        }.list()
        return (positiveQuantityItems + nonPositiveQuantityItems).toSet()
    }

    fun findOpenSizingItemsForProducts(
        session: ReadSession,
        cartToken: Token<CART>,
        productTokens: List<Token<PRODUCT>>,
    ): List<DbCartItem> {
        return session.createYawnCriteria(DbCartItemTable) { cartItems ->
            // Eager load related entities
            join(cartItems.productOption)
            join(cartItems.customizations, joinType = JoinType.LEFT_OUTER_JOIN)
            val products = join(cartItems.product)

            addEq(cartItems.cartToken, cartToken)
            addIn(products.token, productTokens)
            addGt(products.perStyleMinOrderQuantity, 0L)
            addEq(cartItems.hasPositiveQuantity, true)
        }.list()
    }

    fun getCartItemsForBrands(
        session: ReadSession,
        cartToken: Token<CART>,
        brandTokens: Collection<Token<BRAND>>,
        availabilityFilter: AvailabilityFilter,
        includeDeleted: Boolean = false,
        excludeSavedForLater: Boolean = false,
        includeOnlySelectedItems: Boolean = false,
    ): List<DbCartItem> {
        return session.createYawnCriteria(DbCartItemTable) { cartItems ->
            val cartItemTaxDetails = join(cartItems.cartItemTaxDetails, joinType = JoinType.LEFT_OUTER_JOIN)
            join(cartItemTaxDetails.taxDetail, joinType = JoinType.LEFT_OUTER_JOIN)
            join(cartItems.customizations, joinType = JoinType.LEFT_OUTER_JOIN)

            addEq(cartItems.cartToken, cartToken)
            if (brandTokens.isNotEmpty()) {
                addIn(cartItems.brandToken, brandTokens)
            }
            if (!includeDeleted) {
                addEq(cartItems.hasPositiveQuantity, true)
            }
            if (excludeSavedForLater) {
                addEq(cartItems.savedForLater, false)
            }
            if (includeOnlySelectedItems) {
                addEq(cartItems.selected, true)
            }
            addAvailabilityFilter(cartItems, availabilityFilter)
            addIsNull(cartItems.checkedOutAt)
        }.list()
    }

    /**
     * Optimized version of getBrandCarts that uses projections to load only the data needed
     * to create a BrandCart proto (without items).
     */
    fun getWiredBrandCarts(
        session: ReadSession,
        cartToken: Token<CART>,
        brandTokens: Collection<Token<BRAND>>,
        state: BrandCart.State?,
        isFaireSourceEligibleRetailer: Boolean,
        includeAutoRemovedBrandCarts: Boolean,
        sortBrandCartsBy: List<BrandCartsSortBy>,
    ): List<BrandCartWithoutItemsField> {
        return session.createYawnProjectedCriteria(DbBrandCartTable) { brandCarts ->
            addEq(brandCarts.cartToken, cartToken)
            if (includeAutoRemovedBrandCarts) {
                addOr(
                    YawnRestrictions.eq(brandCarts.hasPositiveQuantityItem, true),
                    YawnRestrictions.eq(brandCarts.hasActiveRemovalResolution, true),
                )
            } else {
                addEq(brandCarts.hasPositiveQuantityItem, true)
            }

            if (brandTokens.isEmpty() && isFaireSourceEligibleRetailer) {
                addOr(
                    YawnRestrictions.isNull(brandCarts.fulfilledByFaireBenefitsType),
                    YawnRestrictions.ne(
                        brandCarts.fulfilledByFaireBenefitsType,
                        FulfilledByFaireBenefitsType.FULFILLED_BY_FAIRE_LAUNCH_BENEFITS,
                    ),
                )
            }

            if (brandTokens.isNotEmpty()) {
                addIn(brandCarts.brandToken, brandTokens)
            }

            if (state != null) {
                addEq(brandCarts.state, state)
            } else {
                addNotEq(brandCarts.state, BrandCart.State.CHECKED_OUT)
            }

            addBrandCartSorting(brandCarts, sortBrandCartsBy)

            project(
                BrandCartProtoDataProjection.create(
                    token = brandCarts.token,
                    brandToken = brandCarts.brandToken,
                    state = brandCarts.state,
                    checkedOutAt = brandCarts.checkedOutAt,
                    requestedShipDate = brandCarts.requestedShipDate,
                    eligibleForInsider = brandCarts.eligibleForInsider,
                    nudgeShowTime = brandCarts.nudgeShowTime,
                    lastUpdatedByRetailerAt = brandCarts.lastUpdatedByRetailerAt,
                    lastItemAddedAt = brandCarts.lastItemAddedAt,
                    fulfilledByFaireBenefitsType = brandCarts.fulfilledByFaireBenefitsType,
                ),
            )
        }.list().map { it.toBrandCartWithoutItemsField() }
    }

    fun getRetailerTokenFromCart(session: ReadSession, cartToken: Token<CART>): Token<TokenType.RETAILER> {
        return getRetailerTokenFromCartOrNull(session, cartToken)!!
    }

    fun getRetailerTokenFromCartOrNull(session: ReadSession, cartToken: Token<CART>): Token<TokenType.RETAILER>? {
        return session.createYawnProjectedCriteria(DbCartTable) { cart ->
            addEq(cart.token, cartToken)
            project(cart.retailerToken)
        }.uniqueResult()
    }

    fun getRetailerCurrency(session: ReadSession, cartToken: Token<CART>): CurrencyUnit? {
        return session.createYawnProjectedCriteria(DbCartTable) { carts ->
            addEq(carts.token, cartToken)
            val retailers = join(carts.retailer)
            project(retailers.currencyUnit)
        }.uniqueResult()
    }

    fun getCartRetailerAndVersionOrNull(session: ReadSession, cartToken: Token<CART>): CartRetailerAndVersion? {
        return session.createYawnProjectedCriteria(DbCartTable) { carts ->
            addEq(carts.token, cartToken)
            val retailers = join(carts.retailer, JoinType.LEFT_OUTER_JOIN)
            project(
                CartRetailerAndVersionProjection.create(
                    retailerToken = carts.retailerToken,
                    retailerCurrency = retailers.currencyUnit,
                    version = carts.version,
                ),
            )
        }.uniqueResult()
    }
}

@YawnProjection
data class CartRetailerAndVersion(
    val retailerToken: Token<TokenType.RETAILER>?,
    val retailerCurrency: CurrencyUnit?,
    val version: Long,
)

@YawnProjection
data class CartEstimateInfo(
    val cartToken: Token<CART>,
    val brandToken: Token<BRAND>,
    val token: Token<TokenType.CART_ITEM>,
    val productOptionToken: Token<PRODUCT_OPTION>,
    val productToken: Token<PRODUCT>,
    val quantity: Long,
) {
    fun toCartItemForShippingCostEstimation(shippingWindow: ShippingWindow?): CartItemForShippingCostEstimation {
        return CartItemForShippingCostEstimation(
            token = token,
            brandToken = brandToken,
            cartToken = cartToken,
            product = productToken,
            productOptionToken = productOptionToken,
            quantity = quantity,
            shippingWindow = shippingWindow,
        )
    }
}
