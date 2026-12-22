package com.faire.shop_integration.faire.brand.catalog

import com.faire.BaseUrlSubdomain
import com.faire.api.Subdomain
import com.faire.core.logging.RateLimitAccessLogging
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.PosProductOptionSearchBy
import com.faire.shop_integration.PosProductOptionSearchBy.PRODUCT_NAME
import com.faire.shop_integration.SearchProductsToImportResponse
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.match.BrandPosCatalogSearcher
import com.faire.shop_integration.web.ShopifySalesChannelAppScoping
import com.faire.shop_integration.web.WebConstants.SHOPIFY_SALES_CHANNEL_PATH
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.security.authz.Authenticated
import misk.web.Get
import misk.web.QueryParam
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

private const val DEFAULT_PAGE_NUMBER = 1L
private const val DEFAULT_PAGE_SIZE = 20L

/**
 * Action to search products to import from Shopify.
 */
@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class SearchProductsToImportAction @Inject constructor(
    private val brandPosCatalogSearcher: BrandPosCatalogSearcher,
    private val linkScoping: BrandLinkScoping,
) : WebAction {

    @Get("$SHOPIFY_SALES_CHANNEL_PATH/search-products-to-import")
    @Subdomain(BaseUrlSubdomain.SHOP_INTEGRATION)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @RateLimitAccessLogging(ratePerSecond = 10)
    @Authenticated(services = ["shopify-sales-channel"])
    @ShopifySalesChannelAppScoping
    fun searchPosProducts(
        @QueryParam("query") query: String?,
        @QueryParam("searchBy") searchBy: PosProductOptionSearchBy = PRODUCT_NAME,
        @QueryParam("pageNumber") pageNumber: Long = DEFAULT_PAGE_NUMBER,
        @QueryParam("pageSize") pageSize: Long = DEFAULT_PAGE_SIZE,
    ): SearchProductsToImportResponse {
        return brandPosCatalogSearcher.searchUnlinkedCatalogForBrand(
            posLinkId = linkScoping.posLinkId,
            query = query,
            searchBy = searchBy,
            pageNumber = pageNumber,
            pageSize = pageSize,
        )
    }
}
