package com.faire.catalogs.products.endpoint

import com.faire.catalogs.products.service.ProductOptionManager
import com.faire.catalogs.proto.CatalogsRPCServiceGetProductOptionsLocalizedDataBlockingServer
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import com.faire.misk.authentication.CartsAccess
import com.faire.retailers.internal_service.InternalGetProductOptionsLocalizedDataRequest
import com.faire.retailers.internal_service.InternalGetProductOptionsLocalizedDataResponse
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@Singleton
@TagProductArea(ProductArea.PRODUCTS_API)
@OpenForTesting
internal class GetProductOptionsLocalizedDataAction @Inject constructor(
    private val productOptionManager: ProductOptionManager,
) : WebAction, CatalogsRPCServiceGetProductOptionsLocalizedDataBlockingServer {

    @BackendAccess
    @CartsAccess
    @LogRequest
    override fun GetProductOptionsLocalizedData(
        request: InternalGetProductOptionsLocalizedDataRequest,
    ): InternalGetProductOptionsLocalizedDataResponse {
        return productOptionManager.getProductOptionsLocalizedData(request)
    }
}
