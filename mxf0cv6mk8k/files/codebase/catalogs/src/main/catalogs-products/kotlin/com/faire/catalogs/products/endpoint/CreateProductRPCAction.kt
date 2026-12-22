package com.faire.catalogs.products.endpoint

import com.faire.catalogs.CatalogsCRUDApiHelper
import com.faire.catalogs.proto.CatalogsRPCServiceCreateProductBlockingServer
import com.faire.catalogs.proto.CreateProductRequest
import com.faire.catalogs.proto.CreateProductResponse
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import com.faire.misk.authentication.CartsAccess
import com.faire.testing.OpenForTesting
import com.faire.webserver.Deadline
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction
import java.util.concurrent.TimeUnit

@Singleton
@TagProductArea(ProductArea.PRODUCTS_API)
@OpenForTesting
internal class CreateProductRPCAction @Inject constructor(
    private val catalogsCRUDApiHelper: CatalogsCRUDApiHelper,
) : WebAction,
    CatalogsRPCServiceCreateProductBlockingServer {

    @BackendAccess
    @CartsAccess
    @Deadline(2, TimeUnit.MINUTES)
    @DoNotLogRequest
    override fun CreateProduct(request: CreateProductRequest): CreateProductResponse {
        return catalogsCRUDApiHelper.createProduct(request)
    }
}
