package com.faire.layout.category_page.grid

import com.faire.category.navigation.NavigationTreeService
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.inject.ActionScoper
import com.faire.core.inject.seedMapEntry
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionDataProvider
import com.faire.enrichment.products.annotations.ColorFilterKeys
import com.faire.events.ImpressionsRecorder
import com.faire.layout.category_page.CategoryPageGridRequestNormalizer
import com.faire.layout.server_driven_ui_page_composers.CatNavImpressionRequestBuilder
import com.faire.layout_compiler.LayoutActionScopedLayoutCompilerContextProvider
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.proto.data.GetSDUIFilteredComponentsRequest
import com.faire.proto.data.GetSDUIFilteredComponentsResponse
import com.faire.search.filters.SearchFilterKeys
import com.squareup.wire.Message
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.util.Optional

@Singleton
@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class CategoryPageGridLayoutFetcher @Inject constructor(
    private val productGridCompiler: CatNavProductGridLayoutCompiler,
    private val brandGridCompiler: CatNavBrandGridLayoutCompiler,
    private val gridRequestNormalizer: CategoryPageGridRequestNormalizer,
    private val catNavSearcher: CategoryPageCatNavSearcher,
    private val navigationTreeService: NavigationTreeService,
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
    private val sessionDataProvider: SessionDataProvider,
    private val actionScoper: ActionScoper,
    private val compilerContextProvider: LayoutActionScopedLayoutCompilerContextProvider,
) {
    fun getFilteredComponents(request: GetSDUIFilteredComponentsRequest): GetSDUIFilteredComponentsResponse {
        val navigationTree = navigationTreeService.getTree()
        val normalizedRequest = gridRequestNormalizer.normalize(request = request, navigationTree = navigationTree)
            ?: return GetSDUIFilteredComponentsResponse()
        val categoryPathIdentifier = normalizedRequest.pathIdentifier ?: return GetSDUIFilteredComponentsResponse()
        val searchInput = catNavSearcher.resolveInput(
            categoryPathIdentifier = categoryPathIdentifier,
            filterKeys = normalizedRequest.filterKeys,
            pageNumber = request.paginationData?.pageNumber,
            returnDebugInfo = normalizedRequest.returnRetrievalAndRankingDebugInfo ?: false,
            navigationTree = navigationTree,
        ) ?: return GetSDUIFilteredComponentsResponse()
        val requestInformation = actionScopedRequestInformation.getIfInScope()
        val compiler = if (searchInput.isBrandBased) brandGridCompiler else productGridCompiler
        val pageSize = compiler.getPageSize(
            categoryPathIdentifier = categoryPathIdentifier,
            isMobileApp = requestInformation?.isMobileApp == true,
            sessionData = sessionDataProvider.get(),
        )
        val generatedRequestId = ImpressionsRecorder.generateRequestId()
        val (searchPagination, searchRequestId, cachedRequestId) = if (searchInput.isBrandBased) {
            catNavSearcher.searchBrands(searchInput, pageSize.toLong(), generatedRequestId)
                .let { Triple(it.paginationData, it.requestId, null) }
        } else {
            catNavSearcher.searchProducts(searchInput, pageSize.toLong(), generatedRequestId)
                .let { Triple(it.paginationData, it.requestId, it.cachedRequestId) }
        }
        val requestId = searchRequestId ?: generatedRequestId
        val compilerContext = compilerContextProvider.get().setCatalogPagination(
            pageNumber = searchPagination.pageNumber,
            pageSize = searchPagination.pageSize,
            totalResults = searchPagination.totalResults,
            pageCount = searchPagination.pageCount,
            cachedRequestId = cachedRequestId,
        )
        val colorFilterKeys = normalizedRequest.filterKeys
            .filter { it.startsWith(SearchFilterKeys.COLOR_ATTRIBUTE_FILTER_KEY_PREFIX) }

        fun <REQUEST : Message<REQUEST, *>> compile(
            gridCompiler: CategoryPageGridLayoutCompiler<REQUEST>,
            compileRequest: REQUEST,
        ): GetSDUIFilteredComponentsResponse = gridCompiler.getSDUIFilteredComponents(
            identifier = categoryPathIdentifier,
            request = compileRequest,
            pageNumber = searchInput.pageNumber.toInt(),
            pageSize = pageSize,
            totalResults = searchPagination.totalResults.toInt(),
            requestId = requestId,
        )

        val response = actionScoper.executeWithOverridingData(
            mapOf(
                seedMapEntry(Optional.of(ColorFilterKeys(colorFilterKeys))),
                seedMapEntry<LayoutCompilerContext>(compilerContext),
            ),
        ) {
            if (searchInput.isBrandBased) {
                compile(
                    gridCompiler = brandGridCompiler,
                    compileRequest = CatNavImpressionRequestBuilder.buildBrandRequest(
                        navigationPath = categoryPathIdentifier,
                        requestPaginationData = request.paginationData,
                        filterKeys = searchInput.filterKeys,
                        retailerToken = searchInput.retailerToken.id,
                    ),
                )
            } else {
                compile(
                    gridCompiler = productGridCompiler,
                    compileRequest = CatNavImpressionRequestBuilder.buildProductRequest(
                        navigationPath = categoryPathIdentifier,
                        requestPaginationData = request.paginationData,
                        filterKeys = searchInput.filterKeys,
                        returnRetrievalAndRankingDebugInfo = searchInput.returnDebugInfo,
                        requestInformation = requestInformation,
                    ),
                )
            }
        }
        return response.copy(paginationData = searchPagination.toPaginationData())
    }
}
