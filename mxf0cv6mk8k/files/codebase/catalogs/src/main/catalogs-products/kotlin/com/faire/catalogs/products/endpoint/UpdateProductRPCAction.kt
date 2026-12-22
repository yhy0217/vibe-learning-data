package com.faire.catalogs.products.endpoint

import com.faire.catalogs.CatalogsCRUDApiHelper
import com.faire.catalogs.proto.CatalogsRPCServiceUpdateProductBlockingServer
import com.faire.catalogs.proto.UpdateProductRequest
import com.faire.catalogs.proto.UpdateProductResponse
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import com.faire.misk.authentication.ShippingAccess
import com.faire.misk.authentication.ShopIntegrationAccess
import com.faire.testing.OpenForTesting
import com.faire.webserver.Deadline
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction
import java.util.concurrent.TimeUnit

/**
 * Called by internal services to update products. Including the external API via backend monolith, and
 * shop-integration.
 */
@Singleton
@TagProductArea(ProductArea.PRODUCTS_API)
@OpenForTesting
internal class UpdateProductRPCAction @Inject constructor(
    private val catalogsCRUDApiHelper: CatalogsCRUDApiHelper,
) : WebAction, CatalogsRPCServiceUpdateProductBlockingServer {

    @BackendAccess
    @ShopIntegrationAccess
    @ShippingAccess
    @Deadline(1, TimeUnit.MINUTES)
    @LogRequest
    override fun UpdateProduct(request: UpdateProductRequest): UpdateProductResponse {
        return catalogsCRUDApiHelper.updateProduct(request)
    }
}
