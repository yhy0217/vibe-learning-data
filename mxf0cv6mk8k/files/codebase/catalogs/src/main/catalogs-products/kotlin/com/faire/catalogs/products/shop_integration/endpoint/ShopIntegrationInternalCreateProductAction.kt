package com.faire.catalogs.products.shop_integration.endpoint

import com.faire.catalogs.products.internal.service.ShopIntegrationCreateProductHelper
import com.faire.catalogs.proto.CatalogsRPCServiceInternalCreateProductBlockingServer
import com.faire.catalogs.proto.InternalCreateProductRequest
import com.faire.catalogs.proto.InternalCreateProductResponse
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import com.faire.misk.authentication.ShopIntegrationAccess
import com.faire.testing.OpenForTesting
import com.faire.webserver.Deadline
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction
import java.util.concurrent.TimeUnit

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
@OpenForTesting
internal class ShopIntegrationInternalCreateProductAction @Inject constructor(
    private val shopIntegrationCreateProductHelper: ShopIntegrationCreateProductHelper,
) : WebAction, CatalogsRPCServiceInternalCreateProductBlockingServer {

    @BackendAccess // Required for shadow-writing
    @ShopIntegrationAccess
    @Deadline(1, TimeUnit.MINUTES)
    @DoNotLogRequest
    override fun InternalCreateProduct(request: InternalCreateProductRequest): InternalCreateProductResponse {
        return shopIntegrationCreateProductHelper.createProduct(request)
    }
}
