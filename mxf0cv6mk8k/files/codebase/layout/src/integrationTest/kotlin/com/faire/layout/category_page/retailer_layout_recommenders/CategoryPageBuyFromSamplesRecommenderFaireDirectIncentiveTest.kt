package com.faire.layout.category_page.retailer_layout_recommenders

import com.faire.category.CategoryPathIdentifiers.FOOD_BEVERAGE_PATH_IDENTIFIER
import com.faire.common.Token
import com.faire.common.TokenType.SAMPLE_REQUEST
import com.faire.common.TokenType.USER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.layout.OnClickEventNames.CATEGORY_PAGE_BUY_FROM_SAMPLES_CAROUSEL
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.category_page.categoryPage
import com.faire.layout.getComponents
import com.faire.localization.CurrencyLocaleKey
import com.faire.localization.FaireDateFormat
import com.faire.localization.LocaleKey.Companion.FRENCH
import com.faire.localization.MoneyFormatter
import com.faire.samples.SampleRequestEvent
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class CategoryPageBuyFromSamplesRecommenderFaireDirectIncentiveTest : CategoryPageBuyFromSamplesRecommenderTestBase() {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Test
    fun `prospected retailer sees FD incentive if only one brand is featured`() {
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

        val layoutElement = fdRetailer
            .categoryPage(FOOD_BEVERAGE_PATH_IDENTIFIER).layoutElements
            .single { it.onClickEventName == CATEGORY_PAGE_BUY_FROM_SAMPLES_CAROUSEL }
        assertThat(layoutElement).isBuyFromSamplesCarousel(
            size = 1,
            expectedMainText = "Ready to place a full order with ${brandNotSampledFromUser.name}?",
            expectedDescriptionText = "Get 50% off—up to \$150—and 1 year of free shipping. Expires January 31.",
            containsBrandTokens = listOf(brandNotSampledFromUser.token),
            containsProductTokens = listOf(brandNotSampledFromProduct.token),
            retailerToken = fdRetailer.token.id,
        )
    }

    @Test
    fun `prospected retailer sees percentage FD incentive if only one brand is featured`() {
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

        val layoutElement = fdRetailer
            .categoryPage(FOOD_BEVERAGE_PATH_IDENTIFIER).layoutElements
            .single { it.onClickEventName == CATEGORY_PAGE_BUY_FROM_SAMPLES_CAROUSEL }
        assertThat(layoutElement).isBuyFromSamplesCarousel(
            size = 1,
            expectedMainText = "Ready to place a full order with ${brandNotSampledFromUser.name}?",
            expectedDescriptionText = "Get 50% off—up to \$150—and 1 year of free shipping. Expires January 31.",
            containsBrandTokens = listOf(brandNotSampledFromUser.token),
            containsProductTokens = listOf(brandNotSampledFromProduct.token),
            retailerToken = fdRetailer.token.id,
        )
    }

    @Test
    fun `prospected retailer does not see FD incentive if it expires`() {
        testSetupHelper.createBrandSubdomain(brandNotSampledFromUser.token, "brandnotsampledfromsubdomain")
        val fdRetailer = retailerUserTesterFactory.create()
        testSetupHelper.createFaireDirectRelationship(
            brandToken = brandNotSampledFromUser.token,
            retailerToken = fdRetailer.token,
        )
        clock.advance(5, TimeUnit.DAYS)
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

        refreshCategoryPage(fdRetailer)

        assertThat(
            fdRetailer.categoryPage(FOOD_BEVERAGE_PATH_IDENTIFIER)
                .layoutElements.single { it.onClickEventName == CATEGORY_PAGE_BUY_FROM_SAMPLES_CAROUSEL },
        ).isBuyFromSamplesCarousel(
            size = 1,
            expectedMainText = "Ready to place a full order with ${brandNotSampledFromUser.name}?",
            expectedDescriptionText = "Get 50% off—up to $150—and 1 year of free shipping. Expires January 31.",
            containsBrandTokens = listOf(brandNotSampledFromUser.token),
            containsProductTokens = listOf(brandNotSampledFromProduct.token),
            retailerToken = fdRetailer.token.id,
        )

        clock.setNow(clock.currentDateTime().plusMonths(1).withDayOfMonth(1))
        refreshCategoryPage(fdRetailer)

        assertThat(
            fdRetailer.categoryPage(FOOD_BEVERAGE_PATH_IDENTIFIER)
                .layoutElements.single { it.onClickEventName == CATEGORY_PAGE_BUY_FROM_SAMPLES_CAROUSEL },
        ).isBuyFromSamplesCarousel(
            size = 1,
            containsBrandTokens = listOf(brandNotSampledFromUser.token),
            containsProductTokens = listOf(brandNotSampledFromProduct.token),
            retailerToken = fdRetailer.token.id,
        )
    }

    @Test
    fun `prospected retailer sees translated FD incentive if only one brand is featured`() {
        testSetupHelper.createBrandSubdomain(brandNotSampledFromUser.token, "brandnotsampledfromsubdomain")
        val fdRetailer = retailerUserTesterFactory.create()
        fdRetailer.localeKey = FRENCH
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
        val layoutElement = fdRetailer
            .categoryPage(FOOD_BEVERAGE_PATH_IDENTIFIER).layoutElements
            .single { it.onClickEventName == CATEGORY_PAGE_BUY_FROM_SAMPLES_CAROUSEL }

        stringTranslator.localized(FRENCH) {
            assertThat(layoutElement).isBuyFromSamplesCarousel(
                size = 1,
                expectedMainText = get(
                    "layout.recently_sampled_products_homepage_carousel.fd_incentive_main_text",
                    brandNotSampledFromUser.name!!,
                ),
                expectedDescriptionText = get(
                    "layout.recently_sampled_products_homepage_carousel.fd_incentive_description_text.percentage",
                    50.0,
                    moneyFormatter.formatWithLocale(
                        CurrencyLocaleKey.getCurrencyLocaleKeyFor(FRENCH),
                        moneyOf(150_00, CurrencyUnit.USD),
                        showCents = MoneyFormatter.ShowCents.NEVER,
                    ),
                    dateFormatter.formatWithLocale(FRENCH, DateTime(2016, 1, 31, 1, 1), FaireDateFormat.LONG_DATE),
                ),
                containsBrandTokens = listOf(brandNotSampledFromUser.token),
                containsProductTokens = listOf(brandNotSampledFromProduct.token),
                retailerToken = fdRetailer.token.id,
            )
        }
    }

    @Test
    fun `prospected retailer sees translated percentage FD incentive if only one brand is featured`() {
        testSetupHelper.createBrandSubdomain(brandNotSampledFromUser.token, "brandnotsampledfromsubdomain")
        val fdRetailer = retailerUserTesterFactory.create()
        fdRetailer.localeKey = FRENCH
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
        val layoutElement = fdRetailer
            .categoryPage(FOOD_BEVERAGE_PATH_IDENTIFIER).layoutElements
            .single { it.onClickEventName == CATEGORY_PAGE_BUY_FROM_SAMPLES_CAROUSEL }

        stringTranslator.localized(FRENCH) {
            assertThat(layoutElement).isBuyFromSamplesCarousel(
                size = 1,
                expectedMainText = get(
                    "layout.recently_sampled_products_homepage_carousel.fd_incentive_main_text",
                    brandNotSampledFromUser.name!!,
                ),
                expectedDescriptionText = get(
                    "layout.recently_sampled_products_homepage_carousel.fd_incentive_description_text.percentage",
                    50.0,
                    moneyFormatter.formatWithLocale(
                        CurrencyLocaleKey.getCurrencyLocaleKeyFor(FRENCH),
                        moneyOf(150_00, CurrencyUnit.USD),
                        showCents = MoneyFormatter.ShowCents.NEVER,
                    ),
                    dateFormatter.formatWithLocale(FRENCH, DateTime(2016, 1, 31, 1, 1), FaireDateFormat.LONG_DATE),
                ),
                containsBrandTokens = listOf(brandNotSampledFromUser.token),
                containsProductTokens = listOf(brandNotSampledFromProduct.token),
                retailerToken = fdRetailer.token.id,
            )
        }
    }

    @Test
    fun `prospected retailer does not see FD incentive if multiple brands are featured`() {
        testSetupHelper.createBrandSubdomain(brandNotSampledFromUser.token, "brandnotsampledfromsubdomain")
        val fdRetailer = retailerUserTesterFactory.create()
        testSetupHelper.createFaireDirectRelationship(
            brandToken = brandNotSampledFromUser.token,
            retailerToken = fdRetailer.token,
        )
        testSetupHelper.createFaireDirectRelationship(
            brandToken = brandUsers[0].token,
            retailerToken = fdRetailer.token,
        )

        val sr1 = Token.generate<SAMPLE_REQUEST>()
        eventBus.simulatePublish(
            SampleRequestEvent(
                version = 1L,
                token = sr1,
                brandToken = brandNotSampledFromUser.token,
                retailerToken = fdRetailer.token,
                userToken = Token.generate<USER>(),
                createdAt = clock.currentDateTime(),
                updatedAt = clock.currentDateTime(),
                state = SampleRequestEvent.State.DELIVERED,
                deliveredAt = clock.currentDateTime(),
                lovedIt = null,
            ),
        )
        testSetupHelper.createSampleRequestProduct(sr1, brandNotSampledFromProduct.token)
        clock.advance(1, TimeUnit.DAYS)

        val sr2 = Token.generate<SAMPLE_REQUEST>()
        eventBus.simulatePublish(
            SampleRequestEvent(
                version = 1L,
                token = sr2,
                brandToken = brandUsers[0].token,
                retailerToken = fdRetailer.token,
                userToken = Token.generate<USER>(),
                createdAt = clock.currentDateTime(),
                updatedAt = clock.currentDateTime(),
                state = SampleRequestEvent.State.DELIVERED,
                deliveredAt = clock.currentDateTime(),
                lovedIt = null,
            ),
        )
        for (productToken in allBrand0SampledProductTokens) {
            testSetupHelper.createSampleRequestProduct(sr2, productToken)
        }

        clock.advance(1, TimeUnit.DAYS)
        refreshCategoryPage(fdRetailer)

        val layoutElement = fdRetailer
            .categoryPage(FOOD_BEVERAGE_PATH_IDENTIFIER).layoutElements
            .single { it.onClickEventName == CATEGORY_PAGE_BUY_FROM_SAMPLES_CAROUSEL }
        assertThat(layoutElement).isBuyFromSamplesCarousel(
            size = 4,
            containsBrandTokens = listOf(brandNotSampledFromUser.token, brandUsers[0].token),
            containsProductTokens = listOf(brandNotSampledFromProduct.token) + allBrand0SampledProductTokens,
            retailerToken = fdRetailer.token.id,
        )
    }

    @Test
    fun `carousel properly converted to SDUI`() {
        testSetupHelper.createBrandSubdomain(brandNotSampledFromUser.token, "brandnotsampledfromsubdomain")
        val fdRetailer = retailerUserTesterFactory.create()
        testSetupHelper.createFaireDirectRelationship(
            brandToken = brandNotSampledFromUser.token,
            retailerToken = fdRetailer.token,
        )
        testSetupHelper.createFaireDirectRelationship(
            brandToken = brandUsers[0].token,
            retailerToken = fdRetailer.token,
        )

        val sr1 = Token.generate<SAMPLE_REQUEST>()
        eventBus.simulatePublish(
            SampleRequestEvent(
                version = 1L,
                token = sr1,
                brandToken = brandNotSampledFromUser.token,
                retailerToken = fdRetailer.token,
                userToken = Token.generate<USER>(),
                createdAt = clock.currentDateTime(),
                updatedAt = clock.currentDateTime(),
                state = SampleRequestEvent.State.DELIVERED,
                deliveredAt = clock.currentDateTime(),
                lovedIt = null,
            ),
        )
        testSetupHelper.createSampleRequestProduct(sr1, brandNotSampledFromProduct.token)
        clock.advance(1, TimeUnit.DAYS)

        val sr2 = Token.generate<SAMPLE_REQUEST>()
        eventBus.simulatePublish(
            SampleRequestEvent(
                version = 1L,
                token = sr2,
                brandToken = brandUsers[0].token,
                retailerToken = fdRetailer.token,
                userToken = Token.generate<USER>(),
                createdAt = clock.currentDateTime(),
                updatedAt = clock.currentDateTime(),
                state = SampleRequestEvent.State.DELIVERED,
                deliveredAt = clock.currentDateTime(),
                lovedIt = null,
            ),
        )
        for (productToken in allBrand0SampledProductTokens) {
            testSetupHelper.createSampleRequestProduct(sr2, productToken)
        }

        refreshCategoryPage(fdRetailer)

        val layout = browseLayoutHelpers.getSduiCategoryPageViewLayout(
            retailer = fdRetailer,
            pathIdentifier = FOOD_BEVERAGE_PATH_IDENTIFIER,
        ).getComponents()

        with(layout.single { it.loggingData?.componentName == "category_page_buy_from_samples_carousel" }) {
            assertThat(carouselComponent).isNotNull()
            assertThat(carouselComponent?.title?.text).isEqualTo("Products you recently sampled")
            assertThat(carouselComponent?.tiles).hasSize(4)
        }
    }
}
