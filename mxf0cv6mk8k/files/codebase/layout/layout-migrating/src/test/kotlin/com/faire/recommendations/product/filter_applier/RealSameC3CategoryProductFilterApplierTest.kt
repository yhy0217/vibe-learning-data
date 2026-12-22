package com.faire.recommendations.product.filter_applier

import com.faire.category.CategoryTree
import com.faire.category.CategoryTreeService
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.ProductRecommendationHelper
import com.faire.product.ProductRecommendationHelper.ProductTaxonomyAndCategories
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.DISCOVERY_RECOMMENDATIONS)
internal class RealSameC3CategoryProductFilterApplierTest {
    private val sourceProductToken = Token.generate<PRODUCT>()
    private val categoryTree = mockk<CategoryTree>()
    private val categoryTreeService = mockk<CategoryTreeService> {
        every { getTree() } returns categoryTree
    }

    @Test
    fun `keeps a product sharing the source's C3 even when their C4 categories differ`() {
        val sameC3DifferentC4Product = Token.generate<PRODUCT>()

        val filter = filterFor(
            sourceProductToken to taxonomy(c3 = listOf("home_living|bedding|duvets"), c4 = listOf("home_living|bedding|duvets|king")),
            sameC3DifferentC4Product to taxonomy(c3 = listOf("home_living|bedding|duvets"), c4 = listOf("home_living|bedding|duvets|queen")),
        )

        assertThat(filter.filter(listOf(sameC3DifferentC4Product))).containsExactly(sameC3DifferentC4Product)
    }

    private fun filterFor(
        vararg products: Pair<Token<PRODUCT>, ProductTaxonomyAndCategories>,
    ): RealSameC3CategoryProductFilterApplier {
        val productRecommendationHelper = mockk<ProductRecommendationHelper> {
            every { getTaxonomyTypesAndCategoriesForProducts(any(), categoryTree) } returns products.toMap()
        }
        return RealSameC3CategoryProductFilterApplier(
            productRecommendationHelper = productRecommendationHelper,
            categoryTreeService = categoryTreeService,
            sourceProductToken = sourceProductToken,
        )
    }

    private fun taxonomy(c3: List<String>, c4: List<String>): ProductTaxonomyAndCategories = ProductTaxonomyAndCategories(
        productToken = Token.generate(),
        taxonomyTypeToken = null,
        categoryPathIdentifiersByLevel = mapOf(3 to c3, 4 to c4),
    )
}
