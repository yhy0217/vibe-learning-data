package com.faire.layout.category_page.grid

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.category_page.grid.qualifiers.CategoryPageGridPageSize
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.search.ProductsCatNavClient
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class CategoryPageProductsCatNavSearchProducer @Inject constructor(
    private val catNavSearcher: CategoryPageCatNavSearcher,
) : Producer {
    @Produces
    fun produces(
        context: LayoutCompilerContext,
        searchInput: CategoryPageCatNavSearchInput?,
        @CategoryPageGridPageSize pageSize: Long,
    ): ProductsCatNavClient.ProductsCatNavResponse? {
        if (searchInput == null || searchInput.isBrandBased) return null

        val response = catNavSearcher.searchProducts(
            searchInput = searchInput,
            pageSize = pageSize,
            requestId = context.requestId,
        )
        context.addRetrievalDebugInfoQueries(
            response.retrievalAndRankingDebugInfo?.retrievalDebugInfo?.queries ?: listOf(),
        )
        return response
    }
}
