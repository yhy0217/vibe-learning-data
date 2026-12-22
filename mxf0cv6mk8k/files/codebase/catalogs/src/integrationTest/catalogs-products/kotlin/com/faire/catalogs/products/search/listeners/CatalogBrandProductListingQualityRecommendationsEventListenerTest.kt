package com.faire.catalogs.products.search.listeners

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.product_listing_quality.createListingQualityRecommendationForTitle
import com.faire.catalogs.product_listing_quality.updateListingQualityRecommendation
import com.faire.catalogs.products.search.indexer.FakeBrandProductSearchIndexWork
import com.faire.catalogs.test_scenario.CatalogsBrandProductAdminTestScenario
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_LISTING_QUALITY_RECOMMENDATION
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product_listing_quality.ProductListingQualityRecommendationState
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.TitleRecommendation.ModelVersion
import com.faire.scenario.TestScenarioRunner
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class CatalogBrandProductListingQualityRecommendationsEventListenerTest {
    @MiskTestModule
    private val module = FakeBrandProductSearchIndexWork.overriding(TestCatalogsAppModule)

    @Inject
    private lateinit var brandProductSearchIndexWork: FakeBrandProductSearchIndexWork

    @Inject
    private lateinit var testScenarioFactory: CatalogsBrandProductAdminTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    private lateinit var productToken: Token<PRODUCT>
    private lateinit var brandToken: Token<BRAND>

    @BeforeEach
    fun setUp() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        brandToken = testScenario.brand.token
        productToken = testScenario.product.token!!.toToken<PRODUCT>()
        brandProductSearchIndexWork.reset()
    }

    @Test
    @RunJobs
    fun `creating a recommendation records a refresh`() {
        createTitleRecommendation(productToken, brandToken)

        assertThat(brandProductSearchIndexWork.refreshedProducts()).containsExactly(productToken)
    }

    @Test
    @RunJobs
    fun `updating the state of a recommendation records a refresh`() {
        val recommendationToken = createTitleRecommendation(productToken, brandToken)
        brandProductSearchIndexWork.reset()

        serviceEventFixture.updateListingQualityRecommendation(recommendationToken) { event ->
            event.copy(
                state = ProductListingQualityRecommendationState.OVERWRITTEN,
            )
        }
        assertThat(brandProductSearchIndexWork.refreshedProducts()).containsExactly(productToken)
    }

    private fun createTitleRecommendation(
        productToken: Token<PRODUCT>,
        brandToken: Token<BRAND>,
    ): Token<PRODUCT_LISTING_QUALITY_RECOMMENDATION> {
        return serviceEventFixture.createListingQualityRecommendationForTitle(
            productToken = productToken,
            brandToken = brandToken,
            token = Token.generate<PRODUCT_LISTING_QUALITY_RECOMMENDATION>(),
            recommendedTitle = "Recommended Title",
            modelVersion = ModelVersion.V1,
        ).token
    }
}
