package com.faire.layout.apparel

import com.faire.catalogs.products.ProductEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.categories.CategoriesTestScenario
import com.faire.proto.data.TaxonomyType
import com.faire.scenario.TestScenarioRunner
import com.faire.search.apparel.ShowroomProductChecker
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

// Linked to an APPAREL category-tree node by CategoriesTestScenario.
private const val APPAREL_TAXONOMY_TYPE = "Yoga Leggings - Women's"

// Linked only to a non-apparel (home_living) category-tree node by CategoriesTestScenario.
private const val NON_APPAREL_TAXONOMY_TYPE = "Quilt"

@TagProductArea(ProductArea.CATEGORY_PAGE_RECOMMENDATIONS)
@MiskTest(startService = true)
internal class LayoutShowroomProductCheckerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var categoriesTestScenarioFactory: CategoriesTestScenario.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var showroomProductChecker: ShowroomProductChecker

    private lateinit var nonShowroomBrandToken: Token<BRAND>
    private lateinit var showroomBrandToken: Token<BRAND>

    @BeforeEach
    fun setUp() {
        testScenarioRunner.setup(categoriesTestScenarioFactory)
        nonShowroomBrandToken = testSetupHelper.createBrand().token
        showroomBrandToken = testSetupHelper.createBrand().token

        testSetupHelper.setBrandAudience(
            brandToken = showroomBrandToken,
            isElevatedMidPricePointPlus = true,
        )
    }

    @Test
    fun `product has apparel taxonomy type, brand is not showroom`() {
        val product = testSetupHelper.createProductForBrand(
            nonShowroomBrandToken,
            taxonomyType = APPAREL_TAXONOMY_TYPE,
        )

        assertThat(
            showroomProductChecker.isShowroomProductBatched(
                listOf(product.toProductData(nonShowroomBrandToken)),
            )[product.token],
        ).isFalse()
    }

    @Test
    fun `product has apparel taxonomy type, brand is showroom`() {
        val product = testSetupHelper.createProductForBrand(
            showroomBrandToken,
            taxonomyType = APPAREL_TAXONOMY_TYPE,
        )

        assertThat(
            showroomProductChecker.isShowroomProductBatched(
                listOf(product.toProductData(showroomBrandToken)),
            )[product.token],
        ).isTrue()
    }

    @Test
    fun `product has non-apparel taxonomy type, brand is not showroom`() {
        val product = testSetupHelper.createProductForBrand(
            nonShowroomBrandToken,
            taxonomyType = NON_APPAREL_TAXONOMY_TYPE,
        )

        assertThat(
            showroomProductChecker.isShowroomProductBatched(
                listOf(product.toProductData(nonShowroomBrandToken)),
            )[product.token],
        ).isFalse()
    }

    @Test
    fun `product has non-apparel taxonomy type, brand is showroom`() {
        val product = testSetupHelper.createProductForBrand(
            showroomBrandToken,
            taxonomyType = NON_APPAREL_TAXONOMY_TYPE,
        )

        assertThat(
            showroomProductChecker.isShowroomProductBatched(
                listOf(product.toProductData(showroomBrandToken)),
            )[product.token],
        ).isFalse()
    }

    @Test
    fun `product reclassified from apparel to non-apparel taxonomy type, brand is showroom`() {
        var product = testSetupHelper.createProductForBrand(
            showroomBrandToken,
            taxonomyType = APPAREL_TAXONOMY_TYPE,
        )

        assertThat(
            showroomProductChecker.isShowroomProductBatched(
                listOf(product.toProductData(showroomBrandToken)),
            )[product.token],
        ).isTrue()

        product = testSetupHelper.updateProduct(product.token) {
            it.copy(taxonomyTypeToken = testSetupHelper.createTaxonomyType(NON_APPAREL_TAXONOMY_TYPE).token)
        }

        assertThat(
            showroomProductChecker.isShowroomProductBatched(
                listOf(product.toProductData(showroomBrandToken)),
            )[product.token],
        ).isFalse()
    }

    @Test
    fun batched() {
        val showroomProduct = testSetupHelper.createProductForBrand(
            showroomBrandToken,
            taxonomyType = APPAREL_TAXONOMY_TYPE,
        )

        val nonShowroomProduct1 = testSetupHelper.createProductForBrand(
            nonShowroomBrandToken,
            taxonomyType = APPAREL_TAXONOMY_TYPE,
        )

        val nonShowroomProduct2 = testSetupHelper.createProductForBrand(
            showroomBrandToken,
            taxonomyType = NON_APPAREL_TAXONOMY_TYPE,
        )

        assertThat(
            showroomProductChecker.isShowroomProductBatched(
                listOf(
                    showroomProduct.toProductData(showroomBrandToken),
                    nonShowroomProduct1.toProductData(nonShowroomBrandToken),
                    nonShowroomProduct2.toProductData(showroomBrandToken),
                ),
            ),
        ).isEqualTo(
            mapOf(
                showroomProduct.token to true,
                nonShowroomProduct1.token to false,
                nonShowroomProduct2.token to false,
            ),
        )
    }
}

private fun ProductEvent.toProductData(brandToken: Token<BRAND>): ShowroomProductChecker.ProductData {
    return ShowroomProductChecker.ProductData(
        productToken = token,
        brandToken = brandToken,
        taxonomyTypeToken = taxonomyType?.token?.toToken(),
    )
}

private val ProductEvent.taxonomyType: TaxonomyType?
    get() = taxonomyTypeToken?.let { TaxonomyType(token = it.id) }
