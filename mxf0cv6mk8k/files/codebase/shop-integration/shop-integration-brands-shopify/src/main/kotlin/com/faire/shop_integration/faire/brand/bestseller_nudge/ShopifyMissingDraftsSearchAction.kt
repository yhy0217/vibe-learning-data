package com.faire.shop_integration.faire.brand.bestseller_nudge

import com.faire.api.requireRequest
import com.faire.core.common.OperationalDoc
import com.faire.core.logging.LogRequest
import com.faire.core.logging.RateLimitAccessLogging
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.proto.data.UserRole
import com.faire.shop_integration.SearchShopifyMissingDraftsRequest
import com.faire.shop_integration.SearchShopifyMissingDraftsResponse
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.link.brand.BrandLinkManager
import com.faire.shop_integration.web.WebConstants.API_BRAND_PATH
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

private const val DEFAULT_PAGE_NUMBER = 1L
private const val DEFAULT_PAGE_SIZE = 25L
private const val MAX_PAGE_NUMBER = 10_000L
private const val MAX_PAGE_SIZE = 100L
private const val MAX_QUERY_LENGTH = 200

@OperationalDoc(
    purpose = """
        Returns a paginated list of Shopify bestsellers that only exist as unpublished/draft
        products on Faire, for the "missing drafts" bestseller nudge shown to Shopify-linked
        brands.
    """,
    failureImpact = """
        The brand sees an error loading the missing-drafts list; this is a read-only query the
        client can retry. No financial or downstream data impact.
    """,
)
@Singleton
@TagProductArea(ProductArea.SHOPIFY_BESTSELLER_NUDGE)
internal class ShopifyMissingDraftsSearchAction @Inject constructor(
    private val brandLinkManager: BrandLinkManager,
    private val linkScoping: BrandLinkScoping,
    private val shopifyMissingDraftsService: ShopifyMissingDraftsService,
) : WebAction {
    @Post("$API_BRAND_PATH/shopify/search")
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @RateLimitAccessLogging(ratePerSecond = 10)
    @UserSession(allowedRoles = [UserRole.MAKER])
    @LogRequest
    fun searchMissingDrafts(
        @RequestBody request: SearchShopifyMissingDraftsRequest,
    ): SearchShopifyMissingDraftsResponse {
        brandLinkManager.verifyStateIsLinked()

        val pageNumber = request.paginationData?.pageNumber ?: DEFAULT_PAGE_NUMBER
        val pageSize = request.paginationData?.pageSize ?: DEFAULT_PAGE_SIZE
        requireRequest(pageNumber in 1..MAX_PAGE_NUMBER) { "pageNumber must be between 1 and $MAX_PAGE_NUMBER" }
        requireRequest(pageSize in 1..MAX_PAGE_SIZE) { "pageSize must be between 1 and $MAX_PAGE_SIZE" }
        requireRequest((request.query?.length ?: 0) <= MAX_QUERY_LENGTH) {
            "query must be at most $MAX_QUERY_LENGTH characters"
        }

        return shopifyMissingDraftsService.search(
            brandToken = linkScoping.faireBrandToken,
            brandLinkToken = linkScoping.brandLinkToken,
            brandLinkId = linkScoping.brandLinkId,
            nameQuery = request.query,
            sortBy = request.sortBy,
            pageNumber = pageNumber.toInt(),
            pageSize = pageSize.toInt(),
        )
    }
}
