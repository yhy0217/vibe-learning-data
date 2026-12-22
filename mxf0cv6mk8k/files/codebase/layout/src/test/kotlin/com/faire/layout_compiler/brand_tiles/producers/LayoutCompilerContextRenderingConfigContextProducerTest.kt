package com.faire.layout_compiler.brand_tiles.producers

import com.faire.category.CategoryTree
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.enrichment.products.producers.BrowseContext
import com.faire.enrichment.products.producers.InStockLeadTimeTextProvider
import com.faire.enrichment.products.producers.RenderingConfigContext
import com.faire.layout.brand_page.BrandPageInStockLeadTimeTextResolver
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.proto.data.Category
import com.faire.proto.data.GetBrandPageSDUIFilteredComponentsRequest
import com.faire.proto.data.ProductFirstCatNavRequest
import com.faire.proto.data.SearchBrandsCatNavRequest
import com.squareup.wire.Message
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val SHIP_DATE_KEY = "ship_date:2026-10-30"
private const val BRAND_CATEGORY = "brands_home_decor"
private const val PRODUCT_CATEGORY = "home_decor"
private const val FILTER_KEY = "maker_minimum:100"

@TagProductArea(ProductArea.BRAND_PAGE)
internal class LayoutCompilerContextRenderingConfigContextProducerTest {
    private val brandToken = Token.generate<BRAND>()
    private val inStockLeadTimeTextProvider = InStockLeadTimeTextProvider { mapOf() }
    private val brandPageInStockLeadTimeTextResolver = mockk<BrandPageInStockLeadTimeTextResolver> {
        every { resolve(listOf(SHIP_DATE_KEY), brandToken) } returns inStockLeadTimeTextProvider
        every { resolve(listOf(), brandToken) } returns null
    }
    private val producer = LayoutCompilerContextRenderingConfigContextProducer(brandPageInStockLeadTimeTextResolver)

    @Test
    fun `brand page feed carries the in-stock lead time text provider resolved from the request's filter keys`() {
        val result = producer.produces(brandPageContext(filterKeys = listOf(SHIP_DATE_KEY)))

        assertThat(result).isEqualTo(
            RenderingConfigContext(inStockLeadTimeTextProvider = inStockLeadTimeTextProvider),
        )
    }

    @Test
    fun `brand page feed has no rendering context when no in-stock lead time text applies`() {
        val result = producer.produces(brandPageContext(filterKeys = listOf()))

        assertThat(result).isNull()
    }

    @Test
    fun `brand category grid carries a browse context for the request's path and filter keys`() {
        val result = producer.produces(
            categoryGridContext(
                SearchBrandsCatNavRequest(navigationPathIdentifier = BRAND_CATEGORY, filterKeys = listOf(FILTER_KEY)),
            ),
        )

        assertThat(result).isEqualTo(
            RenderingConfigContext(
                browseContext = BrowseContext(
                    pathIdentifier = BRAND_CATEGORY,
                    filterKeys = listOf(FILTER_KEY),
                    isBrandFirstCategory = true,
                ),
            ),
        )
    }

    @Test
    fun `product category grid carries a browse context for the request's path and filter keys`() {
        val result = producer.produces(
            categoryGridContext(ProductFirstCatNavRequest(category = PRODUCT_CATEGORY, filterKeys = listOf(FILTER_KEY))),
        )

        assertThat(result).isEqualTo(
            RenderingConfigContext(
                browseContext = BrowseContext(
                    pathIdentifier = PRODUCT_CATEGORY,
                    filterKeys = listOf(FILTER_KEY),
                    isBrandFirstCategory = false,
                ),
            ),
        )
    }

    @Test
    fun `category grid has no rendering context without a navigation path`() {
        val result = producer.produces(categoryGridContext(SearchBrandsCatNavRequest(filterKeys = listOf(FILTER_KEY))))

        assertThat(result).isNull()
    }

    private fun categoryGridContext(request: Message<*, *>): LayoutCompilerContext {
        val tree = mockk<CategoryTree> {
            every { findCategoryByPathIdentifier(BRAND_CATEGORY, any()) } returns Category(isProductBased = false)
            every { findCategoryByPathIdentifier(PRODUCT_CATEGORY, any()) } returns Category(isProductBased = true)
        }
        return mockk<LayoutCompilerContext> {
            every { this@mockk.request } returns request
            every { navigationTree } returns tree
        }
    }

    private fun brandPageContext(filterKeys: List<String>): LayoutCompilerContext {
        return mockk<LayoutCompilerContext> {
            every { request } returns GetBrandPageSDUIFilteredComponentsRequest(filterKeys = filterKeys)
            every { identifier } returns brandToken.id
        }
    }
}
