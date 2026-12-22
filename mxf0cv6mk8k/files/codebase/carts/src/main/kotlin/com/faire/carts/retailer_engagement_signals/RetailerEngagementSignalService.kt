package com.faire.carts.retailer_engagement_signals

import com.faire.carts.CartSetting.ENABLE_RETAILER_CART_ENGAGEMENT_SIGNALS_261002
import com.faire.carts.retailer_engagement_signals.RetailerEngagementActionType.BRAND_SEARCH
import com.faire.carts.retailer_engagement_signals.RetailerEngagementActionType.BRAND_VIEW
import com.faire.carts.retailer_engagement_signals.RetailerEngagementActionType.PRODUCT_VIEW
import com.faire.common.DateTimeRange
import com.faire.common.Token
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.comms_planner.braze.eventsender.BrazeEnqueueResult
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTimeZone

private const val ENQUEUE_CHUNK_SIZE = 100

@Singleton
@TagProductArea(ProductArea.RETAILER_MARKETING)
internal class RetailerEngagementSignalService @Inject constructor(
    private val retailerEngagementSignalsProvider: RetailerEngagementSignalsDynamoProvider,
    private val cartReader: RetailerEngagementCartReader,
    private val productViewEngagementBrazeEventSender: ProductViewEngagementBrazeEventSender,
    private val brandViewEngagementBrazeEventSender: BrandViewEngagementBrazeEventSender,
    private val brandSearchEngagementBrazeEventSender: BrandSearchEngagementBrazeEventSender,
    private val jobPublisher: JobPublisher,
    private val settings: Settings,
    private val clock: Clock,
) {
    fun enqueueBrazeEvents() {
        val now = clock.currentDateTime().withZone(DateTimeZone.UTC)
        retailerEngagementSignalsProvider.getNewestOccurredAtByRetailer(
            DateTimeRange(now.minusHours(RetailerEngagementSignalRanker.SCAN_LOOKBACK_HOURS), now),
        )
            .filterValues { newestOccurredAt -> RetailerEngagementSignalRanker.isDue(newestOccurredAt, now) }
            .keys
            .chunked(ENQUEUE_CHUNK_SIZE)
            .forEach { retailerTokens ->
                val enabledByRetailer = settings.batchRead(
                    retailerTokens.toSet(),
                    ENABLE_RETAILER_CART_ENGAGEMENT_SIGNALS_261002,
                )
                val jobs = retailerTokens
                    .filter { enabledByRetailer[it] == true }
                    .map { SendRetailerEngagementSignalBrazeEventsJob(it) }
                if (jobs.isNotEmpty()) {
                    jobPublisher.publishInBatch(jobs)
                }
            }
    }

    fun sendBrazeEventsForRetailer(retailerToken: Token<RETAILER>) {
        if (!isEnabledForRetailer(retailerToken)) return
        val candidates = RetailerEngagementSignalRanker.rank(
            retailerEngagementSignalsProvider.getCandidatesForRetailer(retailerToken),
            clock.currentDateTime(),
        )
        val cartsByToken = mutableMapOf<Token<CART>, RetailerEngagementCartContents>()
        candidates
            .firstOrNull { candidate ->
                val cart = cartsByToken.getOrPut(candidate.cartToken) { cartReader.getCartContents(candidate.cartToken) }
                when (candidate.actionType) {
                    PRODUCT_VIEW -> sendProductViewEngagement(candidate, cart)
                    BRAND_VIEW -> sendBrandViewEngagement(candidate, cart)
                    BRAND_SEARCH -> sendBrandSearchEngagement(candidate, cart)
                }
            }
    }

    private fun sendProductViewEngagement(
        candidate: RetailerEngagementSignalCandidate,
        cart: RetailerEngagementCartContents,
    ): Boolean {
        val productToken = candidate.entityToken.toToken<PRODUCT>()
        if (productToken !in cart.productTokens) return false

        return productViewEngagementBrazeEventSender.compileAndSendForRetailer(
            retailerToken = candidate.retailerToken,
            eventParameters = ProductViewEngagementEventParameters(
                productToken = productToken,
                brandToken = candidate.brandToken,
                interactionCount = candidate.interactionCount,
                isRepeatInteraction = candidate.isRepeatInteraction,
            ),
        ) == BrazeEnqueueResult.ENQUEUED
    }

    private fun sendBrandViewEngagement(
        candidate: RetailerEngagementSignalCandidate,
        cart: RetailerEngagementCartContents,
    ): Boolean {
        if (candidate.brandToken !in cart.brandTokens) return false

        return brandViewEngagementBrazeEventSender.compileAndSendForRetailer(
            retailerToken = candidate.retailerToken,
            eventParameters = BrandViewEngagementEventParameters(
                brandToken = candidate.brandToken,
                brandCartProductTokens = cart.productTokensByBrand[candidate.brandToken].orEmpty(),
                interactionCount = candidate.interactionCount,
                isRepeatInteraction = candidate.isRepeatInteraction,
            ),
        ) == BrazeEnqueueResult.ENQUEUED
    }

    private fun sendBrandSearchEngagement(
        candidate: RetailerEngagementSignalCandidate,
        cart: RetailerEngagementCartContents,
    ): Boolean {
        if (candidate.brandToken !in cart.brandTokens) return false

        return brandSearchEngagementBrazeEventSender.compileAndSendForRetailer(
            retailerToken = candidate.retailerToken,
            eventParameters = BrandSearchEngagementEventParameters(
                brandToken = candidate.brandToken,
                brandCartProductTokens = cart.productTokensByBrand[candidate.brandToken].orEmpty(),
                interactionCount = candidate.interactionCount,
                isRepeatInteraction = candidate.isRepeatInteraction,
            ),
        ) == BrazeEnqueueResult.ENQUEUED
    }

    private fun isEnabledForRetailer(retailerToken: Token<RETAILER>): Boolean {
        return settings.get(retailerToken, ENABLE_RETAILER_CART_ENGAGEMENT_SIGNALS_261002)
    }
}
