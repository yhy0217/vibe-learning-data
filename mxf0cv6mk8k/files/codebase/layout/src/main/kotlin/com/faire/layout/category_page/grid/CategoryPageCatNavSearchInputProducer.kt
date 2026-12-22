package com.faire.layout.category_page.grid

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.typedRequest
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.ProductFirstCatNavRequest
import com.faire.proto.data.SearchBrandsCatNavRequest
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class CategoryPageCatNavSearchInputProducer @Inject constructor(
    private val catNavSearcher: CategoryPageCatNavSearcher,
) : Producer {
    @Produces
    fun produces(context: LayoutCompilerContext): CategoryPageCatNavSearchInput? {
        val productRequest = context.typedRequest<ProductFirstCatNavRequest>()
        if (productRequest != null) {
            return catNavSearcher.resolveInput(
                categoryPathIdentifier = productRequest.category ?: return null,
                filterKeys = productRequest.filterKeys,
                pageNumber = productRequest.paginationData?.pageNumber,
                returnDebugInfo = productRequest.returnRetrievalAndRankingDebugInfo ?: false,
                navigationTree = context.navigationTree,
            )
        }
        val brandRequest = context.typedRequest<SearchBrandsCatNavRequest>() ?: return null
        return catNavSearcher.resolveInput(
            categoryPathIdentifier = brandRequest.navigationPathIdentifier ?: return null,
            filterKeys = brandRequest.filterKeys,
            pageNumber = brandRequest.paginationData?.pageNumber,
            returnDebugInfo = false,
            navigationTree = context.navigationTree,
        )
    }
}
