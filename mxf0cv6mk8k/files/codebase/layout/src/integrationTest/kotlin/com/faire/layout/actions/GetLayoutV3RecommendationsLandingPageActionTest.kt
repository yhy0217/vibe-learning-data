package com.faire.layout.actions

import com.faire.api.isBadRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.data.provider.DataProviderTester
import com.faire.events.ImpressionTester
import com.faire.layout.OnClickEventNames.RECOMMENDATIONS_LANDING_PAGE_FREQUENTLY_BOUGHT_TOGETHER_PRODUCTS_GRID
import com.faire.layout.OnClickEventNames.RECOMMENDATIONS_LANDING_PAGE_RECENTLY_VIEWED_PRODUCTS_GRID
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.recommendations.landing.RecommendationsLandingPageLayoutBuilder
import com.faire.layout.users.RetailerUserTester
import com.faire.proto.data.DisplayPageType
import com.faire.proto.data.RecommendationsLandingPageType.FREQUENTLY_BOUGHT_TOGETHER_PRODUCTS
import com.faire.proto.data.RecommendationsLandingPageType.RECENTLY_VIEWED_PRODUCTS
import com.faire.proto.data.RecommendationsLandingPageType.SIMILAR_PRODUCTS_V2
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.recommendations.data_providers.ProductPointwiseMutualInformationRecommendationsProvider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.RECOMMENDATIONS_INFRASTRUCTURE)
internal class GetLayoutV3RecommendationsLandingPageActionTest {

    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var impressionTester: ImpressionTester

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var dataProviderTester: DataProviderTester

    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun setUp() {
        retailerUser = retailerUserTesterFactory.create()
    }

    @Test
    fun `renders recently viewed products as a grid and records impressions`() {
        val brand = testSetupHelper.createBrand()
        val products = List(3) { testSetupHelper.createProductForBrand(brand.token) }
        testSetupHelper.createRetailerProductsVisitData(
            retailerToken = retailerUser.token,
            productTokens = products.map { it.token },
            lastPerformedAt = clock.currentDateTime(),
        )

        val viewLayout = retailerUser.getRecommendationsLandingPage(type = RECENTLY_VIEWED_PRODUCTS.name)

        assertThat(viewLayout.id).isEqualTo(RecommendationsLandingPageLayoutBuilder.VIEW_INSTANCE_IDENTIFIER)
        assertThat(viewLayout.loggingData!!.viewDisplayPage).isEqualTo(DisplayPageType.RECOMMENDATIONS_LANDING_PAGE)
        val component = viewLayout.content.single().layoutSection!!.components.single()
        val grid = component.gridComponent!!
        assertThat(grid.title!!.text).isEqualTo("Recently viewed")
        assertThat(grid.tiles.map { it.productWithBrandInfoTile!!.product!!.product!!.token })
            .containsExactlyInAnyOrderElementsOf(products.map { it.token.id })
        with(component.loggingData!!) {
            assertThat(componentName).isEqualTo(RECOMMENDATIONS_LANDING_PAGE_RECENTLY_VIEWED_PRODUCTS_GRID)
            assertThat(requestId).isEqualTo(viewLayout.loggingData!!.requestId)
            assertThat(componentContainerDefinition!!.productContainerDefinition!!.productContainerVariant)
                .isEqualTo(ProductContainerVariant.RECOMMENDATIONS_LANDING_GRID_RECENTLY_VIEWED_PRODUCTS)
        }

        val impressionRequest = impressionTester.getImpressionRequests().single()
        with(impressionRequest) {
            assertThat(path).isEqualTo("layout-v3-recommendations-landing-page")
            assertThat(retailerToken).isEqualTo(retailerUser.token.id)
            assertThat(requestId).isEqualTo(viewLayout.loggingData!!.requestId)
        }
        val productImpressions = impressionTester.getProductImpressions()
        assertThat(productImpressions.map { it.productToken })
            .containsExactlyInAnyOrderElementsOf(products.map { it.token.id })
        assertThat(productImpressions).allSatisfy {
            assertThat(it.productSurfaceContainer).isEqualTo(ProductSurfaceContainer.RECOMMENDATIONS_LANDING_GRID)
        }
    }

    @Test
    fun `renders frequently bought together products for the seed as a grid`() {
        val brand = testSetupHelper.createBrand()
        val seedProduct = testSetupHelper.createProductForBrand(brand.token)
        val neighbours = List(3) { testSetupHelper.createProductForBrand(brand.token) }
        dataProviderTester.loadFromFileLines<ProductPointwiseMutualInformationRecommendationsProvider>(
            neighbours.mapIndexed { index, neighbour -> "${seedProduct.token.id}\t${neighbour.token.id}\t${index + 1}" },
        )

        val viewLayout = retailerUser.getRecommendationsLandingPage(
            type = FREQUENTLY_BOUGHT_TOGETHER_PRODUCTS.name,
            seedToken = seedProduct.token.id,
        )

        val component = viewLayout.content.single().layoutSection!!.components.single()
        assertThat(component.gridComponent!!.tiles.map { it.productWithBrandInfoTile!!.product!!.product!!.token })
            .containsExactlyInAnyOrderElementsOf(neighbours.map { it.token.id })
        assertThat(component.loggingData!!.componentName)
            .isEqualTo(RECOMMENDATIONS_LANDING_PAGE_FREQUENTLY_BOUGHT_TOGETHER_PRODUCTS_GRID)
    }

    @Test
    fun `returns an empty landing page when the retailer has no recommendations`() {
        val viewLayout = retailerUser.getRecommendationsLandingPage(type = RECENTLY_VIEWED_PRODUCTS.name)

        assertThat(viewLayout.content).isEmpty()
        assertThat(viewLayout.loggingData!!.viewDisplayPage).isEqualTo(DisplayPageType.RECOMMENDATIONS_LANDING_PAGE)
        val impressionRequest = impressionTester.getImpressionRequests().single()
        assertThat(impressionRequest.path).isEqualTo("layout-v3-recommendations-landing-page")
        assertThat(impressionTester.getProductImpressions()).isEmpty()
    }

    @Test
    fun `rejects an unknown recommendation type`() {
        assertThatThrownBy { retailerUser.getRecommendationsLandingPage(type = "LIFECYCLE_WELCOME") }
            .isBadRequest("Unable to resolve recommendation type")
    }

    @Test
    fun `rejects a seeded recommendation type without a seed token`() {
        assertThatThrownBy { retailerUser.getRecommendationsLandingPage(type = SIMILAR_PRODUCTS_V2.name) }
            .isBadRequest("seedToken is required for recommendation type SIMILAR_PRODUCTS_V2")
    }

    @Test
    fun `rejects a malformed seed token`() {
        assertThatThrownBy {
            retailerUser.getRecommendationsLandingPage(type = SIMILAR_PRODUCTS_V2.name, seedToken = "not-a-token")
        }.isBadRequest("Unable to resolve seed product token")
    }
}
