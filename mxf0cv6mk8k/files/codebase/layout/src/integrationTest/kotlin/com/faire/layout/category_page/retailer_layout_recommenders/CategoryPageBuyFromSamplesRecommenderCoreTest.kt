package com.faire.layout.category_page.retailer_layout_recommenders

import com.faire.category.CategoryPathIdentifiers.FOOD_BEVERAGE_PATH_IDENTIFIER
import com.faire.category.CategoryPathIdentifiers.MEN_PATH_IDENTIFIER
import com.faire.category.CategoryPathIdentifiers.WOMEN_PATH_IDENTIFIER
import com.faire.common.Token
import com.faire.common.TokenType.SAMPLE_REQUEST
import com.faire.common.TokenType.USER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.OnClickEventNames.CATEGORY_PAGE_BUY_FROM_SAMPLES_CAROUSEL
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.category_page.categoryPage
import com.faire.localization.LocaleKey.Companion.FRENCH
import com.faire.proto.data.BrandOrder
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.Product
import com.faire.proto.data.RetailerAudienceInfo
import com.faire.samples.SampleRequestEvent
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class CategoryPageBuyFromSamplesRecommenderCoreTest : CategoryPageBuyFromSamplesRecommenderTestBase() {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Test
    fun `buy from sample brands carousel on category page can have a single item`() {
        val retailer2 = retailerUserTesterFactory.create(
            retailerAudience = RetailerAudienceInfo.RetailerCategory.FOOD_AND_BEVERAGE,
        )
        val sampleRequestToken = Token.generate<SAMPLE_REQUEST>()
        eventBus.simulatePublish(
            SampleRequestEvent(
                version = 1L,
                token = sampleRequestToken,
                brandToken = brandUsers[0].token,
                retailerToken = retailer2.token,
                userToken = Token.generate<USER>(),
                createdAt = clock.currentDateTime(),
                updatedAt = clock.currentDateTime(),
                state = SampleRequestEvent.State.DELIVERED,
                deliveredAt = clock.currentDateTime(),
                lovedIt = null,
            ),
        )
        testSetupHelper.createSampleRequestProduct(sampleRequestToken, sampledProducts.first())

        refreshCategoryPage(retailer2)

        assertThat(
            retailer2.categoryPage(FOOD_BEVERAGE_PATH_IDENTIFIER)
                .layoutElements.single { it.onClickEventName == CATEGORY_PAGE_BUY_FROM_SAMPLES_CAROUSEL },
        ).isBuyFromSamplesCarousel(
            size = 1,
            containsBrandTokens = listOf(brandUsers[0].token),
            containsProductTokens = listOf(sampledProducts.first()),
            retailerToken = retailer2.token.id,
        )
    }

    @Test
    fun `show category page buy from samples carousel only on Food & Drink C1s`() {
        refreshCategoryPage(foodAndBeverageTreatmentRetailer)

        assertThat(
            foodAndBeverageTreatmentRetailer
                .categoryPage(FOOD_BEVERAGE_PATH_IDENTIFIER).layoutElements,
        ).anyMatch { it.onClickEventName == CATEGORY_PAGE_BUY_FROM_SAMPLES_CAROUSEL }

        assertThat(
            foodAndBeverageTreatmentRetailer
                .categoryPage(WOMEN_PATH_IDENTIFIER).layoutElements,
        ).noneMatch { it.onClickEventName == CATEGORY_PAGE_BUY_FROM_SAMPLES_CAROUSEL }
        assertThat(
            foodAndBeverageTreatmentRetailer
                .categoryPage(MEN_PATH_IDENTIFIER).layoutElements,
        ).noneMatch { it.onClickEventName == CATEGORY_PAGE_BUY_FROM_SAMPLES_CAROUSEL }
        assertThat(foodAndBeverageTreatmentRetailer.categoryPage("food_drink|baking").layoutElements)
            .noneMatch { it.onClickEventName == CATEGORY_PAGE_BUY_FROM_SAMPLES_CAROUSEL }
        assertThat(foodAndBeverageTreatmentRetailer.categoryPage("food_drink|baking|cake_decorations").layoutElements)
            .noneMatch { it.onClickEventName == CATEGORY_PAGE_BUY_FROM_SAMPLES_CAROUSEL }
        assertThat(foodAndBeverageTreatmentRetailer.categoryPage("food_drink|beverages").layoutElements)
            .noneMatch { it.onClickEventName == CATEGORY_PAGE_BUY_FROM_SAMPLES_CAROUSEL }
        assertThat(
            foodAndBeverageTreatmentRetailer
                .categoryPage("food_drink|beverages|cocktail_mixes_elixirs").layoutElements,
        ).noneMatch { it.onClickEventName == CATEGORY_PAGE_BUY_FROM_SAMPLES_CAROUSEL }
    }

    @Test
    fun `category page buy from samples carousel field validation`() {
        val retailer = foodAndBeverageTreatmentRetailer
        refreshCategoryPage(retailer)

        assertThat(
            retailer.categoryPage(FOOD_BEVERAGE_PATH_IDENTIFIER)
                .layoutElements.single { it.onClickEventName == CATEGORY_PAGE_BUY_FROM_SAMPLES_CAROUSEL },
        ).isBuyFromSamplesCarousel(
            containsBrandTokens = sampledBrands,
            containsProductTokens = sampledProducts,
            retailerToken = retailer.token.id,
        )

        actionScopedRequestInformationProvider.asMobileClient(appVersion = "23.7.0") {
            assertThat(
                retailer.categoryPage(FOOD_BEVERAGE_PATH_IDENTIFIER)
                    .layoutElements.single { it.onClickEventName == CATEGORY_PAGE_BUY_FROM_SAMPLES_CAROUSEL },
            ).isBuyFromSamplesCarousel(
                isApp = true,
                containsBrandTokens = sampledBrands,
                containsProductTokens = sampledProducts,
                retailerToken = retailer.token.id,
            )
        }
    }

    @Test
    fun `buy from sample brands carousel on category page populates correctly - translated`() {
        foodAndBeverageTreatmentRetailer.localeKey = FRENCH
        val mainText = stringTranslator.get(
            FRENCH,
            "layout.recently_sampled_products_homepage_carousel.main_text",
        )

        refreshCategoryPage(foodAndBeverageTreatmentRetailer)

        assertThat(
            foodAndBeverageTreatmentRetailer
                .categoryPage(FOOD_BEVERAGE_PATH_IDENTIFIER)
                .layoutElements.single { it.onClickEventName == CATEGORY_PAGE_BUY_FROM_SAMPLES_CAROUSEL },
        ).isBuyFromSamplesCarousel(
            expectedMainText = mainText,
            containsBrandTokens = sampledBrands,
            containsProductTokens = sampledProducts,
            retailerToken = foodAndBeverageTreatmentRetailer.token.id,
        )

        actionScopedRequestInformationProvider.asMobileClient(appVersion = "23.7.0") {
            assertThat(
                foodAndBeverageTreatmentRetailer
                    .categoryPage(FOOD_BEVERAGE_PATH_IDENTIFIER)
                    .layoutElements.single { it.onClickEventName == CATEGORY_PAGE_BUY_FROM_SAMPLES_CAROUSEL },
            ).isBuyFromSamplesCarousel(
                isApp = true,
                expectedMainText = mainText,
                containsBrandTokens = sampledBrands,
                containsProductTokens = sampledProducts,
                retailerToken = foodAndBeverageTreatmentRetailer.token.id,
            )
        }
    }

    @Test
    fun `buy from sample brands carousel on category page populates with only delivered samples`() {
        val sampleRequestToken = Token.generate<SAMPLE_REQUEST>()
        eventBus.simulatePublish(
            SampleRequestEvent(
                version = 1L,
                token = sampleRequestToken,
                brandToken = brandNotSampledFromUser.token,
                retailerToken = foodAndBeverageTreatmentRetailer.token,
                userToken = Token.generate<USER>(),
                createdAt = clock.currentDateTime(),
                updatedAt = clock.currentDateTime(),
                state = SampleRequestEvent.State.NEW,
                deliveredAt = null,
                lovedIt = null,
            ),
        )
        testSetupHelper.createSampleRequestProduct(sampleRequestToken, brandNotSampledFromProduct.token)

        refreshCategoryPage(foodAndBeverageTreatmentRetailer)
        assertThat(
            foodAndBeverageTreatmentRetailer
                .categoryPage(FOOD_BEVERAGE_PATH_IDENTIFIER)
                .layoutElements.single { it.onClickEventName == CATEGORY_PAGE_BUY_FROM_SAMPLES_CAROUSEL },
        ).isBuyFromSamplesCarousel(
            containsBrandTokens = sampledBrands,
            containsProductTokens = sampledProducts,
            retailerToken = foodAndBeverageTreatmentRetailer.token.id,
        )
    }

    @Test
    fun `buy from sample brands carousel on category page populates with only delivered samples - delivered`() {
        val sampleRequestToken = Token.generate<SAMPLE_REQUEST>()
        eventBus.simulatePublish(
            SampleRequestEvent(
                version = 1L,
                token = sampleRequestToken,
                brandToken = brandNotSampledFromUser.token,
                retailerToken = foodAndBeverageTreatmentRetailer.token,
                userToken = Token.generate<USER>(),
                createdAt = clock.currentDateTime(),
                updatedAt = clock.currentDateTime(),
                state = SampleRequestEvent.State.DELIVERED,
                deliveredAt = clock.currentDateTime(),
                lovedIt = null,
            ),
        )
        testSetupHelper.createSampleRequestProduct(sampleRequestToken, brandNotSampledFromProduct.token)

        refreshCategoryPage(foodAndBeverageTreatmentRetailer)

        assertThat(
            foodAndBeverageTreatmentRetailer
                .categoryPage(FOOD_BEVERAGE_PATH_IDENTIFIER)
                .layoutElements.single { it.onClickEventName == CATEGORY_PAGE_BUY_FROM_SAMPLES_CAROUSEL },
        ).isBuyFromSamplesCarousel(
            size = 5,
            containsProductTokens = sampledProducts + brandNotSampledFromProduct.token,
            containsBrandTokens = sampledBrands + brandNotSampledFromUser.token,
            retailerToken = foodAndBeverageTreatmentRetailer.token.id,
        )
    }

    @Test
    fun `buy from sample brands carousel on category page populates with only published products`() {
        testSetupHelper.updateProduct(sampledProduct.token) { event ->
            event.copy(lifecycleState = Product.LifecycleState.UNPUBLISHED)
        }

        refreshCategoryPage(foodAndBeverageTreatmentRetailer)

        assertThat(
            foodAndBeverageTreatmentRetailer
                .categoryPage(FOOD_BEVERAGE_PATH_IDENTIFIER)
                .layoutElements.single { it.onClickEventName == CATEGORY_PAGE_BUY_FROM_SAMPLES_CAROUSEL },
        ).isBuyFromSamplesCarousel(
            size = 3,
            containsBrandTokens = sampledBrands,
            containsProductTokens = sampledProducts.filter { it != sampledProduct.token },
            retailerToken = foodAndBeverageTreatmentRetailer.token.id,
        )
    }

    @Test
    fun `buy from sample brands carousel on category page populates with only published products - in updateOrRemove`() {
        refreshCategoryPage(foodAndBeverageTreatmentRetailer)
        testSetupHelper.updateProduct(sampledProduct.token) { event ->
            event.copy(lifecycleState = Product.LifecycleState.UNPUBLISHED)
        }

        assertThat(
            foodAndBeverageTreatmentRetailer
                .categoryPage(FOOD_BEVERAGE_PATH_IDENTIFIER)
                .layoutElements.single { it.onClickEventName == CATEGORY_PAGE_BUY_FROM_SAMPLES_CAROUSEL },
        ).isBuyFromSamplesCarousel(
            size = 3,
            containsBrandTokens = sampledBrands,
            containsProductTokens = sampledProducts.filter { it != sampledProduct.token },
            retailerToken = foodAndBeverageTreatmentRetailer.token.id,
        )
    }

    @Test
    fun `buy from sample brands carousel on category page populates with only non-disliked samples `() {
        eventBus.simulatePublish(
            SampleRequestEvent(
                version = 2L,
                token = deliveredSampleRequestFromTestRetailerToBrand2Token,
                brandToken = brandUsers[1].token,
                retailerToken = foodAndBeverageTreatmentRetailer.token,
                userToken = Token.generate<USER>(),
                createdAt = clock.currentDateTime(),
                updatedAt = clock.currentDateTime(),
                state = SampleRequestEvent.State.DELIVERED,
                deliveredAt = clock.currentDateTime(),
                lovedIt = false,
            ),
        )

        refreshCategoryPage(foodAndBeverageTreatmentRetailer)

        assertThat(
            foodAndBeverageTreatmentRetailer
                .categoryPage(FOOD_BEVERAGE_PATH_IDENTIFIER)
                .layoutElements.single { it.onClickEventName == CATEGORY_PAGE_BUY_FROM_SAMPLES_CAROUSEL },
        ).isBuyFromSamplesCarousel(
            size = 3,
            containsBrandTokens = sampledBrands.filter { it != brandUsers[1].token },
            containsProductTokens = sampledProducts.filter { it != sampledBrand1ProductToken },
            retailerToken = foodAndBeverageTreatmentRetailer.token.id,
        )
    }

    @Test
    fun `buy from sample brands carousel on category page populates with only non-disliked samples - like sample`() {
        eventBus.simulatePublish(
            SampleRequestEvent(
                version = 2L,
                token = deliveredSampleRequestFromTestRetailerToBrand2Token,
                brandToken = brandUsers[1].token,
                retailerToken = foodAndBeverageTreatmentRetailer.token,
                userToken = Token.generate<USER>(),
                createdAt = clock.currentDateTime(),
                updatedAt = clock.currentDateTime(),
                state = SampleRequestEvent.State.DELIVERED,
                deliveredAt = clock.currentDateTime(),
                lovedIt = true,
            ),
        )

        refreshCategoryPage(foodAndBeverageTreatmentRetailer)

        assertThat(
            foodAndBeverageTreatmentRetailer
                .categoryPage(FOOD_BEVERAGE_PATH_IDENTIFIER)
                .layoutElements.single { it.onClickEventName == CATEGORY_PAGE_BUY_FROM_SAMPLES_CAROUSEL },
        ).isBuyFromSamplesCarousel(
            containsBrandTokens = sampledBrands,
            containsProductTokens = sampledProducts,
            retailerToken = foodAndBeverageTreatmentRetailer.token.id,
        )
    }

    @Test
    fun `buy from sample brands carousel on homepage populates with only delivered samples without an order`() {
        val sampleRequestToken = Token.generate<SAMPLE_REQUEST>()
        eventBus.simulatePublish(
            SampleRequestEvent(
                version = 1L,
                token = sampleRequestToken,
                brandToken = brandNotSampledFromUser.token,
                retailerToken = foodAndBeverageTreatmentRetailer.token,
                userToken = Token.generate<USER>(),
                createdAt = clock.currentDateTime(),
                updatedAt = clock.currentDateTime(),
                state = SampleRequestEvent.State.DELIVERED,
                deliveredAt = clock.currentDateTime(),
                lovedIt = null,
            ),
        )
        testSetupHelper.createSampleRequestProduct(sampleRequestToken, brandNotSampledFromProduct.token)

        testSetupHelper.createBrandOrder(
            retailerToken = foodAndBeverageTreatmentRetailer.token,
            brandToken = brandNotSampledFromUser.token,
            state = BrandOrder.State.DELIVERED,
        )
        clock.advance(1, TimeUnit.HOURS)
        refreshCategoryPage(foodAndBeverageTreatmentRetailer)

        assertThat(
            foodAndBeverageTreatmentRetailer
                .categoryPage(FOOD_BEVERAGE_PATH_IDENTIFIER)
                .layoutElements.single { it.onClickEventName == CATEGORY_PAGE_BUY_FROM_SAMPLES_CAROUSEL },
        ).isBuyFromSamplesCarousel(
            containsBrandTokens = sampledBrands,
            containsProductTokens = sampledProducts,
            retailerToken = foodAndBeverageTreatmentRetailer.token.id,
        )
    }

    @Test
    fun `buy from sample brands carousel on homepage populates with only delivered samples without an order - filters in removeOrUpdate`() {
        val sampleRequestToken = Token.generate<SAMPLE_REQUEST>()
        eventBus.simulatePublish(
            SampleRequestEvent(
                version = 1L,
                token = sampleRequestToken,
                brandToken = brandNotSampledFromUser.token,
                retailerToken = foodAndBeverageTreatmentRetailer.token,
                userToken = Token.generate<USER>(),
                createdAt = clock.currentDateTime(),
                updatedAt = clock.currentDateTime(),
                state = SampleRequestEvent.State.DELIVERED,
                deliveredAt = clock.currentDateTime(),
                lovedIt = null,
            ),
        )
        testSetupHelper.createSampleRequestProduct(sampleRequestToken, brandNotSampledFromProduct.token)

        refreshCategoryPage(foodAndBeverageTreatmentRetailer)
        assertThat(
            foodAndBeverageTreatmentRetailer
                .categoryPage(FOOD_BEVERAGE_PATH_IDENTIFIER)
                .layoutElements.single { it.onClickEventName == CATEGORY_PAGE_BUY_FROM_SAMPLES_CAROUSEL },
        ).isBuyFromSamplesCarousel(
            containsBrandTokens = sampledBrands + brandNotSampledFromUser.token,
            containsProductTokens = sampledProducts + brandNotSampledFromProduct.token,
            retailerToken = foodAndBeverageTreatmentRetailer.token.id,
            size = 5,
        )
        testSetupHelper.createBrandOrder(
            retailerToken = foodAndBeverageTreatmentRetailer.token,
            brandToken = brandNotSampledFromUser.token,
            state = BrandOrder.State.DELIVERED,
        )
        clock.advance(1, TimeUnit.HOURS)

        assertThat(
            foodAndBeverageTreatmentRetailer
                .categoryPage(FOOD_BEVERAGE_PATH_IDENTIFIER)
                .layoutElements.single { it.onClickEventName == CATEGORY_PAGE_BUY_FROM_SAMPLES_CAROUSEL },
        ).isBuyFromSamplesCarousel(
            containsBrandTokens = sampledBrands,
            containsProductTokens = sampledProducts,
            retailerToken = foodAndBeverageTreatmentRetailer.token.id,
        )
    }

    @Test
    fun `buy from sample brands carousel on category page populates with only delivered samples in the last 30 days`() {
        clock.advance(30, TimeUnit.DAYS)
        refreshCategoryPage(foodAndBeverageTreatmentRetailer)
        assertThat(
            foodAndBeverageTreatmentRetailer
                .categoryPage(FOOD_BEVERAGE_PATH_IDENTIFIER).layoutElements,
        ).anyMatch { it.onClickEventName == CATEGORY_PAGE_BUY_FROM_SAMPLES_CAROUSEL }
    }

    @Test
    fun `buy from sample brands carousel on category page populates with only delivered samples in the last 30 days - over 30`() {
        clock.advance(31, TimeUnit.DAYS)
        refreshCategoryPage(foodAndBeverageTreatmentRetailer)
        assertThat(
            foodAndBeverageTreatmentRetailer
                .categoryPage(FOOD_BEVERAGE_PATH_IDENTIFIER).layoutElements,
        ).noneMatch { it.onClickEventName == CATEGORY_PAGE_BUY_FROM_SAMPLES_CAROUSEL }
    }

    @Test
    fun `sample brands carousel not returned when buy from samples carousel is`() {
        refreshCategoryPage(foodAndBeverageTreatmentRetailer)
        assertThat(
            foodAndBeverageTreatmentRetailer
                .categoryPage(FOOD_BEVERAGE_PATH_IDENTIFIER).layoutElements,
        ).anyMatch { it.onClickEventName == CATEGORY_PAGE_BUY_FROM_SAMPLES_CAROUSEL }
        assertThat(
            foodAndBeverageTreatmentRetailer
                .categoryPage(FOOD_BEVERAGE_PATH_IDENTIFIER).layoutElements,
        ).noneMatch { it.type == LayoutElement.Type.SAMPLE_REQUEST_CAROUSEL }
    }

    @Test
    fun `sample brands carousel is returned when buy from samples carousel is removed in updateOrRemoveElement`() {
        testSetupHelper.updateShopPreferencesAllowsSampleRequests(
            brandToken = brandUsers[0].token,
            allowsSampleRequests = true,
        )
        testSetupHelper.updateShopPreferencesAllowsSampleRequests(
            brandToken = brandUsers[1].token,
            allowsSampleRequests = true,
        )
        refreshCategoryPage(foodAndBeverageTreatmentRetailer)
        assertLayoutElementGeneratedForRetailer(foodAndBeverageTreatmentRetailer, expected = true)
        testSetupHelper.createBrandOrder(
            retailerToken = foodAndBeverageTreatmentRetailer.token,
            brandToken = brandUsers[0].token,
            state = BrandOrder.State.DELIVERED,
        )
        testSetupHelper.createBrandOrder(
            retailerToken = foodAndBeverageTreatmentRetailer.token,
            brandToken = brandUsers[1].token,
            state = BrandOrder.State.DELIVERED,
        )
        clock.advance(1, TimeUnit.HOURS)
        refreshCategoryPage(foodAndBeverageTreatmentRetailer)
        assertThat(
            foodAndBeverageTreatmentRetailer
                .categoryPage(FOOD_BEVERAGE_PATH_IDENTIFIER).layoutElements,
        ).noneMatch { it.onClickEventName == CATEGORY_PAGE_BUY_FROM_SAMPLES_CAROUSEL }
        assertThat(
            foodAndBeverageTreatmentRetailer
                .categoryPage(FOOD_BEVERAGE_PATH_IDENTIFIER).layoutElements,
        ).anyMatch { it.type == LayoutElement.Type.SAMPLE_REQUEST_CAROUSEL }
    }
}
