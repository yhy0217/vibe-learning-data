package com.faire.layout.brand_page.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.brand_page.BrandPageCarouselGate
import com.faire.layout.brand_page.BrandPageFeedPagePlan
import com.faire.layout.brand_page.BrandPageFeedRecommenderSource
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.search.SearchBrandProductsClient
import com.faire.search.client.utils.ResponsePaginationData
import com.faire.test.Requirement
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

private const val CATALOG_TOTAL = 30L
private const val PAGE_SIZE = 60L

@TagProductArea(ProductArea.BRAND_PAGE)
internal class BrandPageFeedPlacementProducerTest {
    private val producer = BrandPageFeedPlacementProducer()

    @ParameterizedTest
    @ValueSource(strings = ["category:All Products", "category:women|apparel_2", "category:preorder:fall_2026"])
    @Requirement("BPIS-7")
    fun `plans every carousel slot outside the Preorder tab`(categoryKey: String) {
        val plan = plan(filterKeys = listOf(categoryKey))

        assertThat(slotsOnFirstPage(plan)).isEqualTo(BrandPageFeedRecommenderSource.carouselSlots.indices.toList())
    }

    @ParameterizedTest
    @ValueSource(
        strings = ["category:Preorder", "category:Preorder|jewelry|necklaces", "category:preorder|women|apparel_2"],
    )
    @Requirement("BPIS-35")
    fun `plans no carousel slots on the Preorder tab`(categoryKey: String) {
        val plan = plan(filterKeys = listOf(categoryKey, "sorting:newest"))

        assertThat(slotsOnFirstPage(plan)).isEmpty()
        assertThat(plan.tileCount(group = 0).mobileAndAbove).isEqualTo(CATALOG_TOTAL.toInt())
    }

    private fun plan(filterKeys: List<String>): BrandPageFeedPagePlan {
        val context = mockk<LayoutCompilerContext> {
            every { pageNumber } returns 1
        }
        val gate = producer.produces(
            context = context,
            searchResponse = SearchBrandProductsClient.SearchBrandProductResponse(
                productTokens = listOf(),
                paginationData = ResponsePaginationData(
                    pageNumber = 1,
                    pageSize = PAGE_SIZE,
                    pageCount = 1,
                    totalResults = CATALOG_TOTAL,
                ),
                requestId = "req-id",
                cachedRequestId = null,
            ),
            pageSize = PAGE_SIZE,
            filterKeys = filterKeys,
        )
        return (gate as BrandPageCarouselGate.FeedPlan).plan
    }

    private fun slotsOnFirstPage(plan: BrandPageFeedPagePlan): List<Int> {
        return BrandPageFeedRecommenderSource.carouselSlots.indices.filter {
            plan.appearsOnPage(pageNumber = 1, slot = it)
        }
    }
}
