package com.faire.carts.v2

import com.faire.carts.AddCollaboratorToBrandCartsEvent
import com.faire.carts.RecalculateBrandCartReviewAlertBannersEvent
import com.faire.carts.metrics.CheckoutLeftBehindCartItemMetric
import com.faire.carts.metrics.PartialCheckoutBrandCartMetric
import com.faire.carts.persistence.BrandQueries
import com.faire.carts.persistence.CartItemQueries
import com.faire.carts.persistence.CartQueries
import com.faire.carts.persistence.CartsDatabase
import com.faire.carts.persistence.DbBrandCart
import com.faire.carts.persistence.DbCart
import com.faire.carts.persistence.DbCartItem
import com.faire.carts.replication.PublishEntityChangedEventsJob
import com.faire.carts.v2.CheckoutCartResultAndLoggingData.CheckedOutCartLoggingData
import com.faire.carts.v2.checkout_review.BrandCartReviewRequestQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.RETAILER
import com.faire.common.mapNotNullToSet
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.event.EventPublisher
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.proto.carts.BrandCart
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import java.time.LocalDateTime

private val logger = Logger.getLogger(ProductArea.CART)
private const val MAX_ITEMS_PER_BATCH_UPDATE = 1500

@Singleton
internal class CartCheckoutProcessor @Inject constructor(
    private val brandInvoiceCartChecker: BrandInvoiceCartChecker,
    private val transactor: Transactor,
    private val clock: Clock,
    private val eventPublisher: EventPublisher,
    private val jobPublisher: JobPublisher,
    private val dbBrandCartFactory: DbBrandCart.Factory,
    private val cartsDatabaseProvider: Provider<CartsDatabase>,
    private val sessionDataProvider: SessionDataProvider,
    private val cartReviewService: CartReviewService,
    private val cartCheckoutEventsLogger: CartCheckoutEventsLogger,
) {
    fun checkout(
        retailerCartToken: Token<CART>,
        orderCartToken: Token<CART>?,
        brandTokens: Collection<Token<BRAND>>,
        isForBrandInvoice: Boolean,
        includeOnlySelectedItems: Boolean,
        cartItemTokens: Set<Token<CART_ITEM>>,
    ): Token<CART> {
        logger.info("Checking out cart [$retailerCartToken]")
        val checkOutOnlySelectedItems = includeOnlySelectedItems && cartItemTokens.isEmpty()

        val checkingOutUserToken = RetailerSessionData.fromSessionData(sessionDataProvider.get())?.userToken

        val result = transactor.callPrimary { session ->
            val dbRetailerCart = CartQueries.findByToken(session, retailerCartToken)
            val now = clock.currentDateTime()

            // For Faire Direct orders, this cart is the cart attached to the brand invoice. All the items in these carts
            // are always checked out, so to mark this cart as checked out we just need to set the checkedOutAt timestamp.
            //
            // For purchase orders, we also want to mark all items as checked out when a retailer accepts an order.
            if (isForBrandInvoice
                || dbRetailerCart.isForPurchaseOrder
                || brandInvoiceCartChecker.isCartForBrandInvoice(retailerCartToken)
            ) {
                val checkedOutItems = markItemsAsCheckedOut(session, dbRetailerCart.getItems(), now)
                return@callPrimary CheckoutCartResultAndLoggingData(
                    resultCartToken = retailerCartToken,
                    newLeftBehindBrandCartTokens = listOf(),
                    checkedOutCartLoggingData = checkedOutItems.toCheckedOutCartLoggingData(dbRetailerCart.retailerToken, now),
                )
            }

            val dbCartItemsForBrands = CartItemQueries.getCartItemsForBrands(
                session = session,
                cartToken = retailerCartToken,
                brandTokens = brandTokens.toSet(),
                onlyPositiveQuantityItems = false,
                excludeSavedForLater = true,
                includeOnlySelectedItems = checkOutOnlySelectedItems,
            )
            val orderedBrandCartTokens = dbCartItemsForBrands
                .filter { it.token in cartItemTokens }
                .mapToSet { it.brandCartToken }
            val dbCartItemsBeingCheckedOut = if (cartItemTokens.isEmpty()) {
                dbCartItemsForBrands
            } else {
                dbCartItemsForBrands.filter { dbCartItem ->
                    dbCartItem.token in cartItemTokens ||
                        (dbCartItem.quantity == 0L && dbCartItem.brandCartToken in orderedBrandCartTokens)
                }
            }
            val unorderedItemCountByBrandCart = dbCartItemsForBrands
                .filter { dbCartItem ->
                    dbCartItem.hasPositiveQuantity &&
                        dbCartItem.brandCartToken in orderedBrandCartTokens &&
                        dbCartItem.token !in cartItemTokens
                }
                .groupingBy { it.brandCartToken }
                .eachCount()
            // Includes saved for later and deleted items.
            val itemsInCartCount = CartItemQueries.getItemsInCartCount(
                session = session,
                cartToken = retailerCartToken,
            ).toInt()

            val itemsNotBeingCheckedOutCount = itemsInCartCount - dbCartItemsBeingCheckedOut.size

            logger.info(
                "$itemsInCartCount items in cart (including deleted and saved for later)," +
                    " ${dbCartItemsBeingCheckedOut.size} items being checked out " +
                    "(including deleted, excluding item-level saved for later)," +
                    " $itemsNotBeingCheckedOutCount items not being checked out (including saved for later)",
            )

            val orderCartToken = orderCartToken ?: Token.generate()
            val dbOrderCart = DbCart.create(
                session = session,
                retailerToken = dbRetailerCart.retailerToken,
                now = clock.currentDateTime(),
                cartToken = orderCartToken,
            )

            // Ensure their cart is active so we can edit it
            dbRetailerCart.active = true

            // Move the correct items to the new cart
            val (newLeftBehindBrandCartTokens, checkedOutItems) = moveItemsToAnotherCart(
                session = session,
                dbFromCart = dbRetailerCart,
                dbToCart = dbOrderCart,
                dbCartItems = dbCartItemsBeingCheckedOut,
                checkedOutAt = now,
                includeOnlySelectedItems = checkOutOnlySelectedItems,
                orderedCartItemTokens = cartItemTokens,
            )

            // The cart corresponding to the checked out items should not be edited
            dbOrderCart.active = false

            val isFaireSourceCartBeingCheckedOut = dbCartItemsBeingCheckedOut.any { dbCartItem ->
                dbCartItem.hasPositiveQuantity && dbCartItem.brandCart.hasFulfilledByFaireBenefits
            }
            if (isFaireSourceCartBeingCheckedOut) {
                cartReviewService.cancelReviewForCheckedOutCart(
                    session = session,
                    cartToken = retailerCartToken,
                )
            }

            val affectedUserTokens = BrandCartReviewRequestQueries.getRequestedReviewerTokensForCartAndBrands(
                session = session,
                cartToken = dbOrderCart.token,
                brandTokens = brandTokens,
            )
            val alertBannerDataByUserToken = BrandCartReviewRequestQueries.getBannerDataForUsers(
                session = session,
                retailerToken = dbRetailerCart.retailer!!.token,
                userTokens = affectedUserTokens,
            )

            eventPublisher.publish(
                RecalculateBrandCartReviewAlertBannersEvent(
                    retailerToken = dbRetailerCart.retailer!!.token,
                    affectedCartToken = dbOrderCart.token,
                    affectedBrandTokens = brandTokens.toSet(),
                    affectedUserTokens = affectedUserTokens,
                    requestedByUserTokensByUserToken =
                    alertBannerDataByUserToken.mapValues { it.value.requestedByUserTokens },
                    brandTokensByUserToken = alertBannerDataByUserToken.mapValues { it.value.brandTokens },
                ),
            )
            CheckoutCartResultAndLoggingData(
                resultCartToken = orderCartToken,
                newLeftBehindBrandCartTokens = newLeftBehindBrandCartTokens,
                checkedOutCartLoggingData = checkedOutItems.toCheckedOutCartLoggingData(dbRetailerCart.retailerToken, now),
                unorderedItemCountByBrandCart = unorderedItemCountByBrandCart,
            )
        }

        cartCheckoutEventsLogger.logCartCheckoutEvent(result)
        for (unorderedItemCount in result.unorderedItemCountByBrandCart.values) {
            PartialCheckoutBrandCartMetric.increment()
            CheckoutLeftBehindCartItemMetric.record(unorderedItemCount.toLong())
        }
        if (checkingOutUserToken != null && result.newLeftBehindBrandCartTokens.isNotEmpty()) {
            eventPublisher.publish(
                AddCollaboratorToBrandCartsEvent(
                    userToken = checkingOutUserToken,
                    brandCartTokens = result.newLeftBehindBrandCartTokens,
                ),
            )
        }

        return result.resultCartToken
    }

    private fun markItemsAsCheckedOut(
        session: WriteSession,
        dbCartItems: Collection<DbCartItem>,
        checkedOutAt: DateTime,
    ): List<DbCartItem> {
        val checkedOutItems = dbCartItems.filter { it.hasPositiveQuantity }
        val newlyCheckedOutItems = checkedOutItems.filter { it.checkedOutAt == null }
        for (dbCartItem in checkedOutItems) {
            dbCartItem.checkedOutAt = checkedOutAt
            session.update(dbCartItem)

            dbCartItem.brandCart.markCheckedOut(checkedOutAt)
            dbCartItem.brandCart.requestedShipDate = null
        }

        dbCartItems
            .mapToSet { it.brandCart }
            .filterNotNull()
            .forEach { brandCart -> session.update(brandCart) }

        return newlyCheckedOutItems
    }

    private fun Collection<DbCartItem>.toCheckedOutCartLoggingData(
        retailerToken: Token<RETAILER>?,
        checkedOutAt: DateTime,
    ): List<CheckedOutCartLoggingData> = map { dbCartItem ->
        CheckedOutCartLoggingData(
            retailerToken = retailerToken,
            productToken = dbCartItem.productToken,
            cartItemToken = dbCartItem.token,
            checkedOutAt = checkedOutAt.millis,
        )
    }

    private fun moveItemsToAnotherCart(
        session: WriteSession,
        dbFromCart: DbCart,
        dbToCart: DbCart,
        dbCartItems: Collection<DbCartItem>,
        checkedOutAt: DateTime,
        includeOnlySelectedItems: Boolean,
        orderedCartItemTokens: Set<Token<CART_ITEM>>,
    ): Pair<List<Token<BRAND_CART>>, List<DbCartItem>> {
        val newLeftBehindBrandCartTokens = splitBrandCartsForLeftBehindItems(
            session = session,
            dbFromCart = dbFromCart,
            dbCartItemsBeingCheckedOut = dbCartItems,
            includeOnlySelectedItems = includeOnlySelectedItems,
            orderedCartItemTokens = orderedCartItemTokens,
        )
        val (zeroQuantityItems, nonZeroQuantityItems) = dbCartItems.partition { dbCartItem ->
            dbCartItem.quantity == 0L
        }
        val itemsInNewCart = mutableSetOf<DbCartItem>()
        session.flush()
        for (dbCartItem in nonZeroQuantityItems) {
            if (itemsInNewCart.any { it.isEqualTo(dbCartItem) }) {
                /**
                 * If this error is raised the source of the issue has likely
                 * been solved in https://fairewholesale.atlassian.net/browse/FD-32515.
                 * Not all instances were cleaned up, so you may have to delete the duplicate cart items.
                 */
                logger.error(
                    "Item already in cart, token = ${dbCartItem.token}" +
                        ", option token = ${dbCartItem.productOptionToken}" +
                        ", unique customization key = ${dbCartItem.uniqueCustomizationKey}",
                )
            }
            itemsInNewCart.add(dbCartItem)
        }
        val cartItemTokens = nonZeroQuantityItems.map { it.token.id }
        val brandCartTokens = nonZeroQuantityItems.mapNotNullToSet { it.brandCartToken.id }
        val checkedOutAt = LocalDateTime.parse(checkedOutAt.toLocalDateTime().toString())
        cartItemTokens.chunked(MAX_ITEMS_PER_BATCH_UPDATE).forEach { cartItemTokensChunk ->
            cartsDatabaseProvider.get().cartItemsQueries.checkoutCartItems(
                cartToken = dbFromCart.token.id,
                cartTokenToUpdate = dbToCart.token.id,
                cartItemTokens = cartItemTokensChunk,
                checkedOutAt = checkedOutAt,
            )
        }
        brandCartTokens.chunked(MAX_ITEMS_PER_BATCH_UPDATE).forEach { brandCartTokensChunk ->
            cartsDatabaseProvider.get().brandCartsQueries.checkoutBrandCart(
                cartToken = dbFromCart.token.id,
                cartTokenToUpdate = dbToCart.token.id,
                brandCartTokens = brandCartTokensChunk,
                state = BrandCart.State.CHECKED_OUT.name,
                checkedOutAt = checkedOutAt,
            )

            // SqlDelight bypasses Hibernate's update listeners, so we need to manually publish events to generate
            // BrandCartEvents.
            jobPublisher.publish(
                PublishEntityChangedEventsJob(
                    brandCartTokens = brandCartTokensChunk.mapToSet { it.toToken() },
                    entityChangedAt = clock.currentDateTime(),
                ),
            )
        }

        moveZeroQuantityItems(session, zeroQuantityItems, dbFromCart, dbToCart, itemsInNewCart)
        return newLeftBehindBrandCartTokens to nonZeroQuantityItems
    }

    private fun splitBrandCartsForLeftBehindItems(
        session: WriteSession,
        dbFromCart: DbCart,
        dbCartItemsBeingCheckedOut: Collection<DbCartItem>,
        includeOnlySelectedItems: Boolean,
        orderedCartItemTokens: Set<Token<CART_ITEM>>,
    ): List<Token<BRAND_CART>> {
        val checkedOutBrandCartByToken = dbCartItemsBeingCheckedOut
            .mapNotNull { it.brandCart }
            .associateBy { it.token }
        if (checkedOutBrandCartByToken.isEmpty()) return listOf()

        val leftBehindItemsByBrandCart = CartItemQueries.getLeftBehindItemsByBrandCarts(
            session = session,
            cartToken = dbFromCart.token,
            brandCartTokens = checkedOutBrandCartByToken.keys,
            includeOnlySelectedItems = includeOnlySelectedItems,
            checkedOutCartItemTokens = if (orderedCartItemTokens.isEmpty()) {
                setOf()
            } else {
                dbCartItemsBeingCheckedOut.mapToSet { it.token }
            },
        ).filterValues { it.isNotEmpty() }
        if (leftBehindItemsByBrandCart.isEmpty()) return listOf()

        val brandTokens = leftBehindItemsByBrandCart.keys.mapToSet { checkedOutBrandCartByToken.getValue(it).brandToken }
        val fulfilledByFaireStatusByBrandToken = BrandQueries.getFulfilledByFaireStatusMapByTokens(session, brandTokens)

        // Pass 1: create all new brand carts and set their denormalised counters.
        val newBrandCartByBrandCartToken = leftBehindItemsByBrandCart.entries.associate { (brandCartToken, leftBehindItems) ->
            val checkedOutBrandCart = checkedOutBrandCartByToken.getValue(brandCartToken)
            val dbNewBrandCart = dbBrandCartFactory.create(
                session = session,
                token = Token.generate(),
                dbCart = dbFromCart,
                brandToken = checkedOutBrandCart.brandToken,
                savedForLater = checkedOutBrandCart.state == BrandCart.State.SAVED_FOR_LATER,
                fulfilledByFaireStatus = fulfilledByFaireStatusByBrandToken.getValue(checkedOutBrandCart.brandToken),
            )
            // SQLDelight bypasses Hibernate, so update the brand_carts trackers explicitly so they
            // match what addItem(...) would have done for each moved item.
            dbNewBrandCart.itemCount = leftBehindItems.size.toLong()
            dbNewBrandCart.hasPositiveQuantityItem = true
            dbNewBrandCart.lastItemAddedAt = leftBehindItems.maxOf { it.addedToCartAt }
            session.update(dbNewBrandCart)
            brandCartToken to dbNewBrandCart
        }

        // Flush all INSERTs once so the SQLDelight UPDATEs below can reference the new tokens.
        session.flush()

        // Pass 2: move the left behind cart items to the new brand carts via SQLDelight.
        for ((brandCartToken, leftBehindItems) in leftBehindItemsByBrandCart) {
            val dbNewBrandCart = newBrandCartByBrandCartToken.getValue(brandCartToken)
            leftBehindItems
                .map { it.cartItemToken.id }
                .chunked(MAX_ITEMS_PER_BATCH_UPDATE)
                .forEach { chunk ->
                    cartsDatabaseProvider.get().cartItemsQueries.updateCartItemsBrandCartToken(
                        cartToken = dbFromCart.token.id,
                        fromBrandCartToken = brandCartToken.id,
                        brandCartTokenToUpdate = dbNewBrandCart.token.id,
                        cartItemTokens = chunk,
                    )
                }
        }

        // SQLDelight bypasses Hibernate listeners; publish events so BrandCart projections stay in sync.
        jobPublisher.publish(
            PublishEntityChangedEventsJob(
                brandCartTokens = newBrandCartByBrandCartToken.values.mapToSet { it.token },
                entityChangedAt = clock.currentDateTime(),
            ),
        )

        return newBrandCartByBrandCartToken.values.map { it.token }
    }

    private fun moveItemToNewBrandCart(
        session: WriteSession,
        dbCartItem: DbCartItem,
        dbFromCart: DbCart,
        brandTokenToNewBrandCart: MutableMap<Token<BRAND>, DbBrandCart>,
    ) {
        val brandToken = dbCartItem.brandToken

        // do not create multiple brandCarts for the same brandToken
        val dbBrandCart = brandTokenToNewBrandCart[brandToken] ?: dbBrandCartFactory.create(
            session,
            token = Token.generate(),
            dbCart = dbFromCart,
            brandToken = brandToken,
            fulfilledByFaireStatus = BrandQueries.getFulfilledByFaireStatusByToken(session, brandToken),
        )
        if (brandTokenToNewBrandCart[brandToken] == null) {
            brandTokenToNewBrandCart[brandToken] = dbBrandCart
        }
        dbCartItem.brandCartToken = dbBrandCart.token
        dbCartItem.brandCart = dbBrandCart
        session.update(dbCartItem)
    }

    private fun moveZeroQuantityItems(
        session: WriteSession,
        zeroQuantityItems: Collection<DbCartItem>,
        dbFromCart: DbCart,
        dbToCart: DbCart,
        itemsInNewCart: MutableSet<DbCartItem>,
    ) {
        val brandTokenToNewBrandCart = mutableMapOf<Token<BRAND>, DbBrandCart>()
        val zeroQuantityItemTokensToUpdate = mutableSetOf<String>()
        val zeroQuantityBrandCartTokensToUpdate = mutableSetOf<String>()
        for (dbCartItem in zeroQuantityItems) {
            if (itemsInNewCart.any { it.isEqualTo(dbCartItem) }) {
                logger.error(
                    "Trying to checkout with cart with duplicated item [${dbFromCart.retailer?.token}]:" +
                        " ${dbCartItem.token} has unique key ${dbCartItem.uniqueCustomizationKey};" +
                        " deleting because quantity is 0",
                )
                // The duplicated item will remain in the old (from-) cart.
                // Creating a new brandCart for the item since its duplicate's brandCart has been moved to the new cart
                moveItemToNewBrandCart(session, dbCartItem, dbFromCart, brandTokenToNewBrandCart)
            } else {
                itemsInNewCart.add(dbCartItem)
                zeroQuantityItemTokensToUpdate.add(dbCartItem.token.id)
                zeroQuantityBrandCartTokensToUpdate.add(dbCartItem.brandCartToken.id)
            }
        }
        zeroQuantityItemTokensToUpdate.chunked(MAX_ITEMS_PER_BATCH_UPDATE).forEach { chunk ->
            cartsDatabaseProvider.get().cartItemsQueries.updateCartItemCartToken(
                cartToken = dbFromCart.token.id,
                cartTokenToUpdate = dbToCart.token.id,
                cartItemTokens = chunk,
            )
        }
        zeroQuantityBrandCartTokensToUpdate.chunked(MAX_ITEMS_PER_BATCH_UPDATE).forEach { chunk ->
            cartsDatabaseProvider.get().brandCartsQueries.updateBrandCartCartToken(
                cartToken = dbFromCart.token.id,
                cartTokenToUpdate = dbToCart.token.id,
                brandCartTokens = chunk,
            )

            // SQLDelight bypasses Hibernate's update listeners, so we need to manually publish events to generate
            // BrandCartEvents.
            jobPublisher.publish(
                PublishEntityChangedEventsJob(
                    brandCartTokens = chunk.mapToSet { it.toToken() },
                    entityChangedAt = clock.currentDateTime(),
                ),
            )
        }
    }
}
