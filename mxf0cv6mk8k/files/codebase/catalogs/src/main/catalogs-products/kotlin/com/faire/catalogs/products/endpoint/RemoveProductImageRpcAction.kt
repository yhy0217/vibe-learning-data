package com.faire.catalogs.products.endpoint

import com.faire.api.common.toValidatedToken
import com.faire.api.requireRequestNotNull
import com.faire.catalogs.products.service.ProductImageManager
import com.faire.catalogs.proto.CatalogsRPCServiceRemoveProductImageBlockingServer
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import com.faire.proto.products.RemoveProductImageRequest
import com.faire.proto.products.RemoveProductImageResponse
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@Singleton
@TagProductArea(ProductArea.PRODUCTS_API)
@OpenForTesting
internal class RemoveProductImageRpcAction @Inject constructor(
    private val productImageManager: ProductImageManager,
) : WebAction, CatalogsRPCServiceRemoveProductImageBlockingServer {

    @BackendAccess
    @LogRequest
    override fun RemoveProductImage(request: RemoveProductImageRequest): RemoveProductImageResponse {
        // This endpoint does not use sessions. This is an internal s2s endpoint that assumes that the caller is a
        // trusted service and has verified ownership.
        val productToken = requireRequestNotNull(request.productToken?.toValidatedToken<PRODUCT>()) {
            "productToken"
        }
        val imageToken = requireRequestNotNull(request.imageToken?.toValidatedToken<IMAGE>()) {
            "imageToken"
        }

        productImageManager.removeProductImage(productToken, imageToken)

        return RemoveProductImageResponse()
    }
}
