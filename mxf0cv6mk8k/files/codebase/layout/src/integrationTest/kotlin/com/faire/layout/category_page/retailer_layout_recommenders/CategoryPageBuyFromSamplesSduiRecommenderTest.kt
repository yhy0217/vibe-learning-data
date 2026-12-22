package com.faire.layout.category_page.retailer_layout_recommenders

import com.faire.category.CategoryPathIdentifiers.FOOD_BEVERAGE_PATH_IDENTIFIER
import com.faire.common.Token
import com.faire.common.TokenType.SAMPLE_REQUEST
import com.faire.common.TokenType.USER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.getComponents
import com.faire.proto.data.Component
import com.faire.proto.data.ViewLayout
import com.faire.samples.SampleRequestEvent
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

private const val BUY_FROM_SAMPLES_COMPONENT_NAME = "category_page_buy_from_samples_carousel"

/**
 * End-to-end tests for [CategoryPageBuyFromSamplesSduiRecommenderV2], covering the native SDUI
 * render path plus the modern-only subtitle render and the cross-recommender suppression of the
 * sample-brands carousel.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.SAMPLES_RETAILER)
internal class CategoryPageBuyFromSamplesSduiRecommenderTest : CategoryPageBuyFromSamplesRecommenderTestBase() {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Test
    fun `modern recommender renders buy from samples carousel as SDUI when migration enabled`() {
        refreshCategoryPage(foodAndBeverageTreatmentRetailer)

        val carousel = fetchBuyFromSamplesCarousel(foodAndBeverageTreatmentRetailer)
        assertThat(carousel.carouselComponent).isNotNull()
        assertThat(carousel.carouselComponent?.title?.text).isEqualTo("Products you recently sampled")
        assertThat(carousel.carouselComponent?.subTitle).isNull()
        assertThat(carousel.carouselComponent?.tiles).hasSize(sampledProducts.size)
    }

    @Test
    fun `modern recommender renders Faire Direct incentive title and subtitle`() {
        testSetupHelper.createBrandSubdomain(brandNotSampledFromUser.token, "brandnotsampledfromsubdomain")
        val fdRetailer = retailerUserTesterFactory.create()
        testSetupHelper.createFaireDirectRelationship(
            brandToken = brandNotSampledFromUser.token,
            retailerToken = fdRetailer.token,
        )
        val deliveredAt = clock.currentDateTime()
        val sampleRequestToken = Token.generate<SAMPLE_REQUEST>()
        eventBus.simulatePublish(
            SampleRequestEvent(
                version = 1L,
                token = sampleRequestToken,
                brandToken = brandNotSampledFromUser.token,
                retailerToken = fdRetailer.token,
                userToken = Token.generate<USER>(),
                createdAt = deliveredAt,
                updatedAt = deliveredAt,
                state = SampleRequestEvent.State.DELIVERED,
                deliveredAt = deliveredAt,
                lovedIt = null,
            ),
        )
        testSetupHelper.createSampleRequestProduct(sampleRequestToken, brandNotSampledFromProduct.token)
        testSetupHelper.createElevateSignupDiscount(
            retailerToken = fdRetailer.token,
            brandToken = brandNotSampledFromUser.token,
            amount = moneyOf(2_00, CurrencyUnit.USD),
            expiresAt = DateTime(2016, 1, 31, 23, 59),
            amountBps = 5000L,
            maxAmountCents = 150_00L,
        )
        clock.advance(1, TimeUnit.DAYS)

        refreshCategoryPage(fdRetailer)

        val carousel = fetchBuyFromSamplesCarousel(fdRetailer)
        assertThat(carousel.carouselComponent?.title?.text)
            .isEqualTo("Ready to place a full order with ${brandNotSampledFromUser.name}?")
        assertThat(carousel.carouselComponent?.subTitle?.text)
            .isEqualTo("Get 50% off—up to \$150—and 1 year of free shipping. Expires January 31.")
        assertThat(carousel.carouselComponent?.tiles).hasSize(1)
    }

    @Test
    fun `modern recommender suppresses sample brands carousel via finalAdjustment`() {
        refreshCategoryPage(foodAndBeverageTreatmentRetailer)

        val components = fetchCategoryPageComponents(foodAndBeverageTreatmentRetailer)
        assertThat(components).anyMatch { it.loggingData?.componentName == BUY_FROM_SAMPLES_COMPONENT_NAME }
        assertThat(components).noneMatch { it.loggingData?.componentType == "SAMPLE_REQUEST_CAROUSEL" }
    }

    private fun fetchCategoryPageComponents(retailer: com.faire.layout.users.RetailerUserTester): List<Component> {
        return components(
            browseLayoutHelpers.getSduiCategoryPageViewLayout(
                retailer = retailer,
                pathIdentifier = FOOD_BEVERAGE_PATH_IDENTIFIER,
            ),
        )
    }

    private fun fetchBuyFromSamplesCarousel(retailer: com.faire.layout.users.RetailerUserTester): Component {
        return fetchCategoryPageComponents(retailer)
            .single { it.loggingData?.componentName == BUY_FROM_SAMPLES_COMPONENT_NAME }
    }

    private fun components(viewLayout: ViewLayout): List<Component> = viewLayout.getComponents()
}
