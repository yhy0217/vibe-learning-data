package com.faire.brands

import com.faire.brand.NewArrivalsBrandFetcher
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.proto.brand.featured_new_arrivals.FaireDirectAdoptionExperience.Experience.ELIGIBLE_FOR_INCENTIVE
import com.faire.proto.brand.onboarding.BrandFirstYearValueClassification
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit.DAYS

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class CartsNewArrivalsBrandFetcherDataLoaderTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var newArrivalsBrandFetcherDataLoader: NewArrivalsBrandFetcher.DataLoader

    private val newArrivalsWindow = NewArrivalsBrandFetcher.DataLoader.NewArrivalsWindow(
        featuredNewArrivalsDuration = NewArrivalsBrandFetcher.FEATURED_NEW_ARRIVALS_DURATION,
        featuredNewArrivalsDurationLowFYV = NewArrivalsBrandFetcher.FEATURED_NEW_ARRIVALS_DURATION_LOW_FYV,
        fdAdoptionIncentiveDuration = NewArrivalsBrandFetcher.FD_INCENTIVE_REWARD_DURATION,
    )

    @Test
    fun `new arrivals eligibility uses featured at date for featured new arrival brands`() {
        val featuredBrandToken = testSetupHelper.createBrand().token
        testSetupHelper.createBrandAccount(
            brandToken = featuredBrandToken,
            featuredNewArrivalsStartAt = clock.currentDateTime(),
        )

        val oldFeaturedBrandToken = testSetupHelper.createBrand().token
        testSetupHelper.createBrandAccount(
            brandToken = oldFeaturedBrandToken,
            featuredNewArrivalsStartAt = clock.currentDateTime().minusDays(1),
        )

        val notFeaturedBrandToken = testSetupHelper.createBrand().token
        testSetupHelper.createBrandAccount(
            brandToken = notFeaturedBrandToken,
            featuredNewArrivalsStartAt = null,
        )

        clock.advance(20, DAYS)
        assertNewArrivalBrandTokens(featuredBrandToken, oldFeaturedBrandToken)

        clock.advance(1, DAYS)
        assertNewArrivalBrandTokens(featuredBrandToken)

        clock.advance(1, DAYS)
        assertNoNewArrivalBrandTokens()
    }

    @Test
    fun `new arrivals eligibility uses FD incentive completed at date for featured new arrival brands`() {
        val featuredWithIncentiveBrandToken = testSetupHelper.createBrand().token
        testSetupHelper.createBrandAccount(
            brandToken = featuredWithIncentiveBrandToken,
            featuredNewArrivalsStartAt = clock.currentDateTime(),
            fdAdoptionExperience = ELIGIBLE_FOR_INCENTIVE,
            fdAdoptionIncentiveCompletedAt = clock.currentDateTime(),
        )

        val featuredWithoutIncentiveBrandToken = testSetupHelper.createBrand().token
        testSetupHelper.createBrandAccount(
            brandToken = featuredWithoutIncentiveBrandToken,
            featuredNewArrivalsStartAt = clock.currentDateTime(),
            fdAdoptionExperience = ELIGIBLE_FOR_INCENTIVE,
            fdAdoptionIncentiveCompletedAt = null,
        )

        val notFeaturedWithIncentiveBrandToken = testSetupHelper.createBrand().token
        testSetupHelper.createBrandAccount(
            brandToken = notFeaturedWithIncentiveBrandToken,
            featuredNewArrivalsStartAt = null,
            fdAdoptionExperience = ELIGIBLE_FOR_INCENTIVE,
            fdAdoptionIncentiveCompletedAt = clock.currentDateTime(),
        )

        clock.advance(7, DAYS)
        assertNewArrivalBrandTokens(
            featuredWithIncentiveBrandToken,
            featuredWithoutIncentiveBrandToken,
            notFeaturedWithIncentiveBrandToken,
        )

        clock.advance(1, DAYS)
        assertNewArrivalBrandTokens(
            featuredWithIncentiveBrandToken,
            featuredWithoutIncentiveBrandToken,
        )

        clock.advance(14, DAYS)
        assertNewArrivalBrandTokens(featuredWithIncentiveBrandToken)

        clock.advance(7, DAYS)
        assertNoNewArrivalBrandTokens()
    }

    @Test
    fun `low FYV brands use 10-day window`() {
        val lowFyvBrandToken = testSetupHelper.createBrand().token
        testSetupHelper.createBrandFirstYearValueClassification(lowFyvBrandToken, BrandFirstYearValueClassification.LOW)
        testSetupHelper.createBrandAccount(
            brandToken = lowFyvBrandToken,
            featuredNewArrivalsStartAt = clock.currentDateTime(),
        )

        clock.advance(9, DAYS)
        assertNewArrivalBrandTokens(lowFyvBrandToken)

        clock.advance(1, DAYS)
        assertNewArrivalBrandTokens(lowFyvBrandToken)

        clock.advance(1, DAYS)
        assertNoNewArrivalBrandTokens()
    }

    @Test
    fun `standard FYV brands use 21-day window`() {
        val standardFyvBrandToken = testSetupHelper.createBrand().token
        testSetupHelper.createBrandFirstYearValueClassification(
            standardFyvBrandToken,
            BrandFirstYearValueClassification.STANDARD,
        )
        testSetupHelper.createBrandAccount(
            brandToken = standardFyvBrandToken,
            featuredNewArrivalsStartAt = clock.currentDateTime(),
        )

        clock.advance(20, DAYS)
        assertNewArrivalBrandTokens(standardFyvBrandToken)

        clock.advance(1, DAYS)
        assertNewArrivalBrandTokens(standardFyvBrandToken)

        clock.advance(1, DAYS)
        assertNoNewArrivalBrandTokens()
    }

    @Test
    fun `mixed FYV classifications use different windows`() {
        val lowFyvBrandToken = testSetupHelper.createBrand().token
        testSetupHelper.createBrandFirstYearValueClassification(lowFyvBrandToken, BrandFirstYearValueClassification.LOW)
        testSetupHelper.createBrandAccount(
            brandToken = lowFyvBrandToken,
            featuredNewArrivalsStartAt = clock.currentDateTime(),
        )

        val standardFyvBrandToken = testSetupHelper.createBrand().token
        testSetupHelper.createBrandFirstYearValueClassification(
            standardFyvBrandToken,
            BrandFirstYearValueClassification.STANDARD,
        )
        testSetupHelper.createBrandAccount(
            brandToken = standardFyvBrandToken,
            featuredNewArrivalsStartAt = clock.currentDateTime(),
        )

        clock.advance(9, DAYS)
        assertNewArrivalBrandTokens(lowFyvBrandToken, standardFyvBrandToken)

        clock.advance(1, DAYS)
        assertNewArrivalBrandTokens(lowFyvBrandToken, standardFyvBrandToken)

        clock.advance(1, DAYS)
        assertNewArrivalBrandTokens(standardFyvBrandToken)

        clock.advance(11, DAYS)
        assertNoNewArrivalBrandTokens()
    }

    private fun assertNewArrivalBrandTokens(vararg brandTokens: Token<BRAND>) {
        val result = newArrivalsBrandFetcherDataLoader.loadNewArrivals(setOf(newArrivalsWindow))
        assertThat(result.values.single())
            .containsExactlyInAnyOrderElementsOf(brandTokens.toList())
    }

    private fun assertNoNewArrivalBrandTokens() {
        val result = newArrivalsBrandFetcherDataLoader.loadNewArrivals(setOf(newArrivalsWindow))
        assertThat(result.values.single()).isEmpty()
    }
}
