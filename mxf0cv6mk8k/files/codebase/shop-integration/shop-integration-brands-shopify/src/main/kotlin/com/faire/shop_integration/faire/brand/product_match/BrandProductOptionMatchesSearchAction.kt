package com.faire.shop_integration.faire.brand.product_match

import com.faire.BaseUrlSubdomain
import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.Subdomain
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.toToken
import com.faire.common.trimToNull
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.RateLimitAccessLogging
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.PaginationData
import com.faire.proto.data.RequestPaginationData
import com.faire.shop_integration.BrandProductOptionMatchSearchRequest
import com.faire.shop_integration.BrandProductOptionMatchSearchRequest.StateCategory.IGNORED
import com.faire.shop_integration.BrandProductOptionMatchSearchResponse
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.faire.brand.catalog.sync.ProductAutoCreationAndStatusSyncReleaseHelper
import com.faire.shop_integration.link.brand.BrandLinkManager
import com.faire.shop_integration.web.NonMutatingForShopifyImpersonation
import com.faire.shop_integration.web.ShopifySalesChannelAppScoping
import com.faire.shop_integration.web.WebConstants.SHOPIFY_SALES_CHANNEL_PATH
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.security.authz.Authenticated
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes
import org.jetbrains.annotations.VisibleForTesting

private const val DEFAULT_PRODUCT_PAGE_SIZE = 20L

@Singleton
@TagProductArea(ProductArea.BRAND_INTEGRATIONS)
internal class BrandProductOptionMatchesSearchAction @Inject constructor(
    private val brandLinkManager: BrandLinkManager,
    private val linkScoping: BrandLinkScoping,
    private val brandProductOptionMatchesService: BrandProductOptionMatchesService,
    private val productAutoCreationAndStatusSyncReleaseHelper: ProductAutoCreationAndStatusSyncReleaseHelper,
) : WebAction {

    @Post("$SHOPIFY_SALES_CHANNEL_PATH/product_option_matches")
    @Subdomain(BaseUrlSubdomain.SHOP_INTEGRATION)
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @RateLimitAccessLogging(ratePerSecond = 10)
    @Authenticated(services = ["shopify-sales-channel"])
    @ShopifySalesChannelAppScoping
    @NonMutatingForShopifyImpersonation
    @DoNotLogRequest
    fun getMatchesSalesChannel(
        @RequestBody request: BrandProductOptionMatchSearchRequest,
    ): BrandProductOptionMatchSearchResponse {
        return handleRequest(request)
    }

    @VisibleForTesting
    internal fun handleRequest(
        request: BrandProductOptionMatchSearchRequest,
    ): BrandProductOptionMatchSearchResponse {
        brandLinkManager.verifyStateIsLinked()

        val pageNumber = request.paginationData?.pageNumber ?: 1
        val pageSize = request.paginationData?.pageSize ?: DEFAULT_PRODUCT_PAGE_SIZE
        val query = request.query?.trimToNull()
        val brandOrderToken = request.brandOrderToken?.trimToNull()?.toToken<BRAND_ORDER>()
        val includeDeletedOptions = request.includeDeletedOptions ?: false
        val isProductAutoCreationAndStatusSyncReleased =
            productAutoCreationAndStatusSyncReleaseHelper.isReleasedForBrand(linkScoping.faireBrandToken)
        val includeIgnoredInUnlinkedOptions = if (isProductAutoCreationAndStatusSyncReleased) {
            request.includeIgnoredInUnlinkedOptions
        } else {
            null
        }

        if (includeDeletedOptions && request.state == null) {
            throw badRequest("Must specify state with includeDeletedOptions = true")
        }

        if (includeIgnoredInUnlinkedOptions != false && request.state == IGNORED) {
            throw badRequest("Sales Channel cannot request state = IGNORED")
        }

        val productsResult = brandProductOptionMatchesService.getMatches(
            pageNumber = pageNumber,
            pageSize = pageSize,
            brandLinkId = linkScoping.brandLinkId,
            state = request.state,
            query = query,
            brandOrderToken = brandOrderToken,
            includeDeletedOptions = includeDeletedOptions,
            unlinkedIncludesIgnored = includeIgnoredInUnlinkedOptions ?: true,
        )

        val pageCount = (productsResult.totalResults + pageSize - 1) / pageSize

        val nextRequest = if (pageNumber < pageCount) {
            request.copy(
                paginationData = RequestPaginationData(pageNumber + 1, pageSize),
            )
        } else {
            null
        }

        return BrandProductOptionMatchSearchResponse(
            paginationData = PaginationData(
                pageNumber = pageNumber,
                pageSize = pageSize,
                pageCount = pageCount,
                totalResults = productsResult.totalResults,
            ),
            nextRequest = nextRequest,
            matches = productsResult.matches,
            totalResultsByState = productsResult.totalResultsByState.mapKeys { it.key.name },
        )
    }
}
