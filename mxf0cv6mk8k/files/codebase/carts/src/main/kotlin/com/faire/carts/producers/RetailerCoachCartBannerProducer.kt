package com.faire.carts.producers

import com.faire.carts.CartSetting
import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.ValidatedGetCartRequest.BrandCartRetrievalParams.FilteredBrandCartRetrievalParams.PaginatedFilteredBrandCartRetrievalParams
import com.faire.carts.v2.CartRetailer
import com.faire.core.executors.FaireExecutors
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.localization.StringTranslator
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.carts.CartRetailerCoachBanner
import com.faire.retailers.RetailersClient
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

private val logger = Logger.getLogger(ProductArea.OPENING_SOON)
private val slowLogger = SlowLogger(logger)
private const val RETAILER_COACH_BOOKING_MODAL_PARAM = "retailer_coach_booking_modal"
private const val RETAILER_COACH_ELIGIBILITY_CHECK_FAILED_LOG_KEY = "retailer-coach-eligibility-check-failed"
private const val RETAILER_COACH_ELIGIBILITY_CHECK_TIMED_OUT_LOG_KEY = "retailer-coach-eligibility-check-timed-out"
private const val ELIGIBILITY_RPC_TIMEOUT_MS = 150L

@Singleton
@TagProductArea(ProductArea.OPENING_SOON)
internal class RetailerCoachCartBannerProducer @Inject constructor(
    private val settings: Settings,
    private val retailersClient: RetailersClient,
    private val stringTranslator: StringTranslator,
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
    faireExecutors: FaireExecutors,
) : Producer {
    private val rpcExecutor = faireExecutors.newVirtualThreadPerTaskExecutor("retailer-coach-cart-banner-rpc")

    @Produces
    fun produce(
        retailer: CartRetailer,
        validatedGetCartRequest: ValidatedGetCartRequest,
    ): CartRetailerCoachBanner? {
        if (!settings.get(retailer.token, CartSetting.ENABLE_RETAILER_COACH_CART_BANNER_261211)) return null

        val requestInfo = actionScopedRequestInformation.getIfInScope()
        if (requestInfo?.isMobileApp == true || requestInfo?.isPerfDarkReads == true) return null

        val params = validatedGetCartRequest.retrievalParams
        val isPaginatedFollowUpPage = params is PaginatedFilteredBrandCartRetrievalParams && params.cursor != null
        if (isPaginatedFollowUpPage) return null

        if (!isRetailerCoachEligibleWithinBudget(retailer)) return null

        return CartRetailerCoachBanner(
            title = stringTranslator.get("cart.retailer_coach_banner.title"),
            subtitle = stringTranslator.get("cart.retailer_coach_banner.subtitle"),
            ctaText = stringTranslator.get("cart.retailer_coach_banner.cta"),
            modalParam = RETAILER_COACH_BOOKING_MODAL_PARAM,
        )
    }

    private fun isRetailerCoachEligibleWithinBudget(retailer: CartRetailer): Boolean {
        val future = rpcExecutor.submit(Callable { retailersClient.isRetailerCoachEligible(retailer.token) })
        return try {
            future.get(ELIGIBILITY_RPC_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        } catch (e: TimeoutException) {
            future.cancel(true)
            slowLogger.warn(
                key = RETAILER_COACH_ELIGIBILITY_CHECK_TIMED_OUT_LOG_KEY,
                throwable = e,
                messageSupplier = { "Timed out checking Retailer Coach eligibility for cart banner" },
                metadataSupplier = { mapOf("retailerToken" to retailer.token.id) },
            )
            false
        } catch (_: InterruptedException) {
            future.cancel(true)
            Thread.currentThread().interrupt()
            false
        } catch (e: ExecutionException) {
            val cause = e.cause
            if (cause is Error) throw cause
            slowLogger.warn(
                key = RETAILER_COACH_ELIGIBILITY_CHECK_FAILED_LOG_KEY,
                throwable = cause ?: e,
                messageSupplier = { "Failed to check Retailer Coach eligibility for cart banner" },
                metadataSupplier = { mapOf("retailerToken" to retailer.token.id) },
            )
            false
        } catch (e: Exception) {
            slowLogger.warn(
                key = RETAILER_COACH_ELIGIBILITY_CHECK_FAILED_LOG_KEY,
                throwable = e,
                messageSupplier = { "Failed to check Retailer Coach eligibility for cart banner" },
                metadataSupplier = { mapOf("retailerToken" to retailer.token.id) },
            )
            false
        }
    }
}
