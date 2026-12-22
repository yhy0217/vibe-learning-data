package com.faire.catalogs.products.shop_integration.endpoint

import com.faire.catalogs.products.internal.service.ShopIntegrationInternalUnpublishProductHelper
import com.faire.catalogs.proto.CatalogsRPCServiceInternalUnpublishProductBlockingServer
import com.faire.catalogs.proto.InternalUnpublishProductRequest
import com.faire.catalogs.proto.InternalUnpublishProductResponse
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import com.faire.misk.authentication.ShopIntegrationAccess
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_STATUS_SYNC)
@OpenForTesting
internal class ShopIntegrationInternalUnpublishProductAction @Inject constructor(
    private val shopIntegrationInternalUnpublishProductHelper: ShopIntegrationInternalUnpublishProductHelper,
) : WebAction, CatalogsRPCServiceInternalUnpublishProductBlockingServer {

    @BackendAccess // Required for shadow-writing
    @ShopIntegrationAccess
    @LogRequest
    override fun InternalUnpublishProduct(request: InternalUnpublishProductRequest): InternalUnpublishProductResponse {
        return shopIntegrationInternalUnpublishProductHelper.unpublishProduct(request)
    }
}
