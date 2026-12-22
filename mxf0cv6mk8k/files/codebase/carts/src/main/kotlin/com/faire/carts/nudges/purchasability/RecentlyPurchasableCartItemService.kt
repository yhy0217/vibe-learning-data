package com.faire.carts.nudges.purchasability

import com.faire.carts.CartSetting.PRODUCT_BACK_IN_STOCK_NOTIFICATION_ELIGIBILITY_DAYS_CUTOFF
import com.faire.carts.CartSetting.PRODUCT_BACK_IN_STOCK_NOTIFICATION_ITEM_ADDED_TO_CART_DAYS_CUTOFF
import com.faire.carts.CartSetting.PRODUCT_BACK_IN_STOCK_NOTIFICATION_MAX_CANDIDATE_BRAND_CARTS
import com.faire.carts.CartSetting.PRODUCT_BACK_IN_STOCK_NOTIFICATION_MAX_CANDIDATE_ITEMS
import com.faire.carts.CartSetting.PRODUCT_BACK_IN_STOCK_NOTIFICATION_MIN_STOCK_OUT_MINUTES
import com.faire.carts.CartSetting.PRODUCT_BACK_IN_STOCK_NOTIFICATION_RESTOCK_AGE_PENALTY_USD_CENTS_PER_DAY
import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.metrics.BackInStockDroppedBrandCartMetric
import com.faire.carts.metrics.BackInStockDroppedBrandCartMetric.Reason
import com.faire.carts.metrics.BackInStockFeaturedBrandCartMetric
import com.faire.carts.metrics.BackInStockItemMissingProductDataMetric
import com.faire.carts.metrics.BackInStockItemOutcomeMetric
import com.faire.carts.metrics.BackInStockItemOutcomeMetric.Outcome
import com.faire.carts.nudges.CartsNudgeHelper
import com.faire.carts.persistence.CartsDatabase
import com.faire.carts.persistence.RetailerQueries
import com.faire.carts.producers.ShipmentLabelFormatter
import com.faire.carts.producers.ShipmentShopMoreFactory
import com.faire.carts.proto.GetRecentlyPurchasableCartItemResponse
import com.faire.carts.v2.BrandStatsWithItemBreakdown
import com.faire.carts.v2.CartDataFetcher
import com.faire.carts.v2.CartDataWithCartProduct
import com.faire.carts.v2.CartFetchSegmentationMetric
import com.faire.carts.v2.CartFetchSegmentationMetric.Labels.SEGMENT_NAME
import com.faire.carts.v2.CartRetailer
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.RETAILER
import com.faire.common.mapToSet
import com.faire.common.toEpochMillis
import com.faire.common.toOffsetDateTime
import com.faire.common.toToken
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.coerceAtLeast
import com.faire.core.money.currencyUnit
import com.faire.core.time.Clock
import com.faire.fbf.FaireFulfillmentEligibilityChecker
import com.faire.fbf.faire_source.FaireSourceLabelProvider
import com.faire.money.MoneyChanger
import com.faire.persistence.Transactor
import com.faire.proto.carts.BrandCart
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.FulfilledByFaireBenefitsType.FULFILLED_BY_FAIRE_LAUNCH_BENEFITS
import com.faire.proto.data.InformationMessage
import com.faire.settings.Settings
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import java.time.Duration

private const val CANDIDATES_SEGMENT = "back_in_stock_candidates"
private const val CART_DATA_SEGMENT = "back_in_stock_cart_data"
private const val BRAND_STATS_SEGMENT = "back_in_stock_brand_stats"

private val logger = Logger.getLogger(ProductArea.PRODUCT_PURCHASABILITY)

@TagProductArea(ProductArea.PRODUCT_PURCHASABILITY)
@Singleton
internal class RecentlyPurchasableCartItemService @Inject internal constructor(
    private val transactor: Transactor,
    private val cartsNudgeHelper: CartsNudgeHelper,
    private val cartsDatabaseProvider: Provider<CartsDatabase>,
    private val cartDataFetcher: CartDataFetcher,
    private val getCartRequestValidator: ValidatedGetCartRequest.Validator,
    private val settings: Settings,
    private val clock: Clock,
    private val moneyChanger: MoneyChanger,
    private val faireFulfillmentEligibilityChecker: FaireFulfillmentEligibilityChecker,
    private val shipmentLabelFormatter: ShipmentLabelFormatter,
    private val shipmentShopMoreFactory: ShipmentShopMoreFactory,
) {
    /**
     * Returns the back-in-stock cart item to feature for [retailerToken] and the totals of its brand cart over the
     * items the retailer can buy now, or an empty response when the retailer has no cart or no item can be featured.
     * It reads the newest candidates up to the configured item and brand cart limits, which bound the candidate
     * query and the single cart data load; loads their brand carts; drops with [BackInStockBrandCartFilter] those
     * that cannot make a good alert, judging the order maximum on stats over the buyable items; and picks the brand
     * cart and item with [FeaturedCartPickResolver]. A dropped brand cart still took one of the brand cart places,
     * because the reasons to drop it come from that load. The response says when a limit left candidates out. It
     * also carries the Faire Source label that web uses to colour the minimum bar, set only when the picked brand cart
     * has Faire Source launch benefits and the retailer is eligible for Faire Source. When the picked brand cart splits
     * into two or more shipments and one of them holds the restocked item, the totals, amount below the minimum and
     * size are that shipment's, sent with its "Shipment N of M" label and its brand-page link; the minimum stays the
     * brand's. Otherwise they are the whole brand cart's, with neither the label nor the link.
     */
    fun findRecentlyPurchasableCartItem(
        retailerToken: Token<RETAILER>,
    ): GetRecentlyPurchasableCartItemResponse {
        val maxCandidateItems = settings.get(PRODUCT_BACK_IN_STOCK_NOTIFICATION_MAX_CANDIDATE_ITEMS).coerceAtLeast(0)
        val maxCandidateBrandCarts = settings.get(PRODUCT_BACK_IN_STOCK_NOTIFICATION_MAX_CANDIDATE_BRAND_CARTS).coerceAtLeast(0)
        val now = clock.currentDateTime()

        val candidateLookup = trackSegment(CANDIDATES_SEGMENT) {
            findCandidates(retailerToken = retailerToken, now = now, maxCandidateItems = maxCandidateItems)
        }
        if (candidateLookup == null) {
            BackInStockItemOutcomeMetric.record(Outcome.NO_ACTIVE_CART)
            return GetRecentlyPurchasableCartItemResponse()
        }

        val selection = CandidateSelection.of(
            candidates = candidateLookup.candidates,
            maxCandidateItems = maxCandidateItems,
            maxCandidateBrandCarts = maxCandidateBrandCarts,
        )
        // Checked after the limits rather than on the query result, because a limit of 0 also leaves no candidate,
        // and the cart data load reads every brand cart in the cart when it is given no brand.
        if (selection.candidatesByBrandToken.isEmpty()) {
            BackInStockItemOutcomeMetric.record(Outcome.NO_ITEM)
            return GetRecentlyPurchasableCartItemResponse()
        }

        val retailer = candidateLookup.retailer
        val cartData = trackSegment(CART_DATA_SEGMENT) {
            cartDataFetcher.getCartData(
                retailer = retailer,
                validatedGetCartRequest = getCartRequestValidator.validateBrandCartsRequest(
                    cartToken = candidateLookup.cartToken,
                    brandTokens = selection.candidatesByBrandToken.keys,
                    retailerToken = retailer.token,
                ),
                skipItemsMissingProductData = true,
            )
        }
        val itemMissingProductDataCount = cartData.itemsMissingProductData.size
        if (itemMissingProductDataCount > 0) {
            BackInStockItemMissingProductDataMetric.record(itemMissingProductDataCount)
        }
        val loadedBrandCarts = BackInStockBrandCartFilter.filterLoaded(
            candidatesByBrandToken = selection.candidatesByBrandToken,
            cartData = cartData,
        )
        val buyableCartData = BackInStockBrandCartFilter.toBuyableCartData(
            cartData = cartData,
            brandCarts = loadedBrandCarts.kept,
        )
        // The stats helper logs every brand it cannot find in the cart data, so it gets only the brands kept
        // above, which all loaded.
        val brandStatsByBrandToken = trackSegment(BRAND_STATS_SEGMENT) {
            cartsNudgeHelper.getBrandStatsByBrandToken(
                retailer = retailer,
                brandTokens = loadedBrandCarts.kept.mapToSet { it.brandToken },
                cartData = buyableCartData,
            )
        }
        val filteredBrandCarts = BackInStockBrandCartFilter.filterAboveMaximum(
            selection = loadedBrandCarts,
            brandStatsByBrandToken = brandStatsByBrandToken,
        )
        val droppedReasons = filteredBrandCarts.droppedReasonByBrandToken.values
        for (reason in droppedReasons) {
            BackInStockDroppedBrandCartMetric.record(reason)
        }

        val pick = pickFeaturedCart(
            brandCarts = filteredBrandCarts.kept,
            brandStatsByBrandToken = brandStatsByBrandToken,
            nowMillis = now.millis,
        )
        // Log only when something shaped the pick, so that a plain lookup writes no line.
        if (selection.candidatesTruncated || droppedReasons.isNotEmpty() || itemMissingProductDataCount > 0 || pick == null) {
            logPick(
                retailerToken = retailerToken,
                selection = selection,
                droppedBrandCartCountByReason = droppedReasons.groupingBy { it }.eachCount(),
                itemMissingProductDataCount = itemMissingProductDataCount,
                checkoutReadyBrandCartCount = FeaturedCartPickResolver.countCheckoutReady(
                    brandCarts = filteredBrandCarts.kept,
                    brandStatsByBrandToken = brandStatsByBrandToken,
                ),
                pick = pick,
            )
        }
        if (pick == null) {
            BackInStockItemOutcomeMetric.record(Outcome.NO_BRAND_CART_LEFT)
            return GetRecentlyPurchasableCartItemResponse()
        }

        BackInStockItemOutcomeMetric.record(Outcome.ITEM)
        BackInStockFeaturedBrandCartMetric.record(
            checkoutReady = pick.checkoutReady,
            brandCartShipments = pick.brandStats.brandStats.shipments,
            describesShipment = pick.shipment != null,
        )
        return buildResponse(
            cartToken = candidateLookup.cartToken,
            retailer = retailer,
            pick = pick,
            selection = selection,
            buyableCartData = buyableCartData,
        )
    }

    private fun findCandidates(
        retailerToken: Token<RETAILER>,
        now: DateTime,
        maxCandidateItems: Int,
    ): CandidateLookup? {
        val restockCutoff = now.minusDays(settings.get(PRODUCT_BACK_IN_STOCK_NOTIFICATION_ELIGIBILITY_DAYS_CUTOFF))
        val addCutoff = now.minusDays(settings.get(PRODUCT_BACK_IN_STOCK_NOTIFICATION_ITEM_ADDED_TO_CART_DAYS_CUTOFF))
        val minimumStockOut = Duration.ofMinutes(
            settings.get(PRODUCT_BACK_IN_STOCK_NOTIFICATION_MIN_STOCK_OUT_MINUTES).toLong(),
        )

        return transactor.callPrimaryReadOnly { session ->
            val retailer = RetailerQueries.findByToken(session, retailerToken).toCartRetailer()
            val cartToken = retailer.cartToken ?: return@callPrimaryReadOnly null

            val candidates = cartsDatabaseProvider.get()
                .recentlyPurchasableCartItemsQueries
                .findRecentlyPurchasableCartItems(
                    cartToken = cartToken.id,
                    addedToCartCutoff = addCutoff.toOffsetDateTime().toLocalDateTime(),
                    minimumStockOutSeconds = minimumStockOut.seconds.toDouble(),
                    purchasableCutoff = restockCutoff.toOffsetDateTime().toLocalDateTime(),
                    // One row past the limit tells whether the limit left candidates out.
                    limit = maxCandidateItems + 1L,
                )
                .executeAsList()
                .map { row ->
                    BackInStockCandidate(
                        cartItemToken = row.cartItemToken.toToken(),
                        productOptionToken = row.productOptionToken.toToken(),
                        brandToken = row.brandToken.toToken(),
                        quantity = row.quantity,
                        addedToCartAtMillis = row.addedToCartAt.toEpochMillis(),
                        restockedAtMillis = row.lastBecamePurchasableAt.toEpochMillis(),
                    )
                }

            CandidateLookup(retailer = retailer, cartToken = cartToken, candidates = candidates)
        }
    }

    private fun pickFeaturedCart(
        brandCarts: List<BackInStockBrandCart>,
        brandStatsByBrandToken: Map<Token<BRAND>, BrandStatsWithItemBreakdown>,
        nowMillis: Long,
    ): FeaturedCartPick? {
        // The stats helper computes every brand's stats in one currency, so the first stats found give the currency
        // to convert the penalty into. Without stats, no brand cart can be picked.
        val statsCurrency = brandCarts
            .firstNotNullOfOrNull { brandStatsByBrandToken[it.brandToken] }
            ?.brandStats?.minimumAmount?.currencyUnit()
            ?: return null
        val restockAgePenaltyCentsPerDay = moneyChanger.convert(
            amountCents = settings.get(PRODUCT_BACK_IN_STOCK_NOTIFICATION_RESTOCK_AGE_PENALTY_USD_CENTS_PER_DAY),
            fromCurrency = CurrencyUnit.USD,
            toCurrency = statsCurrency,
        ).amountCents!!

        return FeaturedCartPickResolver.pick(
            brandCarts = brandCarts,
            brandStatsByBrandToken = brandStatsByBrandToken,
            nowMillis = nowMillis,
            restockAgePenaltyCentsPerDay = restockAgePenaltyCentsPerDay,
        )
    }

    private fun buildResponse(
        cartToken: Token<CART>,
        retailer: CartRetailer,
        pick: FeaturedCartPick,
        selection: CandidateSelection,
        buyableCartData: CartDataWithCartProduct,
    ): GetRecentlyPurchasableCartItemResponse {
        val candidate = pick.candidate
        val cardTotals = cardTotals(pick = pick, buyableCartData = buyableCartData)
        return GetRecentlyPurchasableCartItemResponse(
            cartToken = cartToken.id,
            productOptionToken = candidate.productOptionToken.id,
            brandCartTotal = cardTotals.total,
            brandMinimum = pick.brandStats.brandStats.minimumAmount,
            amountBelowMinimum = cardTotals.amountBelowMinimum,
            brandCartSize = cardTotals.size,
            shipmentLabel = cardTotals.shipmentLabel,
            shipmentShopMoreUrl = cardTotals.shipmentShopMoreUrl,
            cartItemQuantity = candidate.quantity,
            cartItemTotalAmount = pick.brandStats.itemsToTotal[candidate.cartItemToken],
            cartItemToken = candidate.cartItemToken.id,
            brandToken = candidate.brandToken.id,
            restockedAt = candidate.restockedAtMillis,
            addedToCartAt = candidate.addedToCartAtMillis,
            candidateBrandCartCount = selection.candidateBrandCartCount,
            candidatesTruncated = selection.candidatesTruncated,
            faireSourceLabel = resolveFaireSourceLabel(brandCart = pick.brandCart, retailer = retailer),
        )
    }

    /**
     * With separate order minimums only a shipment at the brand's minimum checks out, so when the picked brand cart
     * splits into shipments the card describes the one holding the restocked item; otherwise, including when no
     * shipment holds it, the whole brand cart.
     */
    private fun cardTotals(pick: FeaturedCartPick, buyableCartData: CartDataWithCartProduct): CardTotals {
        val itemShipment = pick.shipment ?: return brandCartTotals(pick = pick, buyableCartData = buyableCartData)
        return shipmentTotals(
            brandToken = pick.candidate.brandToken,
            itemShipment = itemShipment,
            buyableCartData = buyableCartData,
        )
    }

    private fun brandCartTotals(pick: FeaturedCartPick, buyableCartData: CartDataWithCartProduct): CardTotals {
        val brandStats = pick.brandStats.brandStats
        return CardTotals(
            total = brandStats.itemTotal,
            // The pick compares the raw amount, while callers read this field as what is still missing to reach
            // the minimum.
            amountBelowMinimum = brandStats.amountBelowMinimum.coerceAtLeast(0L),
            size = cartsNudgeHelper.getBrandCartSize(brandToken = pick.candidate.brandToken, cartData = buyableCartData),
        )
    }

    private fun shipmentTotals(
        brandToken: Token<BRAND>,
        itemShipment: BackInStockShipment,
        buyableCartData: CartDataWithCartProduct,
    ): CardTotals {
        val shipment = itemShipment.shipment
        // Only this shipment's items: the others would add their ship dates to the link's filter and their count to
        // the size.
        val shipmentItemTokens = shipment.cartItemTokens.toSet()
        val shipmentItems = buyableCartData.cartItems.filter { it.token?.toToken<CART_ITEM>() in shipmentItemTokens }
        return CardTotals(
            total = shipment.subtotal,
            amountBelowMinimum = shipment.amountBelowMinimum.coerceAtLeast(0L),
            size = cartsNudgeHelper.getCartItemsSize(
                cartItems = shipmentItems,
                products = buyableCartData.products,
                productOptions = buyableCartData.productOptions,
            ),
            shipmentLabel = shipmentLabelFormatter.orderLabel(position = itemShipment.position, count = itemShipment.count),
            shipmentShopMoreUrl = shipmentShopMoreFactory.alertBrandPageUrl(
                brandToken = brandToken,
                shipment = shipment,
                items = shipmentItems,
            ),
        )
    }

    private fun resolveFaireSourceLabel(brandCart: BrandCart, retailer: CartRetailer): InformationMessage? {
        val isFaireSource = brandCart.fulfilledByFaireBenefitsType == FULFILLED_BY_FAIRE_LAUNCH_BENEFITS &&
            faireFulfillmentEligibilityChecker.isFaireSourceEligibleRetailer(retailerToken = retailer.token)
        return if (isFaireSource) FaireSourceLabelProvider.generateFaireSourceLabel() else null
    }

    private fun logPick(
        retailerToken: Token<RETAILER>,
        selection: CandidateSelection,
        droppedBrandCartCountByReason: Map<Reason, Int>,
        itemMissingProductDataCount: Int,
        checkoutReadyBrandCartCount: Int,
        pick: FeaturedCartPick?,
    ) {
        val tokens = buildMap<String, Any> {
            put(LogMetadataKeys.RETAILER_TOKEN, retailerToken.id)
            if (pick != null) {
                put(LogMetadataKeys.BRAND_TOKEN, pick.candidate.brandToken.id)
                put(LogMetadataKeys.CART_ITEM_TOKEN, pick.candidate.cartItemToken.id)
            }
        }
        val details = buildMap<String, Any> {
            put("candidateRowCount", selection.candidateRowCount)
            put("candidateItemLimitHit", selection.candidateItemLimitHit)
            put("candidateBrandCartCount", selection.candidateBrandCartCount)
            put("candidateBrandCartLimitHit", selection.candidateBrandCartLimitHit)
            put("droppedBrandCartCountByReason", droppedBrandCartCountByReason)
            put("itemMissingProductDataCount", itemMissingProductDataCount)
            put("checkoutReadyBrandCartCount", checkoutReadyBrandCartCount)
            pick?.let { put("pickedCheckoutReady", it.checkoutReady) }
            pick?.brandStats?.brandStats?.amountBelowMinimum?.amountCents?.let {
                put("pickedAmountBelowMinimumCents", it)
            }
            pick?.shipment?.let { shipment ->
                put("pickedShipmentPosition", shipment.position)
                put("pickedShipmentCount", shipment.count)
            }
        }
        logger.info("Back-in-stock featured cart pick", tokens + CustomLogDetails.metadata(details))
    }

    private fun <T> trackSegment(segmentName: String, block: () -> T): T {
        return CartFetchSegmentationMetric.trackExecutionTime(
            labels = listOf(SEGMENT_NAME withValue segmentName),
            block = block,
        )
    }

    /**
     * The numbers the card's minimum bar and item count show, over the restocked item's shipment or the whole brand
     * cart. The label and the link are set only with a shipment's numbers, so an unset label tells callers the
     * numbers are the whole brand cart's; the link stays null when the shipment has no ship date to filter on.
     */
    private data class CardTotals(
        val total: FaireMoney,
        val amountBelowMinimum: FaireMoney,
        val size: Int,
        val shipmentLabel: String? = null,
        val shipmentShopMoreUrl: String? = null,
    )

    private data class CandidateLookup(
        val retailer: CartRetailer,
        val cartToken: Token<CART>,
        val candidates: List<BackInStockCandidate>,
    )

    private data class CandidateSelection(
        val candidatesByBrandToken: Map<Token<BRAND>, List<BackInStockCandidate>>,
        val candidateRowCount: Int,
        val candidateBrandCartCount: Int,
        val candidateItemLimitHit: Boolean,
        val candidateBrandCartLimitHit: Boolean,
    ) {
        val candidatesTruncated: Boolean
            get() = candidateItemLimitHit || candidateBrandCartLimitHit

        companion object {
            fun of(
                candidates: List<BackInStockCandidate>,
                maxCandidateItems: Int,
                maxCandidateBrandCarts: Int,
            ): CandidateSelection {
                val keptCandidates = candidates.take(maxCandidateItems)
                // groupBy keeps the order in which brands first appear, so after the sort the brand carts are
                // ordered by their newest candidate, and the brand cart limit keeps the most recently restocked.
                val allCandidatesByBrandToken = keptCandidates
                    .sortedWith(FeaturedCartPickResolver.restockOrder)
                    .groupBy { it.brandToken }
                return CandidateSelection(
                    candidatesByBrandToken = allCandidatesByBrandToken.entries
                        .take(maxCandidateBrandCarts)
                        .associate { it.key to it.value },
                    candidateRowCount = keptCandidates.size,
                    candidateBrandCartCount = allCandidatesByBrandToken.size,
                    candidateItemLimitHit = candidates.size > maxCandidateItems,
                    candidateBrandCartLimitHit = allCandidatesByBrandToken.size > maxCandidateBrandCarts,
                )
            }
        }
    }
}
