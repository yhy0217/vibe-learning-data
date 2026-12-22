package com.faire.layout.category_page.grid

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.category_page.grid.qualifiers.CategoryPageGridPageSize
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.search.BrandsCatNavClient
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class CategoryPageBrandsCatNavSearchProducer @Inject constructor(
    private val catNavSearcher: CategoryPageCatNavSearcher,
) : Producer {
    @Produces
    fun produces(
        context: LayoutCompilerContext,
        searchInput: CategoryPageCatNavSearchInput?,
        @CategoryPageGridPageSize pageSize: Long,
    ): BrandsCatNavClient.BrandsCatNavResponse? {
        if (searchInput == null || !searchInput.isBrandBased) return null

        return catNavSearcher.searchBrands(
            searchInput = searchInput,
            pageSize = pageSize,
            requestId = context.requestId,
        )
    }
}
