package com.faire.shop_integration.faire

import com.faire.catalogs.client.CatalogsServiceClient
import com.faire.catalogs.proto.InternalCreateProductRequest
import com.faire.catalogs.proto.InternalGetProductsForBrandRequest
import com.faire.catalogs.proto.toInternalGetProductsForBrandSortBy
import com.faire.core.protos.toDateTimeFromIso8601OrThrow
import com.faire.retailers.internal_service.CreateInternalProductRequest
import com.faire.retailers.internal_service.CreateInternalProductResponse
import com.faire.retailers.internal_service.GetInternalProductsForBrandResponse
import com.faire.retailers.internal_service.GetInternalProductsSortBy

/**
 * Extension function for CatalogsServiceClient that matches the signature of
 * BrandFaireInternalClient.getProductsForBrandWithCursor for easier migration.
 *
 * This allows callers to use the same parameter names and types as the existing interface,
 * making it easier to inline this call directly when the migration is complete.
 */
internal fun CatalogsServiceClient.getProductsForBrandWithCursor(
    brandToken: String,
    cursorString: String? = null,
    limit: Int? = null,
    sortBy: GetInternalProductsSortBy? = null,
    updatedAtMin: String? = null,
    productTokens: Set<String> = setOf(),
    includeDeleted: Boolean? = null,
): GetInternalProductsForBrandResponse {
    val response = this.internalGetProductsForBrand(
        InternalGetProductsForBrandRequest(
            brandToken = brandToken,
            cursor = cursorString,
            limit = limit,
            sortBy = sortBy?.toInternalGetProductsForBrandSortBy(),
            updatedAtMin = updatedAtMin?.toDateTimeFromIso8601OrThrow()?.millis,
            productTokens = productTokens.toList(),
            includeDeleted = includeDeleted,
        ),
    )

    return GetInternalProductsForBrandResponse(
        products = response.products,
        nextPageCursor = response.nextPageCursor,
    )
}

/**
 * Extension function for CatalogsServiceClient that matches the signature of
 * BrandFaireInternalClient.createProduct for easier migration.
 *
 * This allows callers to use the same parameter names and types as the existing interface,
 * making it easier to inline this call directly when the migration is complete.
 */
internal fun CatalogsServiceClient.createProduct(
    createInternalProductRequest: CreateInternalProductRequest,
): CreateInternalProductResponse {
    val request = InternalCreateProductRequest(
        brandToken = createInternalProductRequest.brandToken,
        product = createInternalProductRequest.product,
    )

    val response = this.internalCreateProduct(request)

    return CreateInternalProductResponse(
        product = response.product,
    )
}
