package com.faire.catalogs.inventory.products.endpoint

import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.ApiException.Companion.unauthorized
import com.faire.catalogs.inventory.api.ProductOptionInventoryQueryableFetcher
import com.faire.catalogs.inventory.metrics.GetOptionInventoriesRequestMetric
import com.faire.common.trimToNull
import com.faire.core.session.SessionDataProvider
import com.faire.proto.data.GetOptionInventoriesRequest
import com.faire.proto.data.GetOptionInventoriesRequest.FilterBy
import com.faire.proto.data.GetOptionInventoriesRequest.State.LOW_ACTIVITY_PRODUCTS
import com.faire.proto.data.GetOptionInventoriesResponse
import com.faire.proto.data.PaginationData
import com.faire.proto.data.RequestFilters.BooleanFilter
import com.faire.proto.data.RequestPaginationData
import com.faire.proto.data.SortOrder
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val DEFAULT_OPTION_INVENTORY_PAGE_SIZE = 50L

/**
 * Helper for sharing catalogs getOptionInventories code during migration
 */
@Singleton
internal class GetOptionInventoriesApiHelper @Inject constructor(
    private val sessionDataProvider: SessionDataProvider,
    private val productOptionInventoryQueryableFetcher: ProductOptionInventoryQueryableFetcher,
) {

    fun getOptionInventories(
        request: GetOptionInventoriesRequest,
    ): GetOptionInventoriesResponse {
        val userSession = sessionDataProvider.getOrThrow()
        val brandToken = userSession.brandToken
            ?: userSession.editingAsBrandToken
            ?: throw unauthorized()

        val pageNumber = request.paginationData?.pageNumber ?: 1
        val pageSize = request.paginationData?.pageSize ?: DEFAULT_OPTION_INVENTORY_PAGE_SIZE
        val sortBy = request.sortBy ?: GetOptionInventoriesRequest.SortBy.NAME
        val sortOrder = request.sortOrder ?: SortOrder.ASC
        val filterBy = request.filterBy ?: FilterBy.FILTER_BY_UNKNOWN
        val dormantProductsFilter = request.lowActivityProductsFilter ?: BooleanFilter.ALL
        val state = request.state
        if (state == LOW_ACTIVITY_PRODUCTS) {
            throw badRequest(
                message = "$LOW_ACTIVITY_PRODUCTS is a totalResultsByState count key, not a filterable state",
                fieldName = "state",
            )
        }
        val effectiveLifecycleState = request.effectiveLifecycleState
        val optionInventoryStates = if (request.optionLifecycleStates.isNotEmpty()) {
            request.optionLifecycleStates.toSet()
        } else {
            null
        }

        /*
        The query string will be used to search by product name, product option name, & product option SKU.
        The max column width of those three is product name at 255.
        So we can avoid a massive SQL query by only taking the first 255 characters.
        */
        val query = request.query?.trimToNull()?.take(255)

        GetOptionInventoriesRequestMetric.record(request, query)

        val productOptionsResult = productOptionInventoryQueryableFetcher.getProductOptions(
            brandToken = brandToken,
            pageNumber = pageNumber,
            pageSize = pageSize,
            sortBy = sortBy,
            sortOrder = sortOrder,
            state = state,
            filterBy = filterBy,
            query = query,
            optionLifecycleStates = optionInventoryStates,
            effectiveLifecycleState = effectiveLifecycleState,
            dormantProductsFilter = dormantProductsFilter,
        )

        val pageCount = (productOptionsResult.totalResults + pageSize - 1) / pageSize

        val nextRequest = if (pageNumber < pageCount) {
            GetOptionInventoriesRequest(
                paginationData = RequestPaginationData(pageNumber + 1, pageSize),
                sortBy = sortBy,
                sortOrder = sortOrder,
                state = state,
                query = request.query,
                filterBy = filterBy,
                optionLifecycleStates = request.optionLifecycleStates,
                effectiveLifecycleState = effectiveLifecycleState,
                lowActivityProductsFilter = dormantProductsFilter,
            )
        } else {
            null
        }

        return GetOptionInventoriesResponse(
            paginationData = PaginationData(
                pageNumber = pageNumber,
                pageSize = pageSize,
                pageCount = pageCount,
                totalResults = productOptionsResult.totalResults,
            ),
            nextRequest = nextRequest,
            options = productOptionsResult.inventoryOptions,
            totalResultsByState = productOptionsResult.totalResultsByAvailability,
            totalResults = productOptionsResult.totalResultsByAvailabilitySum,
            inventoryLocations = productOptionsResult.inventoryLocations,
        )
    }
}
