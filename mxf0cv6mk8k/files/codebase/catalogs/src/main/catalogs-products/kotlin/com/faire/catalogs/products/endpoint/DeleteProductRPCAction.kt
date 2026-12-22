package com.faire.catalogs.products.endpoint

import com.faire.api.common.toValidatedToken
import com.faire.api.requireRequestNotNull
import com.faire.catalogs.products.service.ProductLifecycleStateService
import com.faire.catalogs.proto.CatalogsRPCServiceDeleteProductBlockingServer
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import com.faire.misk.authentication.ShopIntegrationAccess
import com.faire.product.toValidatedProductCreationSource
import com.faire.proto.products.DeleteProductRequest
import com.faire.proto.products.DeleteProductResponse
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@Singleton
@TagProductArea(ProductArea.PRODUCTS_API)
@OpenForTesting
internal class DeleteProductRPCAction @Inject constructor(
    private val productLifecycleStateService: ProductLifecycleStateService,
) : WebAction, CatalogsRPCServiceDeleteProductBlockingServer {

    @BackendAccess
    @ShopIntegrationAccess
    @LogRequest
    override fun DeleteProduct(request: DeleteProductRequest): DeleteProductResponse {
        // This endpoint does not use sessions. This is an internal s2s endpoint that assumes that the caller is a
        // trusted service and has verified ownership.
        val productToken = requireRequestNotNull(request.productToken?.toValidatedToken<PRODUCT>()) {
            "productToken"
        }
        val source = request.changeSource?.toValidatedProductCreationSource()

        productLifecycleStateService.deleteProduct(productToken, source)

        return DeleteProductResponse()
    }
}
