package com.faire.catalogs.products.endpoint

import com.faire.api.requireRequest
import com.faire.api.requireRequestNotNull
import com.faire.catalogs.products.service.InternalGeneralProductLoaderService
import com.faire.catalogs.proto.ListProductsRequest
import com.faire.catalogs.proto.ListProductsResponse
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapNotNullToSet
import com.faire.common.toToken
import com.faire.common.toTokenOrNull
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Implementation for the ListProductsAction API such that it can be shared between BE and catalogs. After the catalogs
 * migration completes, this class will be collapsed into the API layer implementation.
 */
@TagProductArea(ProductArea.PRODUCTS_API)
@Singleton
internal class ListProductsActionApiHelper @Inject constructor(
    private val catalogsProductLoader: InternalGeneralProductLoaderService,
) {

    fun listProducts(
        request: ListProductsRequest,
    ): ListProductsResponse {
        // If there's a pageToken, then this means it's a "next page" request, and all of the necessary query parameters
        // are embedded in the token. The remaining parameters can be ignored according to the API documentation.
        val queryParams = if (request.pageToken != null) {
            catalogsProductLoader.decodeQueryParamsFromPageToken(request.pageToken!!)
        } else {
            validateQueryParams(request) ?: return ListProductsResponse(products = listOf())
        }

        // This technically is not necessary since the pageToken is the source of truth if it's provided,
        // but we add this as a defensive measure to avoid surprises in client code.
        requireRequest(
            request.brandToken == null || queryParams.brandToken == request.brandToken!!.toToken<BRAND>(),
        ) {
            "brandToken in request does not match brandToken in query parameters"
        }

        // fetch from a loader
        val productsAndNextPageToken = catalogsProductLoader.listProducts(queryParams)

        return ListProductsResponse(
            products = productsAndNextPageToken.first,
            nextPageToken = productsAndNextPageToken.second,
        )
    }

    private fun validateQueryParams(request: ListProductsRequest):
        InternalGeneralProductLoaderService.ValidatedQueryParameters? {
        val brandToken = requireRequestNotNull(request.brandToken?.toToken<BRAND>()) {
            "no brand token was specified"
        }
        val productTokens = request.productTokens.mapNotNullToSet { it.toTokenOrNull<PRODUCT>() }
        val hasOnlyInvalidProductTokens = request.productTokens.isNotEmpty() && productTokens.isEmpty()
        if (hasOnlyInvalidProductTokens) return null

        return InternalGeneralProductLoaderService.ValidatedQueryParameters.fromRequest(
            brandToken = brandToken,
            pageSize = request.pageSize,
            productTokens = productTokens,
        )
    }
}
