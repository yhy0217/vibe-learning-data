package com.faire.shop_integration.faire.brand

import com.faire.BaseUrlSubdomain
import com.faire.api.Subdomain
import com.faire.core.logging.Logger
import com.faire.core.logging.RateLimitAccessLogging
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.core.time.Clock
import com.faire.proto.data.UserRole
import com.faire.shop_integration.GetBrandLinkSummaryResponse
import com.faire.shop_integration.PosLink.PosLinkState
import com.faire.shop_integration.link.brand.BrandLinkSummarizer
import com.faire.shop_integration.web.ShopifySalesChannelAppScoping
import com.faire.shop_integration.web.WebConstants.API_BRAND_PATH
import com.faire.shop_integration.web.WebConstants.SHOPIFY_SALES_CHANNEL_PATH
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton
import misk.concurrent.Sleeper
import misk.exceptions.BadRequestException
import misk.security.authz.Authenticated
import misk.web.Get
import misk.web.QueryParam
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes
import org.jetbrains.annotations.VisibleForTesting
import java.time.Duration

private val POLL_SLEEP_DURATION = Duration.ofMillis(100L)

private val logger = Logger.getLogger(ProductArea.BRAND_INTEGRATIONS)

@Singleton
@TagProductArea(ProductArea.BRAND_INTEGRATIONS)
internal class GetBrandSummaryAction @Inject constructor(
    private val brandLinkSummarizer: BrandLinkSummarizer,
    private val linkScoping: BrandLinkScoping,
    private val clock: Clock,
    private val sleeper: Sleeper,
    @Named("getSummaryLongPollingTimeoutMillis")
    private val longPollingTimeoutMillis: Long,
) : WebAction {

    /**
     * don't add code here, all the functionality should be in [handleRequest]
     */
    @Get("$API_BRAND_PATH/summary")
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @RateLimitAccessLogging(ratePerSecond = 10)
    @UserSession(allowedRoles = [UserRole.MAKER])
    fun getBrandSummary(
        @QueryParam("wait_state") waitForState: PosLinkState? = null,
    ): GetBrandLinkSummaryResponse {
        return handleRequest(waitForState)
    }

    /**
     * don't add code here, all the functionality should be in [handleRequest]
     */
    @Get("$SHOPIFY_SALES_CHANNEL_PATH/summary")
    @Subdomain(BaseUrlSubdomain.SHOP_INTEGRATION)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @RateLimitAccessLogging(ratePerSecond = 10)
    @Authenticated(services = ["shopify-sales-channel"])
    @ShopifySalesChannelAppScoping
    fun getBrandSummaryForShopifySalesChannel(): GetBrandLinkSummaryResponse {
        return handleRequest()
    }

    @VisibleForTesting
    internal fun handleRequest(waitForState: PosLinkState? = null): GetBrandLinkSummaryResponse {
        return if (waitForState == null) {
            getBrandSummaryResponse()
        } else {
            pollUntilSynchronizedOrTimeout(waitForState)
        }
    }

    private fun getBrandSummaryResponse(): GetBrandLinkSummaryResponse {
        val brandSummaryResult = brandLinkSummarizer.getBrandSummary()

        return GetBrandLinkSummaryResponse(summary = brandSummaryResult)
    }

    private fun pollUntilSynchronizedOrTimeout(
        waitForState: PosLinkState,
    ): GetBrandLinkSummaryResponse {
        val startTimeMillis = clock.currentTimeMillis()
        while (clock.currentTimeMillis() < startTimeMillis + longPollingTimeoutMillis) {
            val linkSummary = brandLinkSummarizer.getBrandSummary()
            if (linkSummary.state == waitForState) {
                logger.info { "Done polling - link state has reached $waitForState" }
                return GetBrandLinkSummaryResponse(linkSummary)
            }

            logger.info { "Sleeping $POLL_SLEEP_DURATION for link state to change [state=${linkSummary.state}]" }
            sleeper.sleep(POLL_SLEEP_DURATION)
            linkScoping.refreshScope()
        }

        // TODO (andrew): Use an exception mapper to handle an exception that actually allows 408 status. Misk has the
        // status codes as an enum so I can't throw an ActionException with a custom code :(
        logger.info { "Polling timeout waiting for $waitForState" }
        throw BadRequestException("Not finished synchronizing yet")
    }
}
