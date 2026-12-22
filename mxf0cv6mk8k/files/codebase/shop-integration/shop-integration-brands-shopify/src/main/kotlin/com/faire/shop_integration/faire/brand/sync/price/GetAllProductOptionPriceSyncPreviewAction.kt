package com.faire.shop_integration.faire.brand.sync.price

import com.faire.BaseUrlSubdomain
import com.faire.api.Subdomain
import com.faire.core.logging.RateLimitAccessLogging
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.GetAllProductOptionPriceSyncPreviewRequest.LinkedStatusFilter
import com.faire.shop_integration.GetAllProductOptionPriceSyncPreviewResponse
import com.faire.shop_integration.PriceSyncPreferenceSelection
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
import org.jetbrains.annotations.VisibleForTesting

private const val DEFAULT_PAGE_NUMBER = 1L
private const val DEFAULT_PAGE_SIZE = 20L

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRICE_SYNC)
internal class GetAllProductOptionPriceSyncPreviewAction @Inject constructor(
    private val allProductOptionPriceSyncPreviewFetcher: AllProductOptionPriceSyncPreviewFetcher,
) : WebAction {

    @Get("$SHOPIFY_SALES_CHANNEL_PATH/product-option-price-sync-previews")
    @Subdomain(BaseUrlSubdomain.SHOP_INTEGRATION)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @RateLimitAccessLogging(ratePerSecond = 10)
    @Authenticated(services = ["shopify-sales-channel"])
    @ShopifySalesChannelAppScoping
    fun getAllProductOptionPriceSyncPreview(
        @QueryParam("query") query: String?,
        @QueryParam("pageNumber") pageNumber: Long = DEFAULT_PAGE_NUMBER,
        @QueryParam("pageSize") pageSize: Long = DEFAULT_PAGE_SIZE,
        @QueryParam("linkedStatus") linkedStatus: LinkedStatusFilter = LinkedStatusFilter.LINKED_ONLY,
        @QueryParam("preserveCustomMarginOnFaire") preserveCustomMarginOnFaire: Boolean = false,
        @QueryParam("retailPricePercentage") retailPricePercentage: Long?,
        @QueryParam("wholesalePricePercentage") wholesalePricePercentage: Long?,
        @QueryParam("priceSyncPreferenceSelection") priceSyncPreferenceSelection: PriceSyncPreferenceSelection? = null,
    ): GetAllProductOptionPriceSyncPreviewResponse {
        return handleRequest(
            query = query,
            pageNumber = pageNumber,
            pageSize = pageSize,
            linkedStatus = linkedStatus,
            preserveCustomMarginOnFaire = preserveCustomMarginOnFaire,
            retailPricePercentage = retailPricePercentage,
            wholesalePricePercentage = wholesalePricePercentage,
            priceSyncPreferenceSelection = priceSyncPreferenceSelection,
        )
    }

    @VisibleForTesting
    internal fun handleRequest(
        query: String?,
        pageNumber: Long,
        pageSize: Long,
        linkedStatus: LinkedStatusFilter,
        preserveCustomMarginOnFaire: Boolean,
        retailPricePercentage: Long?,
        wholesalePricePercentage: Long?,
        priceSyncPreferenceSelection: PriceSyncPreferenceSelection? = null,
    ): GetAllProductOptionPriceSyncPreviewResponse {
        return allProductOptionPriceSyncPreviewFetcher
            .fetchAllProductPriceSyncPreview(
                query = query,
                pageNumber = pageNumber,
                pageSize = pageSize,
                linkedStatus = linkedStatus,
                preserveCustomMarginOnFaire = preserveCustomMarginOnFaire,
                retailPricePercentage = retailPricePercentage,
                wholesalePricePercentage = wholesalePricePercentage,
                priceSyncSelection = priceSyncPreferenceSelection,
            )
    }
}
