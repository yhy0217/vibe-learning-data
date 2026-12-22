package com.faire.catalogs.products.internal.service

import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.requireRequest
import com.faire.catalogs.products.internal.service.ShopIntegrationProductsService.ValidatedQueryParameters.FirstPageQueryParameters
import com.faire.catalogs.products.internal.service.ShopIntegrationProductsService.ValidatedQueryParameters.NextPageQueryParameters
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.protos.toDateTimeFromIso8601OrThrow
import com.faire.retailers.internal_service.GetInternalProductsForBrandResponse
import com.faire.retailers.internal_service.GetInternalProductsSortBy
import datadog.trace.api.Trace
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val MIN_PAGE_SIZE = 10
private const val DEFAULT_PAGE_SIZE = 50
private const val MAX_PAGE_SIZE = 250
private const val MAX_PRODUCT_TOKENS = 100

/**
 * Provides an API-layer helper for
 * implementing the [com.faire.catalogs.products.shop_integration.endpoint.ShopIntegrationInternalGetProductsForBrandAction].
 */
@Singleton
internal class ShopIntegrationGetProductsForBrandHelper @Inject constructor(
    private val shopIntegrationProductsService: ShopIntegrationProductsService,
    private val cursorSerialization: BrandProductStablePagination.CursorSerialization,
) {
    @Trace
    fun getProducts(
        brandToken: String,
        limit: Int?,
        cursor: String?,
        sortBy: GetInternalProductsSortBy?,
        updatedAtMin: String?,
        sku: String?,
        productTokens: Set<String>,
        includeDeleted: Boolean?,
    ): GetInternalProductsForBrandResponse {
        val validatedQueryParameters = validateQueryParameters(
            cursor = cursor,
            requestedLimit = limit,
            updatedAtMin = updatedAtMin,
            requestedSortBy = sortBy,
            sku = sku,
            productTokens = productTokens,
            includeDeleted = includeDeleted,
        )

        val brandProductsWithCursor = shopIntegrationProductsService.getBrandProductsWithCursor(
            brandToken = brandToken,
            queryParameters = validatedQueryParameters,
        )

        return GetInternalProductsForBrandResponse(
            products = brandProductsWithCursor.products,
            nextPageCursor = brandProductsWithCursor.cursor?.let { cursorSerialization.serialize(it) },
        )
    }

    private fun validateQueryParameters(
        cursor: String?,
        requestedLimit: Int?,
        updatedAtMin: String?,
        requestedSortBy: GetInternalProductsSortBy?,
        sku: String?,
        productTokens: Set<String>,
        includeDeleted: Boolean?,
    ): ShopIntegrationProductsService.ValidatedQueryParameters {
        return if (cursor == null) {
            if (requestedLimit !in MIN_PAGE_SIZE..MAX_PAGE_SIZE) {
                throw badRequest(
                    message = "Limit must be within [$MIN_PAGE_SIZE, $MAX_PAGE_SIZE]",
                    fieldName = "limit",
                )
            }

            val sortBy = requestedSortBy ?: GetInternalProductsSortBy.UPDATED_AT

            require(sortBy == GetInternalProductsSortBy.UPDATED_AT)
            requireRequest(productTokens.size < MAX_PRODUCT_TOKENS) {
                "Cannot specify more than $MAX_PRODUCT_TOKENS productTokens"
            }

            FirstPageQueryParameters(
                limit = requestedLimit ?: DEFAULT_PAGE_SIZE,
                updatedAtMin = updatedAtMin?.toDateTimeFromIso8601OrThrow(fieldName = "updated_at_min"),
                sortBy = sortBy,
                sku = sku,
                productTokens = productTokens.mapToSet { it.toToken() },
                includeDeleted = includeDeleted ?: false,
            )
        } else {
            requireRequest(requestedLimit == null) { "limit must not be provided if cursor is provided" }
            requireRequest(updatedAtMin == null) { "updated_at_min must not be provided if cursor is provided" }
            requireRequest(requestedSortBy == null) { "sort_by must not be provided if cursor is provided" }
            requireRequest(sku == null) { "sku must not be provided if cursor is provided" }
            requireRequest(productTokens.isEmpty()) { "product_tokens must not be provided if cursor is provided" }
            requireRequest(includeDeleted == null) { "include_deleted must not be provided if cursor is provided" }

            NextPageQueryParameters(
                cursor = cursorSerialization.deserialize(cursor),
            )
        }
    }
}
