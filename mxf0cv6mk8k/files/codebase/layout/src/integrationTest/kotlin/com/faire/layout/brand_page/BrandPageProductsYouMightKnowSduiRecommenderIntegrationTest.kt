package com.faire.layout.brand_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.layout.OnClickEventNames.PRODUCTS_YOU_MIGHT_KNOW_CAROUSEL_SUFFIX
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.migrating.GlobalLayoutCalculatorTask
import com.faire.layout.users.RetailerUserTester
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElement.Placement.BOTTOM
import com.faire.proto.data.LayoutElement.Type.PRODUCT_TILE_CAROUSEL
import com.faire.retailers.nux.NuxSetting.NUX_SIGNAL_APPLICATIONS_PYMK_SIGNUP_CUTOFF
import com.faire.settings.SettingsMutator
import com.faire.tasks.TestTaskRunner
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class BrandPageProductsYouMightKnowSduiRecommenderIntegrationTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    private lateinit var retailer: RetailerUserTester
    private lateinit var brand: Token<BRAND>
    private lateinit var brand2: Token<BRAND>
    private lateinit var productTokens: List<Token<PRODUCT>>

    @BeforeEach
    fun setUp() {
        retailer = retailerUserTesterFactory.create()

        brand = testSetupHelper.createBrand().token
        brand2 = testSetupHelper.createBrand().token
        productTokens = List(10) { testSetupHelper.createProductForBrand(brand, taxonomyType = "Coffee Beans").token }

        testSetupHelper.createNuxProductsYouMightKnowRecommendations(mapOf("abc" to productTokens))

        taskRunner.runTask<GlobalLayoutCalculatorTask>()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `should return null when retailer signup is before cutoff`() {
        val retailerUser = retailerUserTesterFactory.create()

        // Set cutoff to future date so retailer creation time is before it
        clock.advance(2, TimeUnit.DAYS)
        settingsMutator.writeSingleValue(NUX_SIGNAL_APPLICATIONS_PYMK_SIGNUP_CUTOFF, clock.currentDateTime())

        testSetupHelper.createOfflineIdForRetailers(mapOf(retailerUser.token to "abc"))

        assertThat(retailerUser.getProductsYouMightKnowCarousel(brand2)).isNull()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `should return null when no product recommendations exist`() {
        // there is no corresponding entry in recommendations
        testSetupHelper.createOfflineIdForRetailers(mapOf(retailer.token to "nonexistent"))

        assertThat(retailer.getProductsYouMightKnowCarousel(brand2)).isNull()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `should return null when retailer is expired`() {
        val retailerUser = retailerUserTesterFactory.create()
        testSetupHelper.createOfflineIdForRetailers(mapOf(retailerUser.token to "abc"))

        val layoutElements = retailerUser.getBrandPage(brand2).layoutElements
        assertThat(layoutElements).anyMatch { it.onClickEventName == "web_$PRODUCTS_YOU_MIGHT_KNOW_CAROUSEL_SUFFIX" }

        testSetupHelper.expireNuxProductsYouMightKnowForRetailer(retailerUser.token)

        val layoutElementsExpired = retailerUser.getBrandPage(brand2).layoutElements
        assertThat(layoutElementsExpired).noneMatch { it.onClickEventName == "web_$PRODUCTS_YOU_MIGHT_KNOW_CAROUSEL_SUFFIX" }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `should return layout element when recommendations exist and retailer is eligible`() {
        testSetupHelper.createOfflineIdForRetailers(mapOf(retailer.token to "abc"))

        with(retailer.getProductsYouMightKnowCarousel(brand2)!!) {
            assertThat(mainText).isNotEmpty()
            assertThat(type).isEqualTo(PRODUCT_TILE_CAROUSEL)
            assertThat(placement).isEqualTo(BOTTOM)
            assertThat(onClickEventName).endsWith("_$PRODUCTS_YOU_MIGHT_KNOW_CAROUSEL_SUFFIX")
            assertThat(recommenderClassName).isEqualTo("BrandPageProductsYouMightKnowSduiRecommender")
            assertThat(layoutElementData.map { it.leanProductWithBrandTile!!.product!!.product!!.token })
                .containsExactlyInAnyOrderElementsOf(productTokens.map { it.id })
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `carousel is not populated when there are less than 3 recommended products`() {
        testSetupHelper.createNuxProductsYouMightKnowRecommendations(mapOf("cde" to productTokens.take(2)))

        testSetupHelper.createOfflineIdForRetailers(mapOf(retailer.token to "cde"))

        assertThat(retailer.getProductsYouMightKnowCarousel(brand2)).isNull()
    }
}

private fun RetailerUserTester.getProductsYouMightKnowCarousel(brandToken: Token<BRAND>): LayoutElement? {
    return getBrandPage(brandToken).layoutElements.singleOrNull()
}
