package com.faire.catalogs.products.search.listeners

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.product_listing_quality.createProductListingQualityMetrics
import com.faire.catalogs.product_listing_quality.updateProductListingQualityMetrics
import com.faire.catalogs.products.search.indexer.FakeBrandProductSearchIndexWork
import com.faire.catalogs.test_scenario.CatalogsBrandProductAdminTestScenario
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product_listing_quality.ProductListingQualityMetricsEvent.ListingQualityIssue
import com.faire.proto.data.ProductListingQualityIssueType.LOW_IMAGE_RESOLUTION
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
internal class CatalogBrandProductListingQualityIssuesEventListenerTest {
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

    @BeforeEach
    fun setUp() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        productToken = testScenario.product.token!!.toToken<PRODUCT>()
        brandProductSearchIndexWork.reset()
    }

    @Test
    @RunJobs
    fun `update the active state of a listing quality issue records a refresh`() {
        serviceEventFixture.createProductListingQualityMetrics(
            productToken = productToken,
            issues = listOf(
                ListingQualityIssue(type = LOW_IMAGE_RESOLUTION, active = true),
            ),
        )
        brandProductSearchIndexWork.reset()

        // set active to be false
        serviceEventFixture.updateProductListingQualityMetrics(productToken) { event ->
            event.copy(
                version = 2,
                issues = listOf(
                    ListingQualityIssue(type = LOW_IMAGE_RESOLUTION, active = false),
                ),
            )
        }

        assertThat(brandProductSearchIndexWork.refreshedProducts()).containsExactly(productToken)
    }
}
