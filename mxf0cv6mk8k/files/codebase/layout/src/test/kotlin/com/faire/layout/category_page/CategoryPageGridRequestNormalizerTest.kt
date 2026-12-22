package com.faire.layout.category_page

import com.faire.api.isBadRequest
import com.faire.category.CategoryTree
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.CategoryPageLayoutRequestNormalizer
import com.faire.proto.data.Category
import com.faire.proto.data.CategoryPageLayoutRequest
import com.faire.proto.data.GetSDUIFilteredComponentsRequest
import com.faire.proto.data.PageIdentifier
import com.faire.search.filters.SupportedCatNavFilterKeyFactory
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val NAVIGATION_PATH = "Home Decor"
private const val CANONICAL_PATH_IDENTIFIER = "home_decor"
private const val FILTER_KEY = "maker_minimum:100"
private const val UNSUPPORTED_FILTER_KEY = "unsupported:1"

@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class CategoryPageGridRequestNormalizerTest {
    private val navigationTree = mockk<CategoryTree>()
    private val supportedCatNavFilterKeyFactory = mockk<SupportedCatNavFilterKeyFactory>()
    private val categoryPageLayoutRequestNormalizer = mockk<CategoryPageLayoutRequestNormalizer>()
    private val normalizer = CategoryPageGridRequestNormalizer(
        supportedCatNavFilterKeyFactory = supportedCatNavFilterKeyFactory,
        categoryPageLayoutRequestNormalizer = categoryPageLayoutRequestNormalizer,
    )

    @BeforeEach
    fun setUp() {
        every { supportedCatNavFilterKeyFactory.getSupportedCatNavFilterKey(FILTER_KEY) } returns mockk()
        every {
            supportedCatNavFilterKeyFactory.getSupportedCatNavFilterKey(UNSUPPORTED_FILTER_KEY)
        } throws IllegalArgumentException("unsupported filter key")
        every { categoryPageLayoutRequestNormalizer.normalize(any(), any()) } answers {
            firstArg<CategoryPageLayoutRequest>().copy(pathIdentifier = CANONICAL_PATH_IDENTIFIER)
        }
        givenCategory(isProductBased = true)
    }

    @Test
    fun `normalizes the navigation path, filter keys and debug flag`() {
        val result = normalizer.normalize(
            request(navigationPath = NAVIGATION_PATH, filterKeys = listOf(FILTER_KEY), returnDebugInfo = true),
            navigationTree,
        )

        assertThat(result).isEqualTo(
            CategoryPageLayoutRequest(
                pathIdentifier = CANONICAL_PATH_IDENTIFIER,
                filterKeys = listOf(FILTER_KEY),
                returnRetrievalAndRankingDebugInfo = true,
            ),
        )
        verify {
            categoryPageLayoutRequestNormalizer.normalize(
                CategoryPageLayoutRequest(
                    pathIdentifier = NAVIGATION_PATH,
                    filterKeys = listOf(FILTER_KEY),
                    returnRetrievalAndRankingDebugInfo = true,
                ),
                any(),
            )
        }
    }

    @Test
    fun `returns null for a blank or missing navigation path`() {
        assertThat(normalizer.normalize(request(navigationPath = " "), navigationTree)).isNull()
        assertThat(normalizer.normalize(GetSDUIFilteredComponentsRequest(), navigationTree)).isNull()
    }

    @Test
    fun `rejects an unsupported filter key on a product based category`() {
        assertThatThrownBy {
            normalizer.normalize(request(filterKeys = listOf(UNSUPPORTED_FILTER_KEY)), navigationTree)
        }.isBadRequest("unsupported filter key")
    }

    @Test
    fun `keeps unsupported filter keys on a brand based category`() {
        givenCategory(isProductBased = false)

        val result = normalizer.normalize(request(filterKeys = listOf(UNSUPPORTED_FILTER_KEY)), navigationTree)

        assertThat(result!!.filterKeys).containsExactly(UNSUPPORTED_FILTER_KEY)
    }

    private fun givenCategory(isProductBased: Boolean) {
        every {
            navigationTree.findCategoryByPathIdentifier(NAVIGATION_PATH, any())
        } returns Category(isProductBased = isProductBased)
    }

    private fun request(
        navigationPath: String = NAVIGATION_PATH,
        filterKeys: List<String> = listOf(),
        returnDebugInfo: Boolean? = null,
    ): GetSDUIFilteredComponentsRequest = GetSDUIFilteredComponentsRequest(
        pageIdentifier = PageIdentifier(
            categoryPage = PageIdentifier.CategoryPageIdentifier(navigationPath = navigationPath),
        ),
        filterKeys = filterKeys,
        returnDebugInfo = returnDebugInfo,
    )
}
