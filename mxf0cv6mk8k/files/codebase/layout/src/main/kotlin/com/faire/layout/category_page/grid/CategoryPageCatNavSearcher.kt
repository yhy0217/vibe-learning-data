package com.faire.layout.category_page.grid

import com.faire.category.CategoryTree
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.events.DataFetchIdentifiers
import com.faire.layout.category_page.CatNavSearchMemoizer
import com.faire.layout.category_page.CategoryPageGridHelper
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.search.BrandsCatNavClient
import com.faire.search.ProductsCatNavClient
import com.faire.search.client.utils.RequestPaginationData
import com.faire.search.filters.SupportedCatNavFilterKeyFactory
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class CategoryPageCatNavSearcher @Inject constructor(
    private val catNavSearchMemoizer: CatNavSearchMemoizer,
    private val supportedCatNavFilterKeyFactory: SupportedCatNavFilterKeyFactory,
    private val categoryPageGridHelper: CategoryPageGridHelper,
) {
    fun resolveInput(
        categoryPathIdentifier: String,
        filterKeys: List<String>,
        pageNumber: Long?,
        returnDebugInfo: Boolean,
        navigationTree: CategoryTree,
    ): CategoryPageCatNavSearchInput? {
        val retailerToken = categoryPageGridHelper.getRetailerToken() ?: return null

        return CategoryPageCatNavSearchInput(
            categoryPathIdentifier = categoryPathIdentifier,
            retailerToken = retailerToken,
            filterKeys = filterKeys,
            pageNumber = pageNumber ?: 1L,
            returnDebugInfo = returnDebugInfo,
            isBrandBased = navigationTree.findCategoryByPathIdentifier(categoryPathIdentifier)?.isProductBased != true,
        )
    }

    fun searchProducts(
        searchInput: CategoryPageCatNavSearchInput,
        pageSize: Long,
        requestId: String?,
    ): ProductsCatNavClient.ProductsCatNavResponse {
        return catNavSearchMemoizer.searchProducts(
            categoryPathIdentifier = searchInput.categoryPathIdentifier,
            retailerToken = searchInput.retailerToken,
            paginationData = RequestPaginationData(pageNumber = searchInput.pageNumber, pageSize = pageSize),
            filterKeys = searchInput.filterKeys.map { supportedCatNavFilterKeyFactory.getSupportedCatNavFilterKey(it) },
            includeAdResults = true,
            returnRetrievalAndRankingDebugInfo = searchInput.returnDebugInfo,
            returnSettingsToAssignOnGridView = true,
            productContainerDefinition = ProductContainerDefinition(
                productSurfaceContainer = ProductSurfaceContainer.CATEGORY_PRODUCT_RESULTS_PRODUCTS,
                productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
            ),
            dataFetchIdentifiers = dataFetchIdentifiers(requestId),
        )
    }

    fun searchBrands(
        searchInput: CategoryPageCatNavSearchInput,
        pageSize: Long,
        requestId: String?,
    ): BrandsCatNavClient.BrandsCatNavResponse {
        return catNavSearchMemoizer.searchBrands(
            categoryPathIdentifier = searchInput.categoryPathIdentifier,
            retailerToken = searchInput.retailerToken,
            paginationData = RequestPaginationData(pageNumber = searchInput.pageNumber, pageSize = pageSize),
            filterKeys = searchInput.filterKeys,
            dataFetchIdentifiers = dataFetchIdentifiers(requestId),
        )
    }

    private fun dataFetchIdentifiers(requestId: String?): DataFetchIdentifiers =
        DataFetchIdentifiers.fromUpstreamRequest(proto = null, legacyRequestId = requestId)
}
