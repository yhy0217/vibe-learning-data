package com.faire.carts

import com.faire.api.ApiException
import com.faire.carts.availability.AvailabilityFilter
import com.faire.carts.availability.CartItemAvailabilityFilterInput
import com.faire.carts.availability.CartItemAvailabilityResolver
import com.faire.carts.persistence.CartQueries
import com.faire.carts.persistence.CrdbConstants
import com.faire.carts.persistence.DbBrandCart
import com.faire.carts.persistence.DbBrandCartEntityQueryScope
import com.faire.carts.persistence.DbBrandCartTable
import com.faire.carts.persistence.DbBrandCartTableDefType
import com.faire.carts.persistence.DbCart
import com.faire.carts.persistence.DbCartItem
import com.faire.carts.persistence.DbCartItemTable
import com.faire.carts.persistence.DbCartItemTaxDetailTable
import com.faire.carts.persistence.DbCartTable
import com.faire.carts.persistence.ItemCustomizationQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.TAX_DETAIL
import com.faire.common.mapToSet
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.carts.BrandCart
import com.faire.proto.data.FulfilledByFaireBenefitsType
import com.faire.yawn.project.YawnProjection
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.sql.JoinType
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import com.faire.carts.proto.LeanBrandCart as LeanBrandCartProto
import com.faire.carts.proto.LeanCart as LeanCartProto
import com.faire.carts.proto.LeanCartItem as LeanCartItemProto

private val logger = Logger.getLogger(ProductArea.CART)

@Singleton
internal class LeanCartService @Inject constructor(
    private val transactor: Transactor,
    private val availabilityResolver: CartItemAvailabilityResolver,
) {
    fun getLeanCart(token: Token<CART>, brandTokens: List<Token<BRAND>> = listOf()): LeanCart {
        // First pass: load cart/brand-cart/cart-item projections and close the transaction
        // before invoking the availability graph (the graph runs its own read transactions on
        // its own executor — nesting them inside this one would hold the outer connection open).
        val (cartData, brandCartsData, allCartItemsData) = transactor.callPrimaryReadOnly { session ->
            val cartData = session.createYawnProjectedCriteria(DbCartTable) { cart ->
                addEq(cart.token, token)
                project(
                    CartDataProjection.create(
                        token = cart.token,
                        active = cart.active,
                        createdAt = cart.createdAt,
                        retailerToken = cart.retailerToken,
                        isForPurchaseOrder = cart.isForPurchaseOrder,
                        version = cart.version,
                    ),
                )
            }.uniqueResult() ?: throw ApiException.notFound(message = "Cart not found: $token")

            val brandCartsData = session.createYawnProjectedCriteria(DbBrandCartTable) { brandCarts ->
                addEq(brandCarts.cartToken, token)
                if (brandTokens.isNotEmpty()) {
                    addIn(brandCarts.brandToken, brandTokens)
                }
                project(
                    BrandCartDataProjection.create(
                        token = brandCarts.token,
                        brandToken = brandCarts.brandToken,
                        lastItemAddedAt = brandCarts.lastItemAddedAt,
                        lastUpdatedByRetailerAt = brandCarts.lastUpdatedByRetailerAt,
                        fbfBenefitsType = brandCarts.fulfilledByFaireBenefitsType,
                        state = brandCarts.state,
                        requestedShipDate = brandCarts.requestedShipDate,
                    ),
                )
            }.list()

            val activeBrandCartBrandTokens = brandCartsData.mapToSet { it.brandToken }
            val allCartItemsData = session.createYawnProjectedCriteria(DbCartItemTable) { cartItems ->
                addEq(cartItems.cartToken, token)
                addIn(cartItems.brandToken, activeBrandCartBrandTokens)
                addGt(cartItems.quantity, 0L)
                addEq(cartItems.savedForLater, false)

                project(
                    CartItemDataProjection.create(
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
                        updatedAt = cartItems.updatedAt,
                        lastModifiedByRetailerAt = cartItems.lastModifiedByRetailerAt,
                        brandCartToken = cartItems.brandCartToken,
                    ),
                )
            }.list()

            Triple(cartData, brandCartsData, allCartItemsData)
        }

        val cartItemsData = availabilityResolver
            .resolveForLoadedItems(token, cartData.retailerToken, allCartItemsData)
            .apply(allCartItemsData)
        val cartItemTokens = cartItemsData.map { it.cartItemToken }

        val (taxDetailsData, customizedCartItemTokens) = if (cartItemTokens.isNotEmpty()) {
            transactor.callPrimaryReadOnly { session ->
                val taxDetails = cartItemTokens.chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE).flatMap { cartItemTokensChunk ->
                    session.createYawnProjectedCriteria(DbCartItemTaxDetailTable) { taxDetails ->
                        addIn(taxDetails.cid.cartItemToken, cartItemTokensChunk)
                        project(
                            TaxDetailDataProjection.create(
                                cartItemToken = taxDetails.cid.cartItemToken,
                                taxDetailToken = taxDetails.cid.taxDetailToken,
                            ),
                        )
                    }.list()
                }
                taxDetails to ItemCustomizationQueries.findCustomizedCartItemTokens(session, cartItemTokens)
            }
        } else {
            listOf<TaxDetailData>() to setOf()
        }

        return buildLeanCart(cartData, brandCartsData, cartItemsData, taxDetailsData, customizedCartItemTokens)
    }

    fun getLeanCarts(tokens: List<Token<CART>>): Map<String, LeanCart> {
        val filtersByCart = availabilityResolver.resolveForCarts(tokens)

        return transactor.callPrimaryReadOnly { session ->
            val dbCarts = CartQueries.findByTokens(session, tokens)

            val notFoundTokens = tokens.minus(dbCarts.mapToSet { it.token })
            if (notFoundTokens.isNotEmpty()) {
                throw ApiException.notFound(message = "Missing carts with tokens $notFoundTokens")
            }
            val dbBrandCartsByCartToken = session.createYawnCriteria(
                DbBrandCartTable,
                eagerLoadBrandCart { brandCarts ->
                    addIn(brandCarts.cartToken, tokens)
                    addNotEq(brandCarts.state, BrandCart.State.SAVED_FOR_LATER)
                },
            ).list()
                .groupBy { it.cartToken }

            val filteredCartItemsByCartToken = dbCarts.associate { dbCart ->
                val matchedCartItems =
                    getCartItemsMatchingCart(session, dbCart, dbBrandCartsByCartToken.getOrElse(dbCart.token) { listOf() })
                val filter = filtersByCart[dbCart.token] ?: AvailabilityFilter.NONE
                dbCart.token to matchedCartItems.filterNot {
                    filter.excludes(it.productOptionToken, it.productCollectionToken)
                }
            }
            val customizedCartItemTokens = ItemCustomizationQueries.findCustomizedCartItemTokens(
                session,
                filteredCartItemsByCartToken.values.flatten().map { it.token },
            )

            dbCarts.associate { dbCart ->
                dbCart.token.id to dbCart.toLeanCart(
                    filteredBrandCarts = dbBrandCartsByCartToken.getOrElse(dbCart.token) { listOf() },
                    prefilteredCartItems = filteredCartItemsByCartToken.getValue(dbCart.token),
                    customizedCartItemTokens = customizedCartItemTokens,
                )
            }
        }
    }

    private fun getCartItemsMatchingCart(
        session: ReadSession,
        dbCart: DbCart,
        dbBrandCarts: List<DbBrandCart>,
    ): List<DbCartItem> {
        val (matchingItems, mismatchedItems) = dbBrandCarts.flatMap { it.items }.partition { it.cartToken == dbCart.token }

        if (mismatchedItems.isNotEmpty()) {
            logger.error("Mismatched items found for cart ${dbCart.token} and ${mismatchedItems.map { it.token }}")
        }
        return matchingItems.filterNot { it.savedForLater }
    }

    /**
     * Eagerly loads the related entities for DbBrandCart queries using Yawn's join API.
     *
     * This helper function wraps a query lambda to eagerly fetch:
     * - `_items`: The cart items associated with the brand cart (LEFT OUTER JOIN)
     * - `cartItemTaxDetails`: Tax details for each cart item (LEFT OUTER JOIN)
     *
     * Eager loading these associations prevents N+1 query problems when accessing
     * `brandCart.items` and `cartItem.cartItemTaxDetails` on the results.
     *
     * **Usage:**
     * ```kotlin
     * session.createYawnCriteria(DbBrandCartTable, eagerLoadBrandCart { brandCarts ->
     *   addEq(brandCarts.cartToken, cartToken)
     * }).list()
     * ```
     *
     * **Important:** Do not inline or remove this helper. The explicit LEFT OUTER JOINs
     * ensure consistent query semantics and performance across all DbBrandCart queries
     * in LeanCartService.
     *
     * @param block The query configuration lambda that will be executed after joins are set up
     * @return A lambda suitable for passing to createYawnCriteria that includes eager loading
     */
    private fun eagerLoadBrandCart(
        block: DbBrandCartEntityQueryScope.(
            tableDef: DbBrandCartTableDefType,
        ) -> Unit = {},
    ): DbBrandCartEntityQueryScope.(
        tableDef: DbBrandCartTableDefType,
    ) -> Unit {
        return { brandCarts ->
            val items = join(brandCarts._items, JoinType.LEFT_OUTER_JOIN)
            join(items.cartItemTaxDetails, JoinType.LEFT_OUTER_JOIN)
            block(brandCarts)
        }
    }

    private fun buildLeanCart(
        cartData: CartData,
        brandCartsData: List<BrandCartData>,
        cartItemsData: List<CartItemData>,
        taxDetailsData: List<TaxDetailData>,
        customizedCartItemTokens: Set<Token<CART_ITEM>>,
    ): LeanCart {
        // Group tax details by cart item token
        val taxDetailsByCartItem = taxDetailsData.groupBy { it.cartItemToken }

        // Convert cart items to lean cart items
        val leanCartItems = cartItemsData.map { itemData ->
            val taxDetailTokens = taxDetailsByCartItem[itemData.cartItemToken]?.map { it.taxDetailToken } ?: listOf()

            itemData.toLeanCartItem(taxDetailTokens, hasCustomizations = itemData.cartItemToken in customizedCartItemTokens)
        }.sortedBy { it.updatedAt } // Apply same sorting as filterAndSort

        // Convert brand carts to lean brand carts
        val brandTokenToBrandCarts = brandCartsData.associate { brandCartData ->
            brandCartData.brandToken to brandCartData.toLeanBrandCart()
        }

        return LeanCart(
            token = cartData.token,
            active = cartData.active,
            createdAt = cartData.createdAt,
            requestedShipDates = brandCartsData.getRequestedShipDates(),
            items = leanCartItems,
            brandTokenToBrandCarts = brandTokenToBrandCarts,
            retailerToken = cartData.retailerToken,
            isForPurchaseOrder = cartData.isForPurchaseOrder,
            version = cartData.version,
        )
    }
}

@YawnProjection
internal data class CartData(
    val token: Token<CART>,
    val active: Boolean,
    val createdAt: DateTime,
    val retailerToken: Token<RETAILER>?,
    val isForPurchaseOrder: Boolean,
    val version: Long,
)

@YawnProjection
internal data class BrandCartData(
    val token: Token<BRAND_CART>,
    val brandToken: Token<BRAND>,
    val lastItemAddedAt: DateTime?,
    val lastUpdatedByRetailerAt: DateTime,
    val fbfBenefitsType: FulfilledByFaireBenefitsType?,
    val state: BrandCart.State,
    val requestedShipDate: DateTime?,
) {
    fun toLeanBrandCart(): LeanBrandCart {
        return LeanBrandCart(
            token = token,
            brandToken = brandToken,
            lastItemAddedAt = lastItemAddedAt,
            lastUpdatedByRetailerAt = lastUpdatedByRetailerAt,
            fbfBenefitsType = fbfBenefitsType,
        )
    }
}

@YawnProjection
internal data class CartItemData(
    override val cartItemToken: Token<CART_ITEM>,
    val brandToken: Token<BRAND>,
    override val productToken: Token<PRODUCT>,
    override val productOptionToken: Token<PRODUCT_OPTION>,
    override val productCollectionToken: Token<PREPACK>?,
    val priceCents: Long,
    val retailPriceCents: Long,
    val testerPriceCents: Long?,
    val currency: CurrencyUnit,
    val includesTester: Boolean,
    val quantity: Long,
    val addedToCartAt: DateTime,
    val updatedAt: DateTime,
    val lastModifiedByRetailerAt: DateTime?,
    val brandCartToken: Token<BRAND_CART>?,
) : CartItemAvailabilityFilterInput {
    fun toLeanCartItem(taxDetailTokens: List<Token<TAX_DETAIL>>, hasCustomizations: Boolean): LeanCartItem {
        return LeanCartItem(
            token = cartItemToken,
            brandToken = brandToken,
            productToken = productToken,
            productOptionToken = productOptionToken,
            productCollectionToken = productCollectionToken,
            taxDetailTokens = taxDetailTokens,
            price = moneyOf(priceCents, currency),
            retailPrice = moneyOf(retailPriceCents, currency),
            testerPrice = moneyOf(testerPriceCents ?: 0L, currency),
            includesTester = includesTester,
            quantity = quantity,
            savedForLater = false, // we are never retrieving saved for later items here
            addedToCartAt = addedToCartAt,
            updatedAt = updatedAt,
            lastModifiedByRetailerAt = lastModifiedByRetailerAt,
            hasCustomizations = hasCustomizations,
        )
    }
}

@YawnProjection
internal data class TaxDetailData(
    val cartItemToken: Token<CART_ITEM>,
    val taxDetailToken: Token<TAX_DETAIL>,
)

fun LeanCart.toLeanCartProto(): LeanCartProto {
    return LeanCartProto(
        token = token.id,
        active = active,
        createdAt = createdAt.millis,
        requestedShipDates = requestedShipDates,
        items = items.map { it.toLeanCartItemProto() },
        brandTokenToBrandCart = brandTokenToBrandCarts.map { it.key.id to it.value.toLeanBrandCartProto() }.toMap(),
        retailerToken = retailerToken?.id,
        isForPurchaseOrder = isForPurchaseOrder,
        version = version,
    )
}

fun LeanCartItem.toLeanCartItemProto(): LeanCartItemProto {
    return LeanCartItemProto(
        token = token.id,
        brandToken = brandToken.id,
        productToken = productToken.id,
        productOptionToken = productOptionToken.id,
        productCollectionToken = productCollectionToken?.id,
        taxDetailTokens = taxDetailTokens.map { it.id },
        price = price,
        retailPrice = retailPrice,
        testerPrice = testerPrice,
        includesTester = this.includesTester,
        quantity = this.quantity,
        savedForLater = this.savedForLater,
        addedToCartAt = this.addedToCartAt.millis,
        updatedAt = this.updatedAt.millis,
        lastModifiedByRetailerAt = this.lastModifiedByRetailerAt?.millis,
        hasCustomizations = this.hasCustomizations,
    )
}

private fun LeanBrandCart.toLeanBrandCartProto(): LeanBrandCartProto {
    return LeanBrandCartProto(
        token = token.id,
        brandToken = brandToken.id,
        lastItemAddedAt = lastItemAddedAt?.millis,
        lastUpdatedByRetailerAt = lastUpdatedByRetailerAt.millis,
        fbfBenefitsType = this.fbfBenefitsType,
    )
}

// Returns map of brand tokens to their corresponding requested ship dates.
// Should be kept in sync with [Collection<DbBrandCart>.getRequestedShipDates]
private fun Collection<BrandCartData>.getRequestedShipDates(): Map<String, Long> {
    return mapNotNull { brandCart ->
        brandCart.requestedShipDate?.let { brandCart.brandToken.id to it.millis }
    }.toMap()
}
