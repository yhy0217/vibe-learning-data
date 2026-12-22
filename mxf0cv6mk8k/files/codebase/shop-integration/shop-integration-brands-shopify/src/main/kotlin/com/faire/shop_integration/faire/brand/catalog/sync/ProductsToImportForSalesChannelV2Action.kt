package com.faire.shop_integration.faire.brand.catalog.sync

import com.faire.BaseUrlSubdomain
import com.faire.api.Subdomain
import com.faire.api.requireRequest
import com.faire.core.common.OperationalDoc
import com.faire.core.logging.LogRequest
import com.faire.core.logging.RateLimitAccessLogging
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.PosProductOptionSearchBy
import com.faire.shop_integration.PosProductOptionSearchBy.PRODUCT_NAME
import com.faire.shop_integration.SearchProductsToImportForSalesChannelV2Response
import com.faire.shop_integration.UpdateProductsToImportForSalesChannelV2Request
import com.faire.shop_integration.UpdateProductsToImportForSalesChannelV2Request.ProductImportPreference.DO_NOT_PUBLISH
import com.faire.shop_integration.UpdateProductsToImportForSalesChannelV2Request.ProductImportPreference.PUBLISH
import com.faire.shop_integration.UpdateProductsToImportForSalesChannelV2Response
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.web.ShopifySalesChannelAppScoping
import com.faire.shop_integration.web.WebConstants.SHOPIFY_SALES_CHANNEL_PATH
import com.faire.webserver.Deadline
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.security.authz.Authenticated
import misk.web.Get
import misk.web.Post
import misk.web.QueryParam
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes
import java.util.concurrent.TimeUnit

private const val DEFAULT_PAGE_NUMBER = 1L
private const val DEFAULT_PAGE_SIZE = 20L

/**
 * Action to search products to import via shopify sales channel v2.
 * This action will be cleaned up after all brands are onboarded to shopify sales channel v2.
 * TODO(FD-238085): Remove this class once the feature is fully released.
 *
 * All migrated brands should have a record of `true` on the table and column:
 * `brand_links_release_statuses.creation_and_sync_released_for_existing_integration`
 *
 * Check the notion doc for more details about the migration plan:
 * https://www.notion.so/faire/Shopify-product-publishing-Scoping-ad87f4b54b0f4d96b6760b8f4534af3e?pvs=4#fff2efb5c25a80cab1c8d439bff4dca8
 */
@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class ProductsToImportForSalesChannelV2Action @Inject constructor(
    private val posProductImportPreferenceService: PosProductImportPreferenceService,
    private val linkScoping: BrandLinkScoping,
) : WebAction {
    @OperationalDoc(
        purpose = """
            Lists a brand's unlinked Shopify products with their import preferences and counts for the Shopify Sales
            Channel app, so the brand can choose which products to import into Faire.
        """,
        failureImpact = """
            The brand sees an error or an empty product list in the Shopify Sales Channel app during product import
            selection. Read-only and safe to retry by reloading. No data is written.
        """,
    )
    @Get("$SHOPIFY_SALES_CHANNEL_PATH/search-products-to-import-for-sales-channel-v2")
    @Subdomain(BaseUrlSubdomain.SHOP_INTEGRATION)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @RateLimitAccessLogging(ratePerSecond = 10)
    @Authenticated(services = ["shopify-sales-channel"])
    @ShopifySalesChannelAppScoping
    @Deadline(2, TimeUnit.MINUTES)
    fun searchPosProductsToImportForSalesChannelV2(
        @QueryParam("query") query: String?,
        @QueryParam("searchBy") searchBy: PosProductOptionSearchBy = PRODUCT_NAME,
        @QueryParam("pageNumber") pageNumber: Long = DEFAULT_PAGE_NUMBER,
        @QueryParam("pageSize") pageSize: Long = DEFAULT_PAGE_SIZE,
    ): SearchProductsToImportForSalesChannelV2Response {
        return posProductImportPreferenceService.searchUnlinkedProductsToImportForSalesChannelV2(
            posLinkId = linkScoping.posLinkId,
            query = query,
            searchBy = searchBy,
            pageNumber = pageNumber,
            pageSize = pageSize,
        )
    }

    @OperationalDoc(
        purpose = """
            Saves the brand's choice to import or not import selected Shopify products, or all products matching a
            search, as import preferences for the Shopify Sales Channel app.
        """,
        failureImpact = """
            The brand's selection is not saved and the app shows an error. Safe to retry because preferences are
            upserted per product. Products with no saved preference default to being imported.
        """,
    )
    @Post("$SHOPIFY_SALES_CHANNEL_PATH/update-products-to-import-for-sales-channel-v2")
    @Subdomain(BaseUrlSubdomain.SHOP_INTEGRATION)
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @RateLimitAccessLogging(ratePerSecond = 10)
    @Authenticated(services = ["shopify-sales-channel"])
    @ShopifySalesChannelAppScoping
    @Deadline(2, TimeUnit.MINUTES)
    @LogRequest
    fun updateProductsToImportForSalesChannelV2(
        @RequestBody request: UpdateProductsToImportForSalesChannelV2Request,
        @QueryParam("searchBy") searchBy: PosProductOptionSearchBy = PRODUCT_NAME,
    ): UpdateProductsToImportForSalesChannelV2Response {
        requireRequest(request.productImportPreference in setOf(PUBLISH, DO_NOT_PUBLISH)) {
            "The productImportPreference [PUBLISH or DO_NOT_PUBLISH] must be provided."
        }

        requireRequest(request.selectAll == true || request.externalIds.isNotEmpty()) {
            "Either selectAll must be true or externalIds must be provided."
        }

        posProductImportPreferenceService.upsertProductsToImportForSalesChannelV2(
            posLinkId = linkScoping.posLinkId,
            request = request,
            searchBy = searchBy,
        )

        return UpdateProductsToImportForSalesChannelV2Response()
    }
}
