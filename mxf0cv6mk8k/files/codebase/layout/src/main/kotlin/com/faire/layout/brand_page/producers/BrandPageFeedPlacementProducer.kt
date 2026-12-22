package com.faire.layout.brand_page.producers

import com.faire.layout.brand_page.BrandPageCarouselGate
import com.faire.layout.brand_page.BrandPageFeedPlacement
import com.faire.layout.brand_page.BrandPageFeedRecommenderSource
import com.faire.layout.brand_page.producers.qualifiers.FilterKeys
import com.faire.layout.brand_page.producers.qualifiers.PageSize
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.search.SearchBrandProductsClient
import com.faire.search.filters.SearchFilterKeys.CATEGORY_KEY_PREFIX
import com.faire.search.filters.SearchFilterKeys.PREORDER_TAB_KEY
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val TAB_SCOPE_SEPARATOR = "|"
private val TAB_KEYS_WITHOUT_CAROUSELS = listOf(PREORDER_TAB_KEY)

@Singleton
internal class BrandPageFeedPlacementProducer @Inject constructor() : Producer {
    @Produces
    fun produces(
        context: LayoutCompilerContext,
        searchResponse: SearchBrandProductsClient.SearchBrandProductResponse,
        @PageSize pageSize: Long,
        @FilterKeys filterKeys: List<String>,
    ): BrandPageCarouselGate {
        val catalogTotal = searchResponse.paginationData.totalResults
        val pageNumber = context.pageNumber ?: 1
        val slotCount = if (opensTabWithoutCarousels(filterKeys)) 0 else BrandPageFeedRecommenderSource.carouselSlots.size
        return BrandPageCarouselGate.FeedPlan(
            BrandPageFeedPlacement.plan(
                catalogTotal = catalogTotal,
                pageNumber = pageNumber,
                pageSize = pageSize.toInt(),
                slotCount = slotCount,
            ),
        )
    }

    private fun opensTabWithoutCarousels(filterKeys: List<String>): Boolean {
        val categoryKey = filterKeys.firstOrNull { it.startsWith(CATEGORY_KEY_PREFIX) } ?: return false
        return TAB_KEYS_WITHOUT_CAROUSELS.any { tabKey ->
            categoryKey.equals(tabKey, ignoreCase = true) ||
                categoryKey.startsWith("$tabKey$TAB_SCOPE_SEPARATOR", ignoreCase = true)
        }
    }
}
