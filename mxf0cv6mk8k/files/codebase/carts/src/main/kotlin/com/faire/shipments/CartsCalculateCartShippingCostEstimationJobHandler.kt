package com.faire.shipments

import com.faire.carts.BrandCartItemsHashService
import com.faire.carts.persistence.CartItemQueries
import com.faire.carts.persistence.CartQueries
import com.faire.carts.persistence.CartShippingCostEstimateQueries
import com.faire.carts.persistence.DbCartItem
import com.faire.carts.persistence.DbCartShippingCostEstimate
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.common.mapToSet
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.ShippingWindow
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.proto.carts.BrandCart
import com.faire.proto.data.FreeShippingInformation
import com.faire.proto.data.ShippingCostEstimate
import com.faire.proto.data.ShippingEstimatePolicy
import com.faire.shipments.CartsCalculateShippingCostEstimationMetric.Labels.SEGMENT
import com.faire.shipments.CartsCalculateShippingCostEstimationMetric.SegmentsToMeasure.SHIPPING_COST_ESTIMATION
import com.faire.shipments.cost.BrandAndShippingWindow
import com.faire.shipments.cost_prediction.CartShippingEstimateService
import com.faire.shipments.cost_prediction.ShippingCostEstimateResponse
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime

private val logger = Logger.getLogger(ProductArea.SHIPPING)

@TagProductArea(ProductArea.SHIPPING)
@Singleton
internal class CartsCalculateCartShippingCostEstimationJobHandler @Inject constructor(
    private val transactor: Transactor,
    private val cartShippingCostEstimateService: CartShippingEstimateService,
    private val cartItemsHashService: BrandCartItemsHashService,
    private val dbCartShippingEstimateFactory: DbCartShippingCostEstimate.Factory,
    private val clock: Clock,
) : JobHandler<CalculateCartShippingCostEstimationJob> {
    override fun handle(job: CalculateCartShippingCostEstimationJob): JobRun {
        val context = transactor.callPrimaryReadOnly { session ->
            val dbCart = CartQueries.findByToken(session, job.cartToken)
            val dbRetailer = dbCart.retailer ?: return@callPrimaryReadOnly HandleContext.Skip
            val dbBrandCart = dbCart.getBrandCarts().singleOrNull { it.brandToken == job.brandToken }

            if (!dbCart.active || dbBrandCart?.state != BrandCart.State.ACTIVE) {
                HandleContext.Inactive
            } else {
                val dbCartItems = CartItemQueries.findByTokensWithPositiveQuantity(
                    session = session,
                    cartItemTokens = job.brandCartItemTokens,
                )
                HandleContext.Active(
                    userToken = dbRetailer.ownerUserToken!!,
                    retailerCurrency = dbRetailer.currencyUnit,
                    retailerToken = dbRetailer.token,
                    cartItemsHash = cartItemsHashService.getBrandCartItemsHash(
                        dbCartItems.map { it.toCartItemForShippingCostEstimation() },
                    ),
                )
            }
        }

        if (context is HandleContext.Skip) {
            return JobRun.skip()
        }

        val activeContext = context as? HandleContext.Active

        // Compute the shipping estimate outside of the DB transaction so we don't hold a
        // connection open while the estimate service makes network calls.
        val estimates = activeContext?.let { active ->
            CartsCalculateShippingCostEstimationMetric.trackExecutionTime(
                labels = listOf(SEGMENT withValue SHIPPING_COST_ESTIMATION),
            ) {
                cartShippingCostEstimateService.getShippingEstimate(
                    userToken = active.userToken,
                    cartToken = job.cartToken,
                    brandToken = job.brandToken,
                    retailerCurrency = active.retailerCurrency,
                    retailerToken = active.retailerToken,
                    shippingAddressToken = null,
                    shippingEstimatePolicy = ShippingEstimatePolicy.GUARANTEED_FULL,
                )
            }
        }

        val estimatedAtTimestamp = clock.currentDateTime()

        return transactor.callPrimary { session ->
            // Get all currently estimated shipping windows for the brand
            val dbExistingShippingEstimates = CartShippingCostEstimateQueries.getEstimatesForBrandInCart(
                session = session,
                cartToken = job.cartToken,
                brandToken = job.brandToken,
            )

            val dbCart = CartQueries.findByToken(session, job.cartToken)
            val dbBrandCart = dbCart.getBrandCarts().singleOrNull { it.brandToken == job.brandToken }
            val isActive = dbCart.active && dbBrandCart?.state == BrandCart.State.ACTIVE

            // if the cart or brand cart is no longer active — including if it became inactive while we
            // were computing the estimate outside the transaction — delete all existing estimates and
            // we're done
            if (activeContext == null || estimates == null || !isActive) {
                for (dbCartShippingEstimate in dbExistingShippingEstimates) {
                    session.delete(dbCartShippingEstimate)
                }
                return@callPrimary JobRun.done()
            }

            val dbCartItems = CartItemQueries.findByTokensWithPositiveQuantity(
                session = session,
                cartItemTokens = job.brandCartItemTokens,
            )

            // If the cart's items changed while we were computing the estimate outside the transaction,
            // skip persisting so we don't store an estimate for a stale cart; the cart update enqueues
            // its own estimation job.
            val currentCartItemsHash = cartItemsHashService.getBrandCartItemsHash(
                dbCartItems.map { it.toCartItemForShippingCostEstimation() },
            )
            if (currentCartItemsHash != activeContext.cartItemsHash) {
                return@callPrimary JobRun.skip()
            }

            val shippingWindowToCartItems = dbCartItems.groupBy { it.productOption.getExpectedShipWindow() }

            // Determine what, if any, shipping windows are new
            val newShippingWindows =
                shippingWindowToCartItems.keys - dbExistingShippingEstimates.mapToSet { it.shippingWindow }

            // Get a new shipping estimate for each new shipping window and create the associated entity
            for (shippingWindow in newShippingWindows) {
                maybeCreateShippingPredictionForWindow(
                    session = session,
                    cartToken = job.cartToken,
                    brandToken = job.brandToken,
                    shippingWindow = shippingWindow,
                    shippingWindowToCartItems = shippingWindowToCartItems,
                    estimates = estimates,
                    estimatedAtTimestamp = estimatedAtTimestamp,
                )
            }

            for (dbCartShippingEstimate in dbExistingShippingEstimates) {
                val brandAndShippingWindow = BrandAndShippingWindow(
                    brandToken = job.brandToken,
                    shippingWindow = dbCartShippingEstimate.shippingWindow,
                )

                val shippingEstimate = estimates.brandShippingWindowToCostResult[brandAndShippingWindow]
                    ?.estimatedCost

                val freeShippingReason = estimates.brandShippingWindowToCostResult[brandAndShippingWindow]
                    ?.freeShippingInformation
                    ?.reason

                val dbCartItemsInShippingWindow = shippingWindowToCartItems[dbCartShippingEstimate.shippingWindow] ?: listOf()

                // For existing estimates, if the shipping window does not match any of the current estimated shipping
                // windows, or we don't have a new estimate for some reason or the cart is no longer active, delete the entity
                if (dbCartItemsInShippingWindow.isEmpty()
                    || shippingEstimate == null
                    || shippingEstimate.expectedCost == null
                    || shippingEstimate.source == null
                ) {
                    session.delete(dbCartShippingEstimate)
                    continue
                }

                // For existing estimates, if the hash for the shipping window has changed or the estimate is stale,
                // update the hash the estimate, saving the result in the existing entity
                maybeUpdateShippingPrediction(
                    session = session,
                    cartToken = job.cartToken,
                    brandToken = job.brandToken,
                    dbCartShippingCostEstimate = dbCartShippingEstimate,
                    brandAndShippingWindow = brandAndShippingWindow,
                    dbCartItemsInShippingWindow = dbCartItemsInShippingWindow,
                    shippingEstimate = shippingEstimate,
                    estimatedAtTimestamp = estimatedAtTimestamp,
                    freeShippingReason = freeShippingReason,
                )
            }

            JobRun.done()
        }
    }

    private fun maybeCreateShippingPredictionForWindow(
        session: WriteSession,
        cartToken: Token<CART>,
        brandToken: Token<BRAND>,
        shippingWindow: ShippingWindow?,
        shippingWindowToCartItems: Map<ShippingWindow?, List<DbCartItem>>,
        estimates: ShippingCostEstimateResponse,
        estimatedAtTimestamp: DateTime,
    ) {
        val brandAndShippingWindow = BrandAndShippingWindow(
            brandToken = brandToken,
            shippingWindow = shippingWindow,
        )

        val shippingEstimate = estimates.brandShippingWindowToCostResult[brandAndShippingWindow]
            ?.estimatedCost
            ?: return

        val freeShippingReason = estimates.brandShippingWindowToCostResult[brandAndShippingWindow]
            ?.freeShippingInformation
            ?.reason

        if (shippingEstimate.expectedCost == null || shippingEstimate.source == null) {
            logger.warn(
                message = "Shipping estimate is null for brand and shipping window",
                metadata = mapOf(
                    "metadata" to mapOf(
                        "brandToken" to brandToken.id,
                        "shippingWindow" to shippingWindow.toString(),
                    ),
                ),
            )
            return
        }

        val cartItemsInShippingWindow = shippingWindowToCartItems[shippingWindow] ?: listOf()
        val cartItemsHashMap = cartItemsHashService.getBrandCartItemsHashPerShippingWindow(
            cartItems = cartItemsInShippingWindow.map { it.toCartItemForShippingCostEstimation() },
        )
        val cartItemsHash = cartItemsHashMap[brandAndShippingWindow] ?: return

        dbCartShippingEstimateFactory.create(
            session = session,
            cartToken = cartToken,
            brandToken = brandToken,
            cartItemsHash = cartItemsHash,
            shippingWindow = shippingWindow,
            estimate = shippingEstimate,
            estimatedAt = estimatedAtTimestamp,
            freeShippingReason = freeShippingReason,
        )
    }

    private fun maybeUpdateShippingPrediction(
        session: WriteSession,
        cartToken: Token<CART>,
        brandToken: Token<BRAND>,
        dbCartShippingCostEstimate: DbCartShippingCostEstimate,
        brandAndShippingWindow: BrandAndShippingWindow,
        dbCartItemsInShippingWindow: List<DbCartItem>,
        shippingEstimate: ShippingCostEstimate,
        estimatedAtTimestamp: DateTime,
        freeShippingReason: FreeShippingInformation.FreeShippingReason?,
    ) {
        val cartItemsHashMap = cartItemsHashService.getBrandCartItemsHashPerShippingWindow(
            cartItems = dbCartItemsInShippingWindow.map { it.toCartItemForShippingCostEstimation() },
        )
        val cartItemsHash = cartItemsHashMap[brandAndShippingWindow]

        if (cartItemsHash == null) {
            logger.warn(
                message = "Null cart items hash calculated for existing shipping window",
                metadata = mapOf(
                    "metadata" to mapOf(
                        "shippingEstimateToken" to dbCartShippingCostEstimate.token.id,
                        "cartToken" to cartToken.id,
                        "brandToken" to brandToken.id,
                        "shippingWindow" to dbCartShippingCostEstimate.shippingWindow.toString(),
                    ),
                ),
            )
            return
        }

        val isStaleEstimate = clock.currentDateTime().isAfter(
            dbCartShippingCostEstimate.lastEstimatedAt.plusDays(STALE_CALCULATION_THRESHOLD_DAYS),
        )

        if (dbCartShippingCostEstimate.cartItemsHash != cartItemsHash || isStaleEstimate) {
            dbCartShippingCostEstimate.cartItemsHash = cartItemsHash
            dbCartShippingCostEstimate.setEstimatedShippingCost(shippingEstimate, estimatedAtTimestamp)
            dbCartShippingCostEstimate.freeShippingReason = freeShippingReason
            session.update(dbCartShippingCostEstimate)
        }
    }

    private sealed interface HandleContext {
        object Skip : HandleContext

        object Inactive : HandleContext

        data class Active(
            val userToken: Token<USER>,
            val retailerCurrency: CurrencyUnit,
            val retailerToken: Token<RETAILER>,
            val cartItemsHash: String,
        ) : HandleContext
    }

    companion object {
        const val STALE_CALCULATION_THRESHOLD_DAYS: Int = 14
    }
}
