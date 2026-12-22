package com.faire.shop_integration.faire.brand.catalog

import com.faire.BaseUrlSubdomain
import com.faire.api.Subdomain
import com.faire.core.logging.RateLimitAccessLogging
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.persistence.Transactor
import com.faire.proto.data.UserRole
import com.faire.shop_integration.BrandCatalogImport.ProductSelectionType.ALL_PRODUCTS
import com.faire.shop_integration.BrandShopifyProductTagsResponse
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.link.brand.BrandLinkManager
import com.faire.shop_integration.syncpos.common.persistence.PosProductQueries
import com.faire.shop_integration.web.ShopifySalesChannelAppScoping
import com.faire.shop_integration.web.WebConstants.API_BRAND_PATH
import com.faire.shop_integration.web.WebConstants.SHOPIFY_SALES_CHANNEL_PATH
import com.faire.webserver.Deadline
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.security.authz.Authenticated
import misk.web.Get
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes
import org.jetbrains.annotations.VisibleForTesting
import java.util.concurrent.TimeUnit

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class GetShopifyProductTagsAction @Inject constructor(
    private val brandLinkManager: BrandLinkManager,
    private val linkScoping: BrandLinkScoping,
    private val brandCatalogImportService: BrandCatalogImportService,
    private val transactor: Transactor,
) : WebAction {
    /**
     * don't add code here, all the functionality should be in [handleRequest]
     */
    @Get("$API_BRAND_PATH/catalog-imports/available-shopify-product-tags")
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @RateLimitAccessLogging(ratePerSecond = 10)
    @UserSession(allowedRoles = [UserRole.MAKER])
    @Deadline(1, TimeUnit.MINUTES)
    fun getShopifyProductTags(): BrandShopifyProductTagsResponse {
        brandLinkManager.verifyStateIsLinked()
        return handleRequest()
    }

    /**
     * don't add code here, all the functionality should be in [handleRequest]
     */
    @Get("$SHOPIFY_SALES_CHANNEL_PATH/catalog-imports/available-shopify-product-tags")
    @Subdomain(BaseUrlSubdomain.SHOP_INTEGRATION)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @RateLimitAccessLogging(ratePerSecond = 10)
    @Authenticated(services = ["shopify-sales-channel"])
    @ShopifySalesChannelAppScoping
    @Deadline(1, TimeUnit.MINUTES)
    fun getShopifyProductTagsForSalesChannel(): BrandShopifyProductTagsResponse {
        return handleRequest()
    }

    @VisibleForTesting
    fun handleRequest(): BrandShopifyProductTagsResponse {
        val posLinkId = linkScoping.posLinkId
        val shopifyTags = transactor.callReplicaReadOnly { session ->
            val allValidProductIdsToImport = brandCatalogImportService.fetchProductsToImportData(
                session = session,
                productSelectionType = ALL_PRODUCTS,
                posLinkId = posLinkId,
            ).validPosProductIds

            allValidProductIdsToImport.asSequence().chunked(100).flatMapTo(HashSet()) { chunk ->
                PosProductQueries.getProductTagsFromProductIds(session, chunk)
            }
        }

        return BrandShopifyProductTagsResponse(tags = shopifyTags.sortedBy { it.lowercase() })
    }
}
