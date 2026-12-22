package com.faire.layout.discover_page

import com.faire.address.Country
import com.faire.catalogs.products.ProductEvent
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.data.provider.DataProviderTester
import com.faire.geoip.FakeGeoIpProvider.Companion.TEST_NEW_YORK_IP
import com.faire.geoip.FakeGeoIpProvider.Companion.TEST_PARIS_IP
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.migrating.GlobalLayoutCalculatorTask
import com.faire.layout.users.AnonymousUserTester
import com.faire.layout.users.RetailerUserTester
import com.faire.proto.data.DiscoverPageLayoutRequest
import com.faire.proto.data.DiscoverPageLayoutResponse
import com.faire.proto.data.LayoutElement.Placement.BELOW_TITLE
import com.faire.proto.data.LayoutElement.Type.PRODUCT_TILE_CAROUSEL
import com.faire.recommendations.data_providers.ProductSimilarityDataProvider
import com.faire.recommendations.data_providers.SimilarProductsKey
import com.faire.tasks.TestTaskRunner
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.LOGGED_OUT_RETAILERS)
internal class DiscoverPageFeaturedProductsLayoutRecommenderTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

    @Inject
    lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var dataProviderTester: DataProviderTester

    @Inject
    private lateinit var similarProductsProvider: ProductSimilarityDataProvider

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    lateinit var anonymousUserTester: AnonymousUserTester
    lateinit var retailerUserTester: RetailerUserTester

    @BeforeEach
    fun setUp() {
        anonymousUserTester = anonymousUserTesterFactory.create()
        retailerUserTester = retailerUserTesterFactory.create()

        taskRunner.runTask<GlobalLayoutCalculatorTask>()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `featured product is returned with similar products`() {
        val brand = testSetupHelper.createBrand()
        val featuredProduct = testSetupHelper.createProductForBrand(brandToken = brand.token)

        val similarBrand = testSetupHelper.createBrand()
        val similarProducts = (1..6).map {
            testSetupHelper.createProductForBrand(brandToken = similarBrand.token)
        }
        setProductRecommendations(featuredProduct, similarProducts)

        // max of 6 products
        val expectedTokens = listOf(featuredProduct.token.id) + similarProducts.map { it.token.id }.take(5)

        val loggedOutDiscoverPage = anonymousUserTester.getDiscoverPage(
            DiscoverPageLayoutRequest(
                featuredProductToken = featuredProduct.token.id,
            ),
        )

        assertThat(loggedOutDiscoverPage.getProductTokens()).containsExactlyElementsOf(expectedTokens)

        val retailerDiscoverPage = retailerUserTester.getDiscoverPage(
            DiscoverPageLayoutRequest(
                featuredProductToken = featuredProduct.token.id,
            ),
        )

        assertThat(retailerDiscoverPage.getProductTokens()).containsExactlyElementsOf(expectedTokens)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `featured product is returned with country-specific similar products`() {
        val frenchBrand = testSetupHelper.createBrand(basedInCountry = Country.FRA)
        val frenchProduct = testSetupHelper.createProductForBrand(brandToken = frenchBrand.token)

        // create similar products in America
        val similarBrand = testSetupHelper.createBrand()
        val similarProducts = (1..6).map {
            testSetupHelper.createProductForBrand(brandToken = similarBrand.token)
        }
        setProductRecommendations(frenchProduct, similarProducts)

        // create similar products in France
        val similarFrenchBrand = testSetupHelper.createBrand(basedInCountry = Country.FRA)
        val similarFrenchProducts = (1..6).map {
            testSetupHelper.createProductForBrand(brandToken = similarFrenchBrand.token)
        }
        setProductRecommendations(frenchProduct, similarFrenchProducts, country = Country.FRA)

        val expectedFrenchTokens = listOf(frenchProduct.token.id) + similarFrenchProducts.map { it.token.id }.take(5)

        actionScopedRequestInformationProvider.withRequestInformationOverride(
            ipAddress = TEST_PARIS_IP,
        ) {
            val discoverPage = anonymousUserTester.getDiscoverPage(
                DiscoverPageLayoutRequest(
                    featuredProductToken = frenchProduct.token.id,
                ),
            )
            assertThat(discoverPage.getProductTokens()).containsExactlyElementsOf(expectedFrenchTokens)
        }

        val frenchRetailerUser = retailerUserTesterFactory.create(country = Country.FRA)

        val frenchRetailerDiscoverPage = frenchRetailerUser.getDiscoverPage(
            DiscoverPageLayoutRequest(
                featuredProductToken = frenchProduct.token.id,
            ),
        )
        assertThat(frenchRetailerDiscoverPage.getProductTokens()).containsExactlyElementsOf(expectedFrenchTokens)

        val expectedUSTokens = listOf(frenchProduct.token.id) + similarProducts.map { it.token.id }.take(5)

        actionScopedRequestInformationProvider.withRequestInformationOverride(
            ipAddress = TEST_NEW_YORK_IP,
        ) {
            val discoverPage = anonymousUserTester.getDiscoverPage(
                DiscoverPageLayoutRequest(
                    featuredProductToken = frenchProduct.token.id,
                ),
            )
            assertThat(discoverPage.getProductTokens()).containsExactlyElementsOf(expectedUSTokens)
        }

        val usRetailerUser = retailerUserTesterFactory.create(country = Country.USA)

        val usRetailerDiscoverPage = usRetailerUser.getDiscoverPage(
            DiscoverPageLayoutRequest(
                featuredProductToken = frenchProduct.token.id,
            ),
        )
        assertThat(usRetailerDiscoverPage.getProductTokens()).containsExactlyElementsOf(expectedUSTokens)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `layout element has expected fields`() {
        val brand = testSetupHelper.createBrand()
        val featuredProduct = testSetupHelper.createProductForBrand(brandToken = brand.token)

        val loggedOutDiscoverPage = anonymousUserTester.getDiscoverPage(
            DiscoverPageLayoutRequest(
                featuredProductToken = featuredProduct.token.id,
            ),
        )

        with(loggedOutDiscoverPage.layoutElements.first()) {
            assertThat(mainText).isEqualTo("Featured products")
            assertThat(type).isEqualTo(PRODUCT_TILE_CAROUSEL)
            assertThat(onClickEventName).isEqualTo("web_featured_products")
            assertThat(placement).isEqualTo(BELOW_TITLE)
        }
    }

    private fun setProductRecommendations(
        product: ProductEvent,
        recommendProducts: List<ProductEvent>,
        reset: Boolean = false,
        country: Country = Country.USA,
    ) {
        val recommendationMap = mapOf(
            SimilarProductsKey(product.token.id, country.name) to recommendProducts.map { it.token.id },
        )
        dataProviderTester.insertIntoDynamo(similarProductsProvider, recommendationMap, reset = reset)
    }

    private fun DiscoverPageLayoutResponse.getProductTokens(): List<String?> {
        return this.layoutElements.first().layoutElementData.map { it.leanProductWithBrandTile?.product?.product?.token }
    }
}
