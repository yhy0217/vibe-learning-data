package com.faire.carts.persistence

import com.faire.carts.CartItemProtoData
import com.faire.carts.CartItemProtoDataProjection
import com.faire.carts.issues.CartItemDataForValidation
import com.faire.carts.issues.CartItemDataForValidationProjection
import com.faire.carts.issues.auto_resolution.ResolutionType
import com.faire.carts.persistence.CrdbConstants
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.carts.BrandCart
import com.faire.proto.carts.BrandCart.State.ACTIVE
import com.faire.proto.carts.BrandCart.State.SAVED_FOR_LATER
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption.OrderabilityType
import com.faire.yawn.project.YawnProjection
import com.faire.yawn.project.YawnProjections
import com.faire.yawn.query.YawnRestrictions
import org.hibernate.sql.JoinType
import org.joda.time.DateTime

internal object CartItemQueries : EntityWithTokenQueries<DbCartItem, CART_ITEM>(DbCartItem::class.java) {

    fun getCartItemsForCartTotals(
        session: ReadSession,
        cartToken: Token<CART>,
        brandTokensFilter: Collection<Token<BRAND>>,
    ): List<CartItemForCartTotals> {
        return session.createYawnProjectedCriteria(DbCartItemTable) { cartItems ->
            addEq(cartItems.cartToken, cartToken)
            addEq(cartItems.hasPositiveQuantity, true)
            addEq(cartItems.savedForLater, false)
            if (brandTokensFilter.isNotEmpty()) {
                addIn(cartItems.brandToken, brandTokensFilter)
            }
            project(
                CartItemForCartTotalsProjection.create(
                    cartItemToken = cartItems.token,
                    brandToken = cartItems.brandToken,
                    productToken = cartItems.productToken,
                    productOptionToken = cartItems.productOptionToken,
                    productCollectionToken = cartItems.productCollectionToken,
                    priceCents = cartItems.priceCents,
                    currency = cartItems.currency,
                    quantity = cartItems.quantity,
                    includesTester = cartItems.includesTester,
                    testerPriceCents = cartItems.testerPriceCents,
                ),
            )
        }.list()
    }

    fun getCartItemsProductTokenInCart(
        session: ReadSession,
        cartToken: Token<CART>,
        addedAfter: DateTime?,
        brandToken: Token<BRAND>?,
        maxResults: Int,
    ): List<ProductTokenAddedToCartAt> {
        return session.createYawnProjectedCriteria(DbCartItemTable) { cartItems ->
            val products = join(cartItems.product)
            addEq(cartItems.cartToken, cartToken)
            addEq(cartItems.hasPositiveQuantity, true)
            if (addedAfter != null) {
                addGe(cartItems.addedToCartAt, addedAfter)
            }
            addEq(products.lifecycleState, Product.LifecycleState.PUBLISHED)
            addEq(products.state, Product.State.FOR_SALE)
            if (brandToken != null) {
                addEq(cartItems.brandToken, brandToken)
            }
            project(
                ProductTokenAddedToCartAtProjection.create(
                    productToken = YawnProjections.groupBy(cartItems.productToken),
                    addedToCartAt = YawnProjections.max(cartItems.addedToCartAt),
                ),
            )
        }.list()
            .sortedByDescending { it.addedToCartAt }
            .take(maxResults)
    }

    fun getCartItems(
        session: ReadSession,
        cartToken: Token<CART>,
        brandTokens: Collection<Token<BRAND>>,
    ): List<DbCartItem> {
        return session.createYawnCriteria(DbCartItemTable) { cartItems ->
            addEq(cartItems.cartToken, cartToken)
            addIn(cartItems.brandToken, brandTokens)
            addEq(cartItems.hasPositiveQuantity, true)
            addIsNull(cartItems.checkedOutAt)
        }.list()
    }

    fun getCartItemTokensForBrands(
        session: ReadSession,
        cartToken: Token<CART>,
        brandTokens: Collection<Token<BRAND>>,
    ): Map<Token<BRAND>, List<Token<CART_ITEM>>> {
        return session.createYawnProjectedCriteria(DbCartItemTable) { cartItems ->
            addEq(cartItems.cartToken, cartToken)
            addIn(cartItems.brandToken, brandTokens)
            addEq(cartItems.hasPositiveQuantity, true)
            addIsNull(cartItems.checkedOutAt)
            project(YawnProjections.pair(cartItems.brandToken, cartItems.token))
        }.list().groupBy({ it.first }, { it.second })
    }

    fun getCartItemsDataForProto(
        session: ReadSession,
        cartToken: Token<CART>,
        brandTokens: Collection<Token<BRAND>>,
    ): List<CartItemProtoData> {
        return session.createYawnProjectedCriteria(DbCartItemTable) { cartItems ->
            addIn(cartItems.brandToken, brandTokens)
            positiveQuantityItemsInCart(cartItems, cartToken)
            addIsNull(cartItems.checkedOutAt)
            addEq(cartItems.savedForLater, false)
            project(
                CartItemProtoDataProjection.create(
                    cartItemToken = cartItems.token,
                    brandToken = cartItems.brandToken,
                    productToken = cartItems.productToken,
                    productOptionToken = cartItems.productOptionToken,
                    productCollectionToken = cartItems.productCollectionToken,
                    priceCents = cartItems.priceCents,
                    retailPriceCents = cartItems.retailPriceCents,
                    testerPriceCents = cartItems.testerPriceCents,
                    currency = cartItems.currency,
                    includesTester = cartItems.includesTester,
                    quantity = cartItems.quantity,
                    addedToCartAt = cartItems.addedToCartAt,
                    lastModifiedByRetailerAt = cartItems.lastModifiedByRetailerAt,
                    updatedAt = cartItems.updatedAt,
                    brandCartToken = cartItems.brandCartToken,
                    createdAt = cartItems.createdAt,
                    checkedOutAt = cartItems.checkedOutAt,
                    selected = cartItems.selected,
                ),
            )
        }.list()
    }

    fun getAllCartItemsForCart(
        session: ReadSession,
        cartToken: Token<CART>,
    ): List<DbCartItem> {
        return session.createYawnCriteria(DbCartItemTable) { cartItems ->
            addEq(cartItems.cartToken, cartToken)
            addEq(cartItems.hasPositiveQuantity, true)
        }.list()
    }

    fun findProductTokensInCart(
        session: ReadSession,
        cartToken: Token<CART>,
        productTokens: Collection<Token<PRODUCT>>,
        brandToken: Token<BRAND>? = null,
    ): Set<Token<PRODUCT>> {
        if (productTokens.isEmpty()) return setOf()
        return session.createYawnProjectedCriteria(DbCartItemTable) { cartItems ->
            addEq(cartItems.cartToken, cartToken)
            addEq(cartItems.hasPositiveQuantity, true)
            addIsNull(cartItems.checkedOutAt)
            addIn(cartItems.productToken, productTokens)
            if (brandToken != null) {
                addEq(cartItems.brandToken, brandToken)
            }
            project(cartItems.productToken)
        }.set()
    }

    fun findProductBrandAndAddedToCartAtInCart(
        session: ReadSession,
        cartToken: Token<CART>,
    ): List<Triple<Token<PRODUCT>, Token<BRAND>, DateTime>> {
        return session.createYawnProjectedCriteria(DbCartItemTable) { cartItems ->
            addEq(cartItems.cartToken, cartToken)
            addEq(cartItems.hasPositiveQuantity, true)
            addIsNull(cartItems.checkedOutAt)
            project(YawnProjections.triple(cartItems.productToken, cartItems.brandToken, cartItems.addedToCartAt))
        }.list()
    }

    fun getCartItemsForBrands(
        session: ReadSession,
        cartToken: Token<CART>,
        brandTokens: Set<Token<BRAND>>,
        onlyPositiveQuantityItems: Boolean,
        excludeSavedForLater: Boolean = false,
        includeOnlySelectedItems: Boolean = false,
    ): List<DbCartItem> {
        return session.createYawnCriteria(DbCartItemTable) { cartItems ->
            val brandCarts = join(cartItems.brandCart)
            addEq(cartItems.cartToken, cartToken)
            addIn(cartItems.brandToken, brandTokens)
            addIsNull(cartItems.checkedOutAt)
            addIsNull(brandCarts.checkedOutAt)
            if (excludeSavedForLater) {
                addEq(cartItems.savedForLater, false)
            }
            if (includeOnlySelectedItems) {
                addEq(cartItems.selected, true)
            }

            if (onlyPositiveQuantityItems) {
                addEq(cartItems.hasPositiveQuantity, true)
            }
        }.list()
    }

    fun getCartItemProjectionsForBrands(
        session: ReadSession,
        cartToken: Token<CART>,
        brandTokens: Set<Token<BRAND>>,
        onlyPositiveQuantityItems: Boolean,
    ): List<Triple<Token<CART_ITEM>, Token<PREPACK>?, Token<BRAND_CART>?>> {
        return session.createYawnProjectedCriteria(DbCartItemTable) { cartItems ->
            val brandCarts = join(cartItems.brandCart)
            addEq(cartItems.cartToken, cartToken)
            addIn(cartItems.brandToken, brandTokens)
            addIsNull(cartItems.checkedOutAt)
            addIsNull(brandCarts.checkedOutAt)

            if (onlyPositiveQuantityItems) {
                addEq(cartItems.hasPositiveQuantity, true)
            }

            project(YawnProjections.triple(cartItems.token, cartItems.productCollectionToken, cartItems.brandCartToken))
        }.list()
    }

    fun getCartItemTokensForBrandCarts(
        session: ReadSession,
        brandCartTokens: Collection<Token<BRAND_CART>>,
        onlyPositiveQuantityItems: Boolean,
    ): Map<Token<BRAND_CART>, List<Token<CART_ITEM>>> {
        return session.createYawnProjectedCriteria(DbCartItemTable) { cartItems ->
            addIn(cartItems.brandCartToken, brandCartTokens)

            if (onlyPositiveQuantityItems) {
                addEq(cartItems.hasPositiveQuantity, true)
            }

            project(YawnProjections.pair(cartItems.brandCartToken, cartItems.token))
        }.list().groupBy({ it.first }, { it.second })
    }

    /**
     * Return items that should not be checked out:
     * (1) items not in [checkedOutCartItemTokens], when set
     * (2) otherwise, saved for later (SFL) items
     * (3) and unselected items when partial checkout is supported
     */
    fun getLeftBehindItemsByBrandCarts(
        session: ReadSession,
        cartToken: Token<CART>,
        brandCartTokens: Collection<Token<BRAND_CART>>,
        includeOnlySelectedItems: Boolean,
        checkedOutCartItemTokens: Set<Token<CART_ITEM>>,
    ): Map<Token<BRAND_CART>, List<LeftBehindCartItemRef>> {
        return session.createYawnProjectedCriteria(DbCartItemTable) { cartItems ->
            addEq(cartItems.cartToken, cartToken)
            addIn(cartItems.brandCartToken, brandCartTokens)
            when {
                checkedOutCartItemTokens.isNotEmpty() -> addNotIn(cartItems.token, checkedOutCartItemTokens)
                includeOnlySelectedItems -> addOr(
                    YawnRestrictions.eq(cartItems.savedForLater, true),
                    YawnRestrictions.eq(cartItems.selected, false),
                )
                else -> addEq(cartItems.savedForLater, true)
            }
            addIsNull(cartItems.checkedOutAt)
            addEq(cartItems.hasPositiveQuantity, true)
            project(YawnProjections.triple(cartItems.brandCartToken, cartItems.token, cartItems.addedToCartAt))
        }.list().groupBy(
            { it.first },
            { (_, cartItemToken, addedToCartAt) -> LeftBehindCartItemRef(cartItemToken, addedToCartAt) },
        )
    }

    fun findRetailerRemovedItemEditTimes(
        session: ReadSession,
        cartToken: Token<CART>,
        brandTokens: Collection<Token<BRAND>>,
        maxResults: Int,
    ): List<Pair<Token<PRODUCT_OPTION>, DateTime?>> {
        return session.createYawnProjectedCriteria(DbCartItemTable) { cartItems ->
            addEq(cartItems.cartToken, cartToken)
            addIn(cartItems.brandToken, brandTokens)
            addEq(cartItems.hasPositiveQuantity, false)
            addIsNull(cartItems.checkedOutAt)
            addIsNotNull(cartItems.lastModifiedByRetailerAt)

            addNotExists(DbCartItemIssueResolutionTable.forSubQuery()) { resolutions ->
                addEq(resolutions.cartItemToken, cartItems.token)
                addEq(resolutions.type, ResolutionType.ITEM_REMOVED)
            }

            orderDesc(cartItems.lastModifiedByRetailerAt)
            project(YawnProjections.pair(cartItems.productOptionToken, cartItems.lastModifiedByRetailerAt))
        }.maxResults(maxResults).list()
    }

    fun getItemsInCartCount(
        session: ReadSession,
        cartToken: Token<CART>,
    ): Long {
        return session.createYawnCriteria(DbCartItemTable) { cartItems ->
            addEq(cartItems.cartToken, cartToken)
        }.rowCount()
    }

    fun getItemsByProductOptionToken(
        session: ReadSession,
        cartToken: Token<CART>,
        productOptionTokens: Collection<Token<PRODUCT_OPTION>>,
    ): List<DbCartItem> {
        // cart_items does not have an index on (cart_token, product_option_token) so this scans the entire cart.
        return session.createYawnCriteria(DbCartItemTable) { cartItems ->
            addEq(cartItems.cartToken, cartToken)
            addIn(cartItems.productOptionToken, productOptionTokens)
        }.list()
    }

    fun getItemsByProductToken(
        session: ReadSession,
        cartToken: Token<CART>,
        productTokens: Collection<Token<PRODUCT>>,
    ): List<DbCartItem> {
        if (productTokens.isEmpty()) return listOf()
        return session.createYawnCriteria(DbCartItemTable) { cartItems ->
            addEq(cartItems.cartToken, cartToken)
            addIn(cartItems.productToken, productTokens)
        }.list()
    }

    fun getItemsByProductCollectionToken(
        session: ReadSession,
        cartToken: Token<CART>,
        productCollectionTokens: Collection<Token<PREPACK>>,
    ): List<DbCartItem> {
        return session.createYawnCriteria(DbCartItemTable) { cartItems ->
            addEq(cartItems.cartToken, cartToken)
            addIn(cartItems.productCollectionToken, productCollectionTokens)
        }.list()
    }

    fun getItemsByProductCollectionTokens(
        session: ReadSession,
        cartToken: Token<CART>,
        productCollectionTokens: Collection<Token<PREPACK>>,
    ): Map<Token<PREPACK>, List<DbCartItem>> {
        return session.createYawnCriteria(DbCartItemTable) { cartItems ->
            addEq(cartItems.cartToken, cartToken)
            addIn(cartItems.productCollectionToken, productCollectionTokens)
        }.list().groupBy { it.productCollectionToken!! }
    }

    fun findByTokensWithPositiveQuantity(
        session: ReadSession,
        cartItemTokens: Collection<Token<CART_ITEM>>,
    ): List<DbCartItem> {
        return session.createYawnCriteria(DbCartItemTable) { cartItems ->
            addIn(cartItems.token, cartItemTokens)
            addEq(cartItems.hasPositiveQuantity, true)
        }.list()
    }

    fun findNonPreorderActiveItemBrandTokens(
        session: ReadSession,
        cartToken: Token<CART>,
    ): Set<Token<BRAND>> {
        return session.createYawnProjectedCriteria(DbCartItemTable) { cartItem ->
            val productOptions = join(cartItem.productOption)
            positiveQuantityItemsInCart(cartItem, cartToken)
            addOr(
                YawnRestrictions.isNull(productOptions.orderabilityType),
                YawnRestrictions.ne(productOptions.orderabilityType, OrderabilityType.PREORDER),
            )
            project(cartItem.brandToken)
        }.set()
    }

    fun getCartItemsDataForValidation(
        session: ReadSession,
        cartToken: Token<CART>,
        brandTokens: Collection<Token<BRAND>>,
        includeSavedForLater: Boolean,
    ): List<CartItemDataForValidation> {
        return session.createYawnProjectedCriteria(DbCartItemTable) { cartItems ->
            positiveQuantityItemsInCart(cartItems, cartToken)
            addIn(cartItems.brandToken, brandTokens)

            val productCollections = join(cartItems.productCollection, JoinType.LEFT_OUTER_JOIN)

            if (!includeSavedForLater) {
                val brandCarts = join(cartItems.brandCart)
                addNotEq(brandCarts.state, BrandCart.State.SAVED_FOR_LATER)
            }

            project(
                CartItemDataForValidationProjection.create(
                    token = cartItems.token,
                    version = cartItems.version,
                    cartToken = cartItems.cartToken,
                    brandToken = cartItems.brandToken,
                    brandCartToken = cartItems.brandCartToken,
                    productToken = cartItems.productToken,
                    productOptionToken = cartItems.productOptionToken,
                    productCollectionToken = cartItems.productCollectionToken,
                    quantity = cartItems.quantity,
                    includesTester = cartItems.includesTester,
                    testerPriceCents = cartItems.testerPriceCents,
                    priceCents = cartItems.priceCents,
                    currency = cartItems.currency,
                    hasPositiveQuantity = cartItems.hasPositiveQuantity,
                    productCollectionType = productCollections.type,
                ),
            )
        }.list()
    }

    fun getBrandTokensFromCartItems(
        session: ReadSession,
        cartToken: Token<CART>,
        cartItemTokens: Collection<Token<CART_ITEM>>,
    ): Set<Token<BRAND>> {
        return session.createYawnProjectedCriteria(DbCartItemTable) { cartItems ->
            positiveQuantityItemsInCart(cartItems, cartToken)
            addIsNull(cartItems.checkedOutAt)
            addIn(cartItems.token, cartItemTokens)
            project(cartItems.brandToken)
        }.set()
    }

    fun getActiveCartItemsCount(
        session: ReadSession,
        cartToken: Token<CART>,
    ): Long {
        return session.createYawnProjectedCriteria(DbCartItemTable) { cartItems ->
            positiveQuantityItemsInCart(cartItems, cartToken)
            addIsNull(cartItems.checkedOutAt)
            val brandCarts = join(cartItems.brandCart)
            addIn(brandCarts.state, setOf(ACTIVE, SAVED_FOR_LATER))
            project(YawnProjections.sum(cartItems.quantity))
        }.uniqueResult() ?: 0
    }

    /**
     * The identity of each of [cartItemTokens] that belongs to [cartToken]; tokens from another cart are left out.
     */
    fun findCartItemIdentitiesInCart(
        session: ReadSession,
        cartToken: Token<CART>,
        cartItemTokens: Collection<Token<CART_ITEM>>,
    ): Map<Token<CART_ITEM>, CartItemTokens> {
        if (cartItemTokens.isEmpty()) {
            return mapOf()
        }

        return cartItemTokens
            .chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE)
            .flatMap { chunk ->
                session.createYawnProjectedCriteria(DbCartItemTable) { cartItems ->
                    addIn(cartItems.token, chunk)
                    addEq(cartItems.cartToken, cartToken)
                    project(
                        CartItemTokensProjection.create(
                            token = cartItems.token,
                            productToken = cartItems.productToken,
                            productOptionToken = cartItems.productOptionToken,
                            productCollectionToken = cartItems.productCollectionToken,
                            brandToken = cartItems.brandToken,
                        ),
                    )
                }.list()
            }
            .associateBy { it.token }
    }

    private fun DbCartItemProjectedQueryScope<*>.positiveQuantityItemsInCart(
        cartItems: DbCartItemTableDefType,
        cartToken: Token<CART>,
    ) {
        addEq(cartItems.cartToken, cartToken)
        addEq(cartItems.hasPositiveQuantity, true)
    }
}

@YawnProjection
internal data class CartItemTokens(
    val token: Token<CART_ITEM>,
    val productToken: Token<PRODUCT>,
    val productOptionToken: Token<PRODUCT_OPTION>,
    val productCollectionToken: Token<PREPACK>?,
    val brandToken: Token<BRAND>,
)

@YawnProjection
data class ProductTokenAddedToCartAt(
    val productToken: Token<PRODUCT>,
    val addedToCartAt: DateTime,
)

internal data class LeftBehindCartItemRef(
    val cartItemToken: Token<CART_ITEM>,
    val addedToCartAt: DateTime,
)
