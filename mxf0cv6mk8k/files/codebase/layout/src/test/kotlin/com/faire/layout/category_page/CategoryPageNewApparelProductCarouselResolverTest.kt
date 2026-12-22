package com.faire.layout.category_page

import com.faire.category.CategoryTree
import com.faire.category.CategoryTreeService
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.category_page.global_layout_recommenders.CategoryPageNewApparelProductCarouselResolver
import com.faire.localization.LocaleKey.Companion.ENGLISH
import com.faire.proto.data.Category
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.recommendations.ApparelPreorderableProductUtils
import com.faire.search.ProductsCatNavClient
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CATEGORY_PAGE_RECOMMENDATIONS)
internal class CategoryPageNewApparelProductCarouselResolverTest {
    private val categoryTreeService = mockk<CategoryTreeService>()
    private val apparelPreorderableProductUtils = mockk<ApparelPreorderableProductUtils>()
    private val productsCatNavClient = mockk<ProductsCatNavClient>()

    private val resolver = CategoryPageNewApparelProductCarouselResolver(
        categoryTreeService = categoryTreeService,
        apparelPreorderableProductUtils = apparelPreorderableProductUtils,
        productsCatNavClient = productsCatNavClient,
    )

    private val c2ApparelPath = "women|apparel_2"
    private val c3ApparelPath = "women|apparel_2|outerwear"
    private val nonApparelPath = "women|home"
    private val productContainerDefinition = ProductContainerDefinition(
        productSurfaceContainer = ProductSurfaceContainer.CATEGORY_PRODUCT_RESULTS_APPAREL_NEW_PRODUCTS_CAROUSEL,
        productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
    )

    @Test
    fun `resolves apparel C2 and C3 carousels and drops categories with fewer than three new products`() {
        val tree = categoryTree()
        every { categoryTreeService.getUnfilteredTree() } returns tree
        every { apparelPreorderableProductUtils.isApparelPathIdentifier(pathIdentifier = any()) } answers {
            firstArg<String>() in setOf(c2ApparelPath, c3ApparelPath)
        }
        // The apparel C2 has 3 new products (kept); the apparel C3 has only 2 (dropped, below the minimum).
        every {
            productsCatNavClient.search(
                categoryPathIdentifier = any(),
                retailerToken = any(),
                paginationData = any(),
                filterKeys = any(),
                returnOnlyNewProducts = true,
                includeAdResults = any(),
                returnRetrievalAndRankingDebugInfo = any(),
                returnSettingsToAssignOnGridView = any(),
                productContainerDefinition = productContainerDefinition,
            )
        } answers {
            when (firstArg<String>()) {
                c2ApparelPath -> searchResponse(3)
                else -> searchResponse(2)
            }
        }

        val carousels = resolver.resolveCarousels(productContainerDefinition = productContainerDefinition)

        assertThat(carousels).hasSize(1)
        with(carousels.single()) {
            assertThat(categoryPathIdentifier).isEqualTo(c2ApparelPath)
            assertThat(productTokens).hasSize(3)
        }
    }

    @Test
    fun `returns no carousels when no apparel categories are present`() {
        every { categoryTreeService.getUnfilteredTree() } returns categoryTree()
        every { apparelPreorderableProductUtils.isApparelPathIdentifier(pathIdentifier = any()) } returns false

        assertThat(resolver.resolveCarousels(productContainerDefinition = productContainerDefinition)).isEmpty()
    }

    private fun categoryTree(): CategoryTree {
        val c3Apparel = Category(pathIdentifier = c3ApparelPath, name = "Outerwear")
        val c2Apparel = Category(pathIdentifier = c2ApparelPath, name = "Apparel 2", subCategories = listOf(c3Apparel))
        val c2NonApparel = Category(pathIdentifier = nonApparelPath, name = "Home")
        val c1 = Category(pathIdentifier = "women", name = "Women", subCategories = listOf(c2Apparel, c2NonApparel))
        return CategoryTree(
            localeKey = ENGLISH,
            generalCategories = listOf(c1),
            personalizedCategoriesProvider = { listOf() },
            name = "test",
        )
    }

    private fun searchResponse(productCount: Int): ProductsCatNavClient.ProductsCatNavResponse {
        val tokens = List(productCount) { Token.generate<PRODUCT>() }
        return mockk<ProductsCatNavClient.ProductsCatNavResponse> {
            every { productTokens } returns tokens
        }
    }
}
