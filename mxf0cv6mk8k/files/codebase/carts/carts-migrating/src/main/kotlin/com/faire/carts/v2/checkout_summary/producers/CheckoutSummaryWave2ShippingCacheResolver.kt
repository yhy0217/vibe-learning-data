package com.faire.carts.v2.checkout_summary.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.retailers.discovery_speed.DiscoverySpeedBundleH127XpResolver
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Single source of truth for Wave 2 checkout-summary shipping estimate cache reads and the
 * 20-minute entry-age cap across monolith and RPC checkout-summary paths.
 */
@TagProductArea(ProductArea.CHECKOUT)
@Singleton
class CheckoutSummaryWave2ShippingCacheResolver @Inject internal constructor(
    private val discoverySpeedBundleH127XpResolver: DiscoverySpeedBundleH127XpResolver,
    private val sessionDataProvider: SessionDataProvider,
) {
    data class CacheReadDecision(
        val shouldReadFromCache: Boolean,
        val maxCacheEntryAgeMillis: Long?,
    )

    fun resolveForCheckoutSummary(
        isCheckoutInterstitial: Boolean,
        isPerfDarkRead: Boolean,
    ): CacheReadDecision {
        if (isCheckoutInterstitial) {
            return CacheReadDecision(
                shouldReadFromCache = true,
                maxCacheEntryAgeMillis = null,
            )
        }
        val isWave2Enabled = isWave2Enabled(isPerfDarkRead = isPerfDarkRead)
        return CacheReadDecision(
            shouldReadFromCache = isWave2Enabled,
            maxCacheEntryAgeMillis = if (isWave2Enabled) MAX_CACHE_ENTRY_AGE_MILLIS else null,
        )
    }

    private fun isWave2Enabled(isPerfDarkRead: Boolean): Boolean {
        return discoverySpeedBundleH127XpResolver.isWave2Active(
            sessionData = sessionDataProvider.get(),
            recordAssignment = !isPerfDarkRead,
        )
    }

    companion object {
        const val MAX_CACHE_ENTRY_AGE_MILLIS = 20L * 60L * 1_000L
    }
}
