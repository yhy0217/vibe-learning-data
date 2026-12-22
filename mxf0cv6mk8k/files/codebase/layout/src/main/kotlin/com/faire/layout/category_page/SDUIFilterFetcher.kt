package com.faire.layout.category_page

import com.faire.api.ApiException.Companion.badRequest
import com.faire.category.navigation.NavigationTreeService
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.tracing.trace
import com.faire.layout.LayoutApiV2ExecutionDurationMetric
import com.faire.localization.IntegerFormatter
import com.faire.proto.data.GetSDUIFiltersRequest
import com.faire.proto.data.GetSDUIFiltersResponse
import com.faire.search.BrandsCatNavClient
import com.faire.search.ProductsCatNavClient
import com.faire.search.client.utils.RequestPaginationData
import com.faire.search.filters.SupportedCatNavFilterKeyFactory
import io.opentracing.Tracer
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val MAX_RESULTS_COUNT_FOR_FORMATTED_STRING = 5000L

/**
 * Builds the SDUI CatNav filter bar for the category page.
 */
@Singleton
internal class SDUIFilterFetcher @Inject internal constructor(
    private val catNavClient: ProductsCatNavClient,
    private val brandsCatNavClient: BrandsCatNavClient,
    private val integerFormatter: IntegerFormatter,
    private val supportedCatNavFilterKeyFactory: SupportedCatNavFilterKeyFactory,
    private val tracer: Tracer,
    private val navigationTreeService: NavigationTreeService,
) {
    /**
     * Retrieves the SDUI filters for a given retailer and request.
     *
     * This method processes the filter keys provided in the request and fetches the corresponding
     * filter sections and total product count from ProductsCatNavClient or BrandsCatNavClient
     * (depending on whether the category is brand-based).
     *
     * For brand-based categories, raw string filter keys are passed directly to BrandsCatNavClient
     * to match the behavior of v2/search/brands. For product-based categories, filter keys are
     * validated and converted to SupportedCatNavFilterKey objects.
     *
     * @param retailerToken The token representing the retailer making the request.
     * @param request The request containing the page identifier and filter keys.
     * @return A [GetSDUIFiltersResponse] containing the filter sections, total results count,
     *         and a formatted total results count.
     * @throws ApiException If any of the filter keys are invalid (for product-based categories only).
     */
    fun getSDUIFilters(
        retailerToken: Token<RETAILER>,
        request: GetSDUIFiltersRequest,
    ): GetSDUIFiltersResponse {
        // Only serve category page and hub page for now.
        val navigationPath = request.pageIdentifier?.categoryPage?.navigationPath
        if (navigationPath.isNullOrBlank()) return GetSDUIFiltersResponse()

        val navigationTree = navigationTreeService.getTree()
        val category = navigationTree.findCategoryByPathIdentifier(navigationPath)
        // Clients send either a navigationPath ("Insider") or a pathIdentifier ("insider_free_shipping"); the
        // resolved category carries the canonical pathIdentifier to match against CategoryPathIdentifiers.
        val canonicalPathIdentifier = category?.pathIdentifier ?: navigationPath
        val isBrandBased = category?.isProductBased != true

        return when {
            category == null -> GetSDUIFiltersResponse(
                filterSections = listOf(),
                totalResultsCount = null,
                formattedTotalResultsCount = null,
            )
            isBrandBased -> {
                // For brand-based categories, pass raw string filter keys directly to BrandsCatNavClient
                // This matches the behavior of v2/search/brands and supports all brand filters
                val brandsCatNavFilterSectionsResponse = trackExecutionTime(
                    apiName = "getSDUIFilters",
                    taskName = "getBrandsCatNavFilterSections",
                ) {
                    brandsCatNavClient.getBrandsCatNavFilterSections(
                        categoryPathIdentifier = navigationPath,
                        retailerToken = retailerToken,
                        paginationData = RequestPaginationData(pageNumber = 1L, pageSize = 1L),
                        filterKeys = request.filterKeys,
                    )
                }

                GetSDUIFiltersResponse(
                    filterSections = brandsCatNavFilterSectionsResponse.filterSections,
                    totalResultsCount = null,
                    formattedTotalResultsCount = null,
                )
            }

            else -> {
                // For product-based categories, validate and convert filter keys to SupportedCatNavFilterKey
                val sanitizedFilters = try {
                    request.filterKeys.map { supportedCatNavFilterKeyFactory.getSupportedCatNavFilterKey(it) }
                } catch (e: IllegalArgumentException) {
                    throw badRequest(e.message)
                }

                val productsCatNavFilterSectionsResponse = trackExecutionTime(
                    apiName = "getSDUIFilters",
                    taskName = "getProductsCatNavFilterSections",
                ) {
                    catNavClient.getProductsCatNavFilterSections(
                        categoryPathIdentifier = canonicalPathIdentifier,
                        retailerToken = retailerToken,
                        paginationData = RequestPaginationData(pageNumber = 1L, pageSize = 1L),
                        filterKeys = sanitizedFilters,
                    )
                }

                val resultCount = productsCatNavFilterSectionsResponse.totalProductsCount

                GetSDUIFiltersResponse(
                    filterSections = productsCatNavFilterSectionsResponse.filterSections,
                    totalResultsCount = productsCatNavFilterSectionsResponse.totalProductsCount,
                    formattedTotalResultsCount = if (resultCount == null) {
                        null
                    } else if (resultCount <= MAX_RESULTS_COUNT_FOR_FORMATTED_STRING) {
                        integerFormatter.format(resultCount)
                    } else {
                        "${integerFormatter.format(MAX_RESULTS_COUNT_FOR_FORMATTED_STRING)}+"
                    },
                )
            }
        }
    }

    // TODO: For latency investigation only, will remove later.
    private fun <T> trackExecutionTime(taskName: String, apiName: String, block: () -> T): T {
        return LayoutApiV2ExecutionDurationMetric.trackExecutionTime(
            labels = listOf(
                LayoutApiV2ExecutionDurationMetric.Labels.TASK_NAME withValue taskName,
                LayoutApiV2ExecutionDurationMetric.Labels.API_NAME withValue apiName,
            ),
        ) {
            tracer.trace("LayoutApiV2.$taskName") {
                block()
            }
        }
    }
}
