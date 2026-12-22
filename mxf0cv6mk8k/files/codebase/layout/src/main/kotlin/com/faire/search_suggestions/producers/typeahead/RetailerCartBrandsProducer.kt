package com.faire.search_suggestions.producers.typeahead

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.executors.FaireExecutors
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.layout.LayoutBrand
import com.faire.search.brands.BrandsInActiveCartFetcher
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * Wrapper type for cart engagement data to distinguish from other sets in the producer graph.
 */
internal data class BrandCartEngagement(
    val brandTokens: Set<Token<BRAND>>,
) {
    companion object {
        fun engagementComparator(
            lastOrderDates: BrandLastOrderDates,
            cartEngagement: BrandCartEngagement,
            originalOrder: Map<Token<BRAND>, Int>,
        ): Comparator<Token<BRAND>> {
            return compareByDescending<Token<BRAND>> { it in lastOrderDates.dates }
                .thenByDescending { it in cartEngagement.brandTokens }
                .thenBy { originalOrder[it] ?: Int.MAX_VALUE }
        }
    }
}

private val logger = Logger.getLogger(ProductArea.SEARCH_SUGGESTIONS)

// Saturation and timeout are recoverable and per-request, so they can recur at keystroke volume.
// Static keys: one throttle window per condition, not per retailer.
private val slowLogger = SlowLogger(logger)

private const val THREAD_COUNT = 8
private const val MAX_QUEUE_SIZE = 1_000

private val TIMEOUT = Duration.ofMillis(100)
private val EMPTY = BrandCartEngagement(setOf())

/**
 * Producer that fetches brand tokens the retailer has in their cart (ATC engagement).
 *
 * Gated on [BrandMetadataGate.settingsEnabled], not [BrandMetadataGate.isEnabled]: the
 * engagement-based sort this feeds is specific to the metadata experiments, so heterogeneous
 * ranking must not also change which brands get fetched or how they're ordered.
 */
@Singleton
internal class RetailerCartBrandsProducer @Inject constructor(
    private val brandsInActiveCartFetcher: BrandsInActiveCartFetcher,
    private val settings: Settings,
    faireExecutors: FaireExecutors,
) : Producer {
    // Always a real pool, including in tests: the point of this producer is to abandon a slow fetch,
    // and a direct executor would run it inline where [TIMEOUT] can never fire.
    private val executorService = faireExecutors.newFixedThreadPool(
        "RetailerCartBrandsProducer-cart-brands",
        THREAD_COUNT,
        MAX_QUEUE_SIZE,
        // ABORT, not SILENTLY_DISCARD: a discarded task is never completed, so the request would
        // still wait out TIMEOUT before giving up. Aborting lets us shed on submit instead.
        workRejectionPolicy = FaireExecutors.WorkRejectionPolicy.ABORT,
    )

    @Produces
    fun produce(
        sessionData: SessionData?,
        brands: Map<Token<BRAND>, LayoutBrand>,
    ): BrandCartEngagement {
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionData)
            ?: return EMPTY
        if (!BrandMetadataGate.settingsEnabled(settings, retailerSessionData, recordAssignment = false)) {
            return EMPTY
        }
        if (brands.isEmpty()) {
            return EMPTY
        }

        // submit, not CompletableFuture.supplyAsync: CompletableFuture.cancel ignores the interrupt
        // flag by contract, so it would complete the future and leave the fetch running anyway.
        val future = try {
            executorService.submit<Set<Token<BRAND>>> {
                brandsInActiveCartFetcher.getBrandTokens(retailerSessionData.retailerToken)
            }
        } catch (e: RejectedExecutionException) {
            slowLogger.warn(
                key = "cart-brands-pool-saturated",
                messageSupplier = { "Cart brand fetch shed because the pool was saturated" },
            ) { mapOf(LogMetadataKeys.RETAILER_TOKEN to retailerSessionData.retailerToken.id) }
            return EMPTY
        }
        val cartBrands = try {
            future.get(TIMEOUT.toMillis(), TimeUnit.MILLISECONDS)
        } catch (e: TimeoutException) {
            // Interrupt, or the abandoned fetch keeps holding a pool thread after we stopped waiting.
            future.cancel(true)
            slowLogger.warn(
                key = "cart-brands-fetch-timeout",
                messageSupplier = { "Cart brand fetch timed out" },
            ) { mapOf(LogMetadataKeys.RETAILER_TOKEN to retailerSessionData.retailerToken.id) }
            return EMPTY
        } catch (e: InterruptedException) {
            // The request is being torn down; cancel so the fetch does not outlive it, and leave the
            // flag set so callers up the stack still see the interrupt.
            future.cancel(true)
            Thread.currentThread().interrupt()
            return EMPTY
        }
        return BrandCartEngagement(cartBrands.intersect(brands.keys))
    }
}
