package com.faire.homepage

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.layout.LayoutHomeFeedSettings.HOMEFEED_FPS_PAGE_SIZE
import com.faire.layout.home_feed.HomeFeedLayoutCompiler
import com.faire.proto.data.GetSDUIFilteredComponentsResponse
import com.faire.proto.data.HomeFeedLayoutRequest
import com.faire.proto.data.HomepageLayoutRequest
import com.faire.search.HomeFeedConstants.HOME_FEED_RETRIEVAL_SIZE
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Serves the home feed's batch endpoint from [HomeFeedLayoutCompiler]. Mirrors the legacy input
 * producer's request derivation: the rendered page size comes from [HOMEFEED_FPS_PAGE_SIZE] (the
 * request's own pagination data is validated but not used for slicing).
 *
 * [HomeFeedProductsService.resolveSharedRequestId] mints a requestId on page 1 and inherits it
 * from the session cache on later pages, which gives two properties. Sharing it across every batch
 * of one feed session is what keeps recorded tile positions a single 1..N sequence rather than
 * restarting at 1 per batch — the ramp's impression check groups on requestId to verify exactly
 * that.
 *
 * Pagination rides the [HomeFeedLayoutCompiler.getSDUIFilteredComponents] parameters alone and is
 * deliberately kept off [HomeFeedLayoutRequest]: the request is serialized onto the feed's
 * impression request, whose page-local pagination the warehouse adds to the already feed-absolute
 * tile positions when it derives absolute position. Because every batch of a feed session shares
 * one requestId, a page number recorded there is not even attributable to the batch it came from.
 */
@Singleton
internal class HomeFeedLayoutFetcher @Inject constructor(
    private val homeFeedLayoutCompiler: HomeFeedLayoutCompiler,
    private val homeFeedProductsService: HomeFeedProductsService,
    private val sessionDataProvider: SessionDataProvider,
    private val settings: Settings,
) {
    fun getHomeFeedComponents(
        retailerToken: Token<RETAILER>,
        request: HomepageLayoutRequest,
    ): GetSDUIFilteredComponentsResponse {
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionDataProvider.get())
            ?: throw IllegalStateException("Retailer session data is required")
        val pageNumber = request.pageNumber?.toInt() ?: 1
        val pageSize = settings.get(retailerSessionData, HOMEFEED_FPS_PAGE_SIZE).toInt()
        val requestId = homeFeedProductsService.resolveSharedRequestId(
            pageNumber = pageNumber,
            userSessionToken = retailerSessionData.userSessionToken.id,
        )

        return homeFeedLayoutCompiler.getSDUIFilteredComponents(
            identifier = retailerToken.id,
            request = HomeFeedLayoutRequest(
                returnRetrievalAndRankingDebugInfo = request.returnRetrievalAndRankingDebugInfo,
            ),
            pageNumber = pageNumber,
            pageSize = pageSize,
            totalResults = HOME_FEED_RETRIEVAL_SIZE,
            requestId = requestId,
        )
    }
}
