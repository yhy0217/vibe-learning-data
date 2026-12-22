package com.faire.layout.brand_page

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.BRAND
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.pos.products.RetailerProductsYouMayKnowDataProvider
import com.faire.data.provider.DataProviderTester
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.migrating.GlobalLayoutCalculatorTask
import com.faire.layout.users.RetailerUserTester
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElement.Placement.BOTTOM
import com.faire.shop_integration.RetailerPosLinkEvent
import com.faire.tasks.TestTaskRunner
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PAGE)
@MiskTest(startService = true)
internal class BrandPagePosProductsYouMightKnowSduiRecommenderIntegrationTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var retailerProductsYouMayKnowDataProvider: RetailerProductsYouMayKnowDataProvider

    @Inject
    private lateinit var dataProviderTester: DataProviderTester

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    private lateinit var brandToken: Token<BRAND>
    private lateinit var retailer: RetailerUserTester

    @BeforeEach
    fun setup() {
        brandToken = testSetupHelper.createBrand().token
        retailer = retailerUserTesterFactory.create()

        taskRunner.runTask<GlobalLayoutCalculatorTask>()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `should return null when active pos link does not exist`() {
        testSetupHelper.createPosLink(retailer.token, RetailerPosLinkEvent.Status.UNLINKED)

        setPosRecommendations(count = 3)

        assertThat(retailer.getPosProductsYouMightKnowCarousel(brandToken)).isNull()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `should return null when no pos product recommendations exist`() {
        testSetupHelper.createPosLink(retailer.token, RetailerPosLinkEvent.Status.LINKED)

        assertThat(retailer.getPosProductsYouMightKnowCarousel(brandToken)).isNull()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `should return layout element when pos product recommendations exist`() {
        testSetupHelper.createPosLink(retailer.token, RetailerPosLinkEvent.Status.LINKED)

        val recommendedProducts = setPosRecommendations(count = 3)

        with(retailer.getPosProductsYouMightKnowCarousel(brandToken)!!) {
            assertThat(mainText).isEqualTo("Products you might know")
            assertThat(type).isEqualTo(LayoutElement.Type.PRODUCT_TILE_CAROUSEL)
            assertThat(placement).isEqualTo(BOTTOM)
            assertThat(layoutElementData.map { it.leanProductWithBrandTile!!.product!!.product!!.token })
                .containsExactlyInAnyOrderElementsOf(recommendedProducts.map { it.id })
            assertThat(recommenderClassName).isEqualTo("BrandPagePosProductsYouMightKnowSduiRecommender")
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `should return null when not enough pos product recommendations available`() {
        testSetupHelper.createPosLink(retailer.token, RetailerPosLinkEvent.Status.LINKED)

        setPosRecommendations(count = 2)

        assertThat(retailer.getPosProductsYouMightKnowCarousel(brandToken)).isNull()
    }

    private fun setPosRecommendations(count: Int): List<Token<TokenType.PRODUCT>> {
        val recommendedProducts = List(count) { testSetupHelper.createProductForBrand(brandToken).token }
        dataProviderTester.insertIntoDynamo(retailerProductsYouMayKnowDataProvider, mapOf(retailer.token to recommendedProducts))
        return recommendedProducts
    }
}

private fun RetailerUserTester.getPosProductsYouMightKnowCarousel(brandToken: Token<BRAND>): LayoutElement? {
    return getBrandPage(brandToken).layoutElements.singleOrNull()
}
