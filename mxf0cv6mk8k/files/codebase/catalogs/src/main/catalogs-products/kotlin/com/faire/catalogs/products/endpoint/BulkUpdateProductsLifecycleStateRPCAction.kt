package com.faire.catalogs.products.endpoint

import com.faire.api.common.toValidatedToken
import com.faire.api.requireRequestNotNull
import com.faire.catalogs.products.service.ProductLifecycleStateService
import com.faire.catalogs.proto.BulkUpdateProductLifecycleStateRequest
import com.faire.catalogs.proto.BulkUpdateProductLifecycleStateResponse
import com.faire.catalogs.proto.CatalogsRPCServiceBulkUpdateProductsLifecycleStateBlockingServer
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import com.faire.product.toValidatedProductCreationSource
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@Singleton
@TagProductArea(ProductArea.PRODUCTS_API)
@OpenForTesting
internal class BulkUpdateProductsLifecycleStateRPCAction @Inject constructor(
    private val productLifecycleStateService: ProductLifecycleStateService,
) : WebAction, CatalogsRPCServiceBulkUpdateProductsLifecycleStateBlockingServer {

    @BackendAccess
    @LogRequest
    override fun BulkUpdateProductsLifecycleState(
        request: BulkUpdateProductLifecycleStateRequest,
    ): BulkUpdateProductLifecycleStateResponse {
        val productTokensToUpdateByState = request.updates
            .map { update ->
                val notNullLifecycleState = requireRequestNotNull(update.lifecycleState) {
                    "lifecycleState cannot be null"
                }
                val productToken = update.productToken?.toValidatedToken<PRODUCT>()
                val notNullProductToken = requireRequestNotNull(productToken) {
                    "productToken cannot be null"
                }
                notNullLifecycleState to notNullProductToken
            }
            .groupBy({ it.first }, { it.second })

        val source = request.changeSource?.toValidatedProductCreationSource()
        val errors = productLifecycleStateService.bulkUpdateProductsStatesByToken(productTokensToUpdateByState, source)
        return BulkUpdateProductLifecycleStateResponse(
            errorsByProductToken = errors.mapKeys { (productToken, _) -> productToken.id },
        )
    }
}
