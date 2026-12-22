package com.faire.catalogs.products.endpoint

import com.faire.api.common.toValidatedToken
import com.faire.api.requireRequestNotNull
import com.faire.catalogs.products.service.BrandProductWriteService
import com.faire.catalogs.products.service.ProductLifecycleStateService
import com.faire.catalogs.proto.CatalogsRPCServiceMigratingApisDeleteProductMigratingBlockingServer
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.misk.authentication.BackendAccess
import com.faire.product.toValidatedProductCreationSource
import com.faire.proto.data.UserRole
import com.faire.proto.products.DeleteProductRequest
import com.faire.proto.products.DeleteProductResponse
import com.faire.testing.OpenForTesting
import com.faire.webserver.ExtraMediaTypes
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Delete
import misk.web.PathParam
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.PRODUCTS_API)
@OpenForTesting
internal class DeleteProductAction @Inject constructor(
    private val brandProductWriteService: BrandProductWriteService,
    private val productLifecycleStateService: ProductLifecycleStateService,
) : WebAction, CatalogsRPCServiceMigratingApisDeleteProductMigratingBlockingServer {
    @Delete("/api/catalogs/v2/product/{product_token}")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.MAKER])
    fun deleteProduct(
        @PathParam("product_token") productToken: String,
    ): DeleteProductResponse {
        brandProductWriteService.deleteProduct(productToken.toToken())
        return DeleteProductResponse()
    }

    // Not currently called by any client. This s2s endpoint doesn't know who its eventual callers will be (brand
    // portal migration traffic, external API, or something else), so it takes the change source from the request
    // rather than assuming one, mirroring DeleteProductRPCAction.
    @BackendAccess
    @UserSession(allowedRoles = [UserRole.MAKER])
    @LogRequest
    override fun DeleteProductMigrating(request: DeleteProductRequest): DeleteProductResponse {
        val productToken = requireRequestNotNull(request.productToken?.toValidatedToken<PRODUCT>()) {
            "productToken"
        }
        val source = request.changeSource?.toValidatedProductCreationSource()

        productLifecycleStateService.deleteProduct(productToken, source)

        return DeleteProductResponse()
    }
}
