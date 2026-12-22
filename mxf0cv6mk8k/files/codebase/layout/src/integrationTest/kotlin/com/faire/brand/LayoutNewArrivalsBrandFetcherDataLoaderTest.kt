package com.faire.brand

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.proto.brand.featured_new_arrivals.FaireDirectAdoptionExperience.Experience.ELIGIBLE_FOR_INCENTIVE
import com.faire.proto.brand.onboarding.BrandFirstYearValueClassification
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit.DAYS

@MiskTest(startService = true)
@TagProductArea(ProductArea.SEARCH)
internal class LayoutNewArrivalsBrandFetcherDataLoaderTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var newArrivalsBrandFetcher: NewArrivalsBrandFetcher

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Test
    fun `new arrivals eligibility uses featured at date for featured new arrival brands`() {
        val featuredBrandToken = testSetupHelper.createBrand().token
        serviceEventFixture.createBrandAccount(
            brandAccountToken = Token.generate(),
            brandToken = featuredBrandToken,
            featuredNewArrivalsStartAt = clock.currentDateTime(),
            estimatedSkuCount = null,
            fdAdoptionExperience = null,
            fdAdoptionIncentiveCompletedAt = null,
        )

        val oldFeaturedBrandToken = testSetupHelper.createBrand().token
        serviceEventFixture.createBrandAccount(
            brandAccountToken = Token.generate(),
            brandToken = oldFeaturedBrandToken,
            featuredNewArrivalsStartAt = clock.currentDateTime().minusDays(1),
            estimatedSkuCount = null,
            fdAdoptionExperience = null,
            fdAdoptionIncentiveCompletedAt = null,
        )

        val notFeaturedBrandToken = testSetupHelper.createBrand().token
        serviceEventFixture.createBrandAccount(
            brandAccountToken = Token.generate(),
            brandToken = notFeaturedBrandToken,
            featuredNewArrivalsStartAt = null,
            estimatedSkuCount = null,
            fdAdoptionExperience = null,
            fdAdoptionIncentiveCompletedAt = null,
        )

        clock.advance(20, DAYS) // both featured brands are fetched at day 20
        assertNewArrivalBrandTokens(featuredBrandToken, oldFeaturedBrandToken)

        clock.advance(1, DAYS) // older featured brand ages out on day 21
        assertNewArrivalBrandTokens(featuredBrandToken)

        clock.advance(1, DAYS) // both featured brands have aged out on day 22
        assertNoNewArrivalBrandTokens()
    }

    @Test
    fun `new arrivals eligibility uses FD incentive completed at date for featured new arrival brands`() {
        val featuredWithIncentiveBrandToken = testSetupHelper.createBrand().token
        serviceEventFixture.createBrandAccount(
            brandAccountToken = Token.generate(),
            brandToken = featuredWithIncentiveBrandToken,
            featuredNewArrivalsStartAt = clock.currentDateTime(),
            estimatedSkuCount = null,
            fdAdoptionExperience = ELIGIBLE_FOR_INCENTIVE,
            fdAdoptionIncentiveCompletedAt = clock.currentDateTime(),
        )

        val featuredWithoutIncentiveBrandToken = testSetupHelper.createBrand().token
        serviceEventFixture.createBrandAccount(
            brandAccountToken = Token.generate(),
            brandToken = featuredWithoutIncentiveBrandToken,
            featuredNewArrivalsStartAt = clock.currentDateTime(),
            estimatedSkuCount = null,
            fdAdoptionExperience = ELIGIBLE_FOR_INCENTIVE,
            fdAdoptionIncentiveCompletedAt = null,
        )

        val notFeaturedWithIncentiveBrandToken = testSetupHelper.createBrand().token
        serviceEventFixture.createBrandAccount(
            brandAccountToken = Token.generate(),
            brandToken = notFeaturedWithIncentiveBrandToken,
            featuredNewArrivalsStartAt = null,
            estimatedSkuCount = null,
            fdAdoptionExperience = ELIGIBLE_FOR_INCENTIVE,
            fdAdoptionIncentiveCompletedAt = clock.currentDateTime(),
        )

        clock.advance(7, DAYS)
        assertNewArrivalBrandTokens(
            featuredWithIncentiveBrandToken, // featured for 21 + 7 days
            featuredWithoutIncentiveBrandToken, // featured for 21 days
            notFeaturedWithIncentiveBrandToken, // featured for 7 days
        )

        clock.advance(1, DAYS) // 8 days passed
        assertNewArrivalBrandTokens(
            featuredWithIncentiveBrandToken, // featured for 21 + 7 days
            featuredWithoutIncentiveBrandToken, // featured for 21 days
        )

        clock.advance(14, DAYS) // 22 days passed
        assertNewArrivalBrandTokens(
            featuredWithIncentiveBrandToken, // featured for 21 + 7 days
        )

        clock.advance(7, DAYS) // 29 days passed
        assertNoNewArrivalBrandTokens()
    }

    @Test
    fun `low FYV brands use 10-day window`() {
        val lowFyvBrandToken = testSetupHelper.createBrand().token
        testSetupHelper.createBrandFirstYearValueClassification(lowFyvBrandToken, BrandFirstYearValueClassification.LOW)
        serviceEventFixture.createBrandAccount(
            brandAccountToken = Token.generate(),
            brandToken = lowFyvBrandToken,
            featuredNewArrivalsStartAt = clock.currentDateTime(),
            estimatedSkuCount = null,
            fdAdoptionExperience = null,
            fdAdoptionIncentiveCompletedAt = null,
        )

        clock.advance(9, DAYS) // brand is still featured at day 9
        assertNewArrivalBrandTokens(lowFyvBrandToken)

        clock.advance(1, DAYS) // brand is still featured at day 10
        assertNewArrivalBrandTokens(lowFyvBrandToken)

        clock.advance(1, DAYS) // brand ages out at day 11
        assertNoNewArrivalBrandTokens()
    }

    @Test
    fun `standard FYV brands use 21-day window`() {
        val standardFyvBrandToken = testSetupHelper.createBrand().token
        testSetupHelper.createBrandFirstYearValueClassification(standardFyvBrandToken, BrandFirstYearValueClassification.STANDARD)
        serviceEventFixture.createBrandAccount(
            brandAccountToken = Token.generate(),
            brandToken = standardFyvBrandToken,
            featuredNewArrivalsStartAt = clock.currentDateTime(),
            estimatedSkuCount = null,
            fdAdoptionExperience = null,
            fdAdoptionIncentiveCompletedAt = null,
        )

        clock.advance(20, DAYS) // brand is still featured at day 20
        assertNewArrivalBrandTokens(standardFyvBrandToken)

        clock.advance(1, DAYS) // brand is still featured at day 21
        assertNewArrivalBrandTokens(standardFyvBrandToken)

        clock.advance(1, DAYS) // brand ages out at day 22
        assertNoNewArrivalBrandTokens()
    }

    @Test
    fun `mixed FYV classifications use different windows`() {
        val lowFyvBrandToken = testSetupHelper.createBrand().token
        testSetupHelper.createBrandFirstYearValueClassification(lowFyvBrandToken, BrandFirstYearValueClassification.LOW)
        serviceEventFixture.createBrandAccount(
            brandAccountToken = Token.generate(),
            brandToken = lowFyvBrandToken,
            featuredNewArrivalsStartAt = clock.currentDateTime(),
            estimatedSkuCount = null,
            fdAdoptionExperience = null,
            fdAdoptionIncentiveCompletedAt = null,
        )

        val standardFyvBrandToken = testSetupHelper.createBrand().token
        testSetupHelper.createBrandFirstYearValueClassification(standardFyvBrandToken, BrandFirstYearValueClassification.STANDARD)
        serviceEventFixture.createBrandAccount(
            brandAccountToken = Token.generate(),
            brandToken = standardFyvBrandToken,
            featuredNewArrivalsStartAt = clock.currentDateTime(),
            estimatedSkuCount = null,
            fdAdoptionExperience = null,
            fdAdoptionIncentiveCompletedAt = null,
        )

        clock.advance(9, DAYS) // both brands are featured at day 9
        assertNewArrivalBrandTokens(lowFyvBrandToken, standardFyvBrandToken)

        clock.advance(1, DAYS) // both brands are featured at day 10
        assertNewArrivalBrandTokens(lowFyvBrandToken, standardFyvBrandToken)

        clock.advance(1, DAYS) // low FYV brand ages out at day 11
        assertNewArrivalBrandTokens(standardFyvBrandToken)

        clock.advance(11, DAYS) // standard FYV brand ages out at day 22
        assertNoNewArrivalBrandTokens()
    }

    private fun assertNewArrivalBrandTokens(vararg brandTokens: Token<BRAND>) {
        assertThat(newArrivalsBrandFetcher.getNewArrivalBrands())
            .containsExactlyInAnyOrderElementsOf(brandTokens.toList())
    }

    private fun assertNoNewArrivalBrandTokens() {
        assertThat(newArrivalsBrandFetcher.getNewArrivalBrands()).isEmpty()
    }
}
