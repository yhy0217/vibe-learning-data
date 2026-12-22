package com.faire.shop_integration.syncpos.shopify.webhook

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.ratelimit.RateLimitConfiguration.RateLimiterType.GLOBAL_REDIS
import com.faire.ratelimit.RateLimitConfiguration.StagingOrPrereleaseRateLimitPolicy.NO_EXTRA_CREDITS
import com.faire.ratelimit.RateLimitConfigurationData
import com.faire.ratelimit.RateLimiterFactory
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.util.concurrent.TimeUnit

private val PRODUCT_FETCH_PER_POS_LINK_RATE_LIMIT = RateLimitConfigurationData(
    name = "SHOPIFY_LISTING_WEBHOOK_PRODUCT_FETCH_PER_POS_LINK",
    allowedCount = 30L,
    time = 1,
    timeUnit = TimeUnit.MINUTES,
    type = GLOBAL_REDIS,
    stagingOrPrereleasePolicy = NO_EXTRA_CREDITS,
)

/**
 * Caps how many single-product Shopify fetches product listing webhooks make per POS link, so a bulk re-list cannot
 * tie up the webhook consumers. Webhooks over the cap rely on the store-wide product pull instead.
 *
 * The cap is per POS link only; total load is bounded by the listing-webhook consumers and each store's Shopify query
 * budget. It fails open, with no cap, while Redis is down.
 */
@Singleton
internal class ShopifyListingWebhookProductFetchRateLimiter @Inject internal constructor(
    private val rateLimiterFactory: RateLimiterFactory,
) {
    fun tryAcquire(posLinkToken: Token<RETAILER_POS_LINK>): Boolean {
        return rateLimiterFactory.get(PRODUCT_FETCH_PER_POS_LINK_RATE_LIMIT).tryAcquire(posLinkToken)
    }
}
