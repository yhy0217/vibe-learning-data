package com.faire.catalogs.products

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.product_listing_quality.createListingQualityRecommendationForTitle
import com.faire.catalogs.product_listing_quality.createProductListingQualityMetrics
import com.faire.catalogs.product_listing_quality.updateListingQualityRecommendation
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.catalogs.test_scenario.CatalogsBrandAndRetailerAndAdminTestScenario
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_LISTING_QUALITY_RECOMMENDATION
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.SqlCheckQueriesState
import com.faire.product.ProductBuilder
import com.faire.product_listing_quality.ProductListingQualityMetricsEvent.ListingQualityIssue
import com.faire.product_listing_quality.ProductListingQualityRecommendationState
import com.faire.proto.data.ProductListingQualityIssueType.LOW_DESCRIPTION_QUALITY
import com.faire.proto.data.ProductListingQualityIssueType.LOW_TITLE_QUALITY
import com.faire.proto.product.BrandProductFilter
import com.faire.proto.product.BrandProductsFilterRequest
import com.faire.proto.product.GetBrandProductsRequest
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation
import com.faire.scenario.TestScenarioRunner
import com.faire.taxonomy.ReplicatedTaxonomyTypeTestUtils
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class CatalogsBrandProductsApiWithFiltersListingQualityTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var sqlCheckQueriesState: SqlCheckQueriesState

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var categoryTestUtils: ReplicatedTaxonomyTypeTestUtils

    @Inject
    private lateinit var testScenarioFactory: CatalogsBrandAndRetailerAndAdminTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    private lateinit var brand: BrandEvent

    private lateinit var brandUser: BrandUserTester

    private lateinit var adminUserTester: AdminUserTester

    private lateinit var titleQualityFilter: BrandProductFilter

    private lateinit var descriptionQualityFilter: BrandProductFilter

    @BeforeEach
    fun setUp() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        brand = testScenario.brand
        brandUser = testScenario.brandUserTester
        adminUserTester = testScenario.adminUserTester

        categoryTestUtils.createTaxonomiesForTest()
        titleQualityFilter = BrandProductFilter(
            productViewColumn = BrandProductFilter.ProductViewColumn.LISTING_QUALITY_ISSUE,
            type = BrandProductFilter.Type.STRING,
            stringValue = LOW_TITLE_QUALITY.toString(),
            comparator = BrandProductFilter.Comparator.EQUAL_TO,
        )
        descriptionQualityFilter = BrandProductFilter(
            productViewColumn = BrandProductFilter.ProductViewColumn.LISTING_QUALITY_ISSUE,
            type = BrandProductFilter.Type.STRING,
            stringValue = LOW_DESCRIPTION_QUALITY.toString(),
            comparator = BrandProductFilter.Comparator.EQUAL_TO,
        )
    }

    @Test
    @RunJobs
    fun `products can be searched by listing quality issues`() {
        val product = productBuilderProvider.get()
            .setName("SKU001")
            .build(brand)

        serviceEventFixture.createProductListingQualityMetrics(
            productToken = product.token!!.toToken(),
            issues = listOf(
                ListingQualityIssue(type = LOW_TITLE_QUALITY, active = true),
            ),
            lastCalculatedProductVersion = product.version,
        )

        val titleRequest = GetBrandProductsRequest(
            productFilters = BrandProductsFilterRequest(
                bulkEditorV2Enabled = true,
                brandProductFilters = listOf(titleQualityFilter),
            ),
        )

        // Confirm we can filter for products with low title quality
        with(brandUser.getBrandProducts(titleRequest)) {
            assertThat(products).hasSize(1)
        }

        val descriptionRequest = GetBrandProductsRequest(
            productFilters = BrandProductsFilterRequest(
                bulkEditorV2Enabled = true,
                brandProductFilters = listOf(descriptionQualityFilter),
            ),
        )

        with(brandUser.getBrandProducts(descriptionRequest)) {
            assertThat(products).isEmpty()
        }
    }

    // TODO(FD-261008) Remove `withoutIndexChecks {}`
    @Suppress("DEPRECATION")
    @Test
    @RunJobs
    fun `selecting multiple issue types compares with OR`(): Unit = sqlCheckQueriesState.withoutIndexChecks {
        val titleQualityProduct = productBuilderProvider.get().build(brand)
        val descriptionQualityProduct = productBuilderProvider.get().build(brand)
        serviceEventFixture.createProductListingQualityMetrics(
            productToken = titleQualityProduct.token!!.toToken(),
            issues = listOf(
                ListingQualityIssue(type = LOW_TITLE_QUALITY, active = true),
            ),
            lastCalculatedProductVersion = titleQualityProduct.version,
        )

        serviceEventFixture.createProductListingQualityMetrics(
            productToken = descriptionQualityProduct.token!!.toToken(),
            issues = listOf(
                ListingQualityIssue(type = LOW_DESCRIPTION_QUALITY, active = true),
            ),
            lastCalculatedProductVersion = descriptionQualityProduct.version,
        )

        val titleRequest = GetBrandProductsRequest(
            productFilters = BrandProductsFilterRequest(
                bulkEditorV2Enabled = true,
                brandProductFilters = listOf(titleQualityFilter),
            ),
        )

        with(brandUser.getBrandProducts(titleRequest)) {
            assertThat(products)
                .extracting<String> { it.token }
                .containsExactlyInAnyOrder(titleQualityProduct.token)
        }

        val descriptionRequest = GetBrandProductsRequest(
            productFilters = BrandProductsFilterRequest(
                bulkEditorV2Enabled = true,
                brandProductFilters = listOf(descriptionQualityFilter),
            ),
        )

        with(brandUser.getBrandProducts(descriptionRequest)) {
            assertThat(products)
                .extracting<String> { it.token }
                .containsExactlyInAnyOrder(descriptionQualityProduct.token)
        }

        val bothRequest = GetBrandProductsRequest(
            productFilters = BrandProductsFilterRequest(
                bulkEditorV2Enabled = true,
                brandProductFilters = listOf(titleQualityFilter, descriptionQualityFilter),
            ),
        )

        with(brandUser.getBrandProducts(bothRequest)) {
            assertThat(products)
                .extracting<String> { it.token }
                .containsExactlyInAnyOrder(titleQualityProduct.token, descriptionQualityProduct.token)
        }
    }

    @Test
    @RunJobs
    fun `products can be searched by listing quality recommendations`() {
        val product = productBuilderProvider.get().build(brand)
        val productToken = product.token!!.toToken<PRODUCT>()
        // Build a second product that should NOT appear in the search.
        productBuilderProvider.get().build(brand)

        // Create an applied title recommendation for the product.
        val recommendationToken = Token.generate<PRODUCT_LISTING_QUALITY_RECOMMENDATION>()
        serviceEventFixture.createListingQualityRecommendationForTitle(
            productToken = productToken,
            brandToken = brand.token,
            token = recommendationToken,
            recommendedTitle = "Recommended title",
            modelVersion = ProductListingQualityRecommendation.TitleRecommendation.ModelVersion.V2,
        )
        serviceEventFixture.updateListingQualityRecommendation(recommendationToken) {
            it.copy(state = ProductListingQualityRecommendationState.APPLIED)
        }

        val request1 = GetBrandProductsRequest(
            productFilters = BrandProductsFilterRequest(
                bulkEditorV2Enabled = true,
                brandProductFilters = listOf(
                    BrandProductFilter(
                        productViewColumn = BrandProductFilter.ProductViewColumn.LISTING_QUALITY_RECOMMENDATION,
                        type = BrandProductFilter.Type.STRING,
                        stringValue = ProductListingQualityRecommendation.Type.TITLE.toString(),
                        comparator = BrandProductFilter.Comparator.EQUAL_TO,
                    ),
                ),
            ),
        )

        // Confirm we can filter for products with title recommendations
        with(brandUser.getBrandProducts(request1)) {
            assertThat(products).hasSize(1)
            assertThat(products.map { it.token }).containsExactly(productToken.id)
        }
    }
}
