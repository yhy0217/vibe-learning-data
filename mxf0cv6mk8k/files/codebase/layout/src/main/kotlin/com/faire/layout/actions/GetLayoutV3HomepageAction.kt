package com.faire.layout.actions

import com.faire.api.DarkReads
import com.faire.brand.promos.NextOrActivePromotionalEventFetcher
import com.faire.brand.promos.PromotionalEventLayoutTakeover
import com.faire.core.cache.WireCache
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.homepage.HomeFeedLayoutFetcher
import com.faire.layout.HomepageLayoutRequestNormalizer
import com.faire.layout.homepage.RealHomepageLayoutFetcher
import com.faire.layout.persistence.DbRetailer.Companion.getRetailer
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.GetSDUIFilteredComponentsRequest
import com.faire.proto.data.GetSDUIFilteredComponentsResponse
import com.faire.proto.data.LayoutElement.DisplayPage
import com.faire.proto.data.UserRole
import com.faire.proto.data.ViewLayout
import com.faire.recommendations.HomepageFeedEligibilityChecker
import com.faire.settings.definitions.RetailerOrBrandOrSessionIdentifier
import com.faire.testing.OpenForTesting
import com.faire.webserver.EntityTagCacheControlHeader
import com.faire.webserver.MonitorLatency
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped
import misk.web.Get
import misk.web.Post
import misk.web.QueryParam
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
@OpenForTesting
internal class GetLayoutV3HomepageAction @Inject constructor(
    private val contextProvider: ActionScoped<LayoutCompilerContext>,
    private val sessionDataProvider: SessionDataProvider,
    private val realHomepageLayoutFetcher: RealHomepageLayoutFetcher,
    private val homepageLayoutRequestNormalizer: HomepageLayoutRequestNormalizer,
    private val homeFeedLayoutFetcher: HomeFeedLayoutFetcher,
    private val wireCache: WireCache,
    private val homepageFeedEligibilityChecker: HomepageFeedEligibilityChecker,
    private val promotionalEventLayoutTakeover: PromotionalEventLayoutTakeover,
    private val nextOrActivePromotionalEventFetcher: NextOrActivePromotionalEventFetcher,
) : WebAction {
    @Post("/api/v3/layout/home-components")
    @DarkReads(overrideLocale = true)
    @RequestContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @EndpointPriority(Priority.CRITICAL)
    @UserSession(allowedRoles = [UserRole.RETAILER])
    @MonitorLatency
    @LogRequest
    fun apiFetchHomepageSDUIComponents(
        @RequestBody request: GetSDUIFilteredComponentsRequest,
    ): GetSDUIFilteredComponentsResponse {
        val sessionData = sessionDataProvider.getOrThrow()
        val retailerToken = sessionData.retailerToken
        if (retailerToken == null) {
            return GetSDUIFilteredComponentsResponse()
        }

        val retailer = wireCache.getRetailer(retailerToken)
        val event = nextOrActivePromotionalEventFetcher.getNextOrActive(
            identifier = RetailerOrBrandOrSessionIdentifier.FromRetailer(retailerToken),
        ).promotionalEvent
        val isMarketTakeoverActive = event?.let {
            promotionalEventLayoutTakeover.isMarketTakeoverActive(it, retailerToken)
        } ?: false

        val isEligibleForDefaultFeed = homepageFeedEligibilityChecker.isRetailerEligibleForDefaultFeed(retailer, isMarketTakeoverActive)
        val isEligibleForNuxFeed = homepageFeedEligibilityChecker.isRetailerEligibleForNuxFeed(retailer, isMarketTakeoverActive)

        if (!isMarketTakeoverActive && !isEligibleForDefaultFeed && !isEligibleForNuxFeed) {
            return GetSDUIFilteredComponentsResponse()
        }

        val normalizedRequest = homepageLayoutRequestNormalizer.normalize(request)
        return homeFeedLayoutFetcher.getHomeFeedComponents(
            retailerToken = retailerToken,
            request = normalizedRequest,
        )
    }

    @Get("/api/v3/layout/home")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @EndpointPriority(Priority.CRITICAL)
    @UserSession(allowedRoles = [UserRole.ALL])
    @MonitorLatency
    @EntityTagCacheControlHeader
    @DarkReads
    fun apiGetHomepageSDUI(
        @Suppress("unused") @QueryParam("version") version: Int?,
        @QueryParam("returnDebugInfo") returnDebugInfo: Boolean?,
    ): ViewLayout {
        val context = contextProvider.get()
        val retailerToken = context.retailerTokenOptional ?: return ViewLayout()

        val event = nextOrActivePromotionalEventFetcher.getNextOrActive(
            identifier = RetailerOrBrandOrSessionIdentifier.FromRetailer(retailerToken),
        ).promotionalEvent
        val takeOverDisplayPage = event?.let {
            promotionalEventLayoutTakeover.getHomepageTakeoverDisplayPage(it, retailerToken)
        }

        return realHomepageLayoutFetcher.getSDUIPage(
            identifier = retailerToken.id,
            displayPage = takeOverDisplayPage ?: DisplayPage.HOMEPAGE,
            retailer = context.retailer,
            returnRetrievalAndRankingDebugInfo = returnDebugInfo == true,
        )
    }
}
