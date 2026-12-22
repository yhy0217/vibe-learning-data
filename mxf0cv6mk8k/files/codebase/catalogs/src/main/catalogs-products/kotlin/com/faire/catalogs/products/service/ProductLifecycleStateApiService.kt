package com.faire.catalogs.products.service

import com.faire.api.ApiException
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.session.SessionDataProvider
import com.faire.product.ProductCreationSourceTracker
import com.faire.product.ProductOwnershipChecker
import com.faire.proto.data.BulkDeleteProductsRequest
import com.faire.proto.data.BulkDeleteProductsResponse
import com.faire.proto.data.BulkUpdateProductLifecycleStateRequest
import com.faire.proto.data.BulkUpdateProductLifecycleStateResponse
import com.faire.proto.data.Product
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Handles basic logic API requests that call ProductLifecycleStateService.
 */
@Singleton
internal class ProductLifecycleStateApiService @Inject constructor(
    private val productLifecycleStateService: ProductLifecycleStateService,
    private val productOwnershipChecker: ProductOwnershipChecker,
    private val sessionDataProvider: SessionDataProvider,
    private val productCreationSourceTracker: ProductCreationSourceTracker,
) {
    fun bulkDeleteProducts(brandToken: Token<BRAND>, request: BulkDeleteProductsRequest): BulkDeleteProductsResponse {
        val sessionData = sessionDataProvider.getOrThrow()
        val productTokens = request.productTokens.map { it.toToken<PRODUCT>() }

        if (productTokens.isEmpty()) {
            throw ApiException.badRequest("Must provide product tokens")
        }

        sessionData.checkEmployeeOrUserOf(brandToken)
        if (!productOwnershipChecker.areProductsOwnedByBrand(brandToken, productTokens)) {
            throw ApiException.unauthorized()
        }

        val productCreationSource = productCreationSourceTracker.getSourceForCurrentUserWith(
            Product.CreatedWith.BRAND_PORTAL_MULTIPLE_PRODUCTS,
        )

        val failures = productLifecycleStateService.deleteProductsByToken(productTokens, productCreationSource)
        val failuresByToken = failures.mapKeys { it.key.id }

        return BulkDeleteProductsResponse(
            errors = failuresByToken.mapValues { it.value.localizedMessage ?: it.value.debugMessage ?: "" },
            failures = failuresByToken,
            productsUpdated = request.productTokens.size - failuresByToken.size,
        )
    }

    fun bulkUpdateProductLifecycleState(
        brandToken: Token<BRAND>,
        request: BulkUpdateProductLifecycleStateRequest,
    ): BulkUpdateProductLifecycleStateResponse {
        val productState = request.state ?: throw ApiException.badRequest("Lifecycle State must be set")

        if (productState == Product.LifecycleState.SOFT_DELETED) {
            throw ApiException.badRequest("Can not delete with this API. See /api/product/bulk-delete")
        }

        val sessionData = sessionDataProvider.getOrThrow()
        val productTokens = request.productTokens.map { it.toToken<PRODUCT>() }

        if (productTokens.isEmpty()) throw ApiException.badRequest("Must provide product tokens")

        sessionData.checkEmployeeOrUserOf(brandToken)
        if (!productOwnershipChecker.areProductsOwnedByBrand(brandToken, productTokens)) {
            throw ApiException.unauthorized()
        }

        val productCreationSource = productCreationSourceTracker.getSourceForCurrentUserWith(
            Product.CreatedWith.BRAND_PORTAL_MULTIPLE_PRODUCTS,
        )

        val errors = productLifecycleStateService.updateProductStatesByToken(
            productTokens,
            productState,
            productCreationSource,
        )

        return BulkUpdateProductLifecycleStateResponse(
            errors = errors.mapKeys { it.key.id },
            productsUpdated = request.productTokens.size - errors.size,
        )
    }
}
