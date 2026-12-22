package com.faire.layout_compiler.brand_tiles

import com.faire.address.Country
import com.faire.address.RetailerRegions
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.layout.MembershipTestUtils
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.TestSetupHelper.Companion.SIMPLE_MEMBERSHIP
import com.faire.layout.persistence.BrandQueries
import com.faire.layout.users.RetailerUserTester
import com.faire.layout_compiler.ComponentDisplayPage
import com.faire.layout_compiler.brand_tiles.producers.LayoutBrandTileAdapter
import com.faire.persistence.Transactor
import com.faire.proto.common.PromotionalEventType
import com.faire.proto.data.Brand
import com.faire.proto.data.BrandDiscount
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.data.BrandTile
import com.faire.proto.data.FreeShippingInformation
import com.faire.proto.data.FulfilledByFaireStatusType
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.Membership
import com.faire.proto.data.Offer
import com.faire.proto.layout.LayoutBrand
import com.faire.retailers.insider.InsiderCoreSetting.AVAILABLE_MEMBERSHIP_OPTIONS
import com.faire.retailers.insider.MembershipEligibility
import com.faire.retailers.insider.MembershipEligibility.NAM_V4_LOW
import com.faire.settings.FulfilledByFaireSetting.ENABLE_SHARED_MINIMUM_COPY_CHANGES_261112
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_TILE)
internal class LayoutBrandTileProducerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var layoutBrandTileAdapter: LayoutBrandTileAdapter

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var wireAdapter: WireAdapter

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var membershipTestUtils: MembershipTestUtils

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var brand: LayoutBrand
    private lateinit var brandToken: Token<BRAND>

    @BeforeEach
    fun setup() {
        retailerUser = retailerUserTesterFactory.create()
        // firstActiveAt is older than INSIDER_EXCLUSIVITY_DURATION (2 days) so the brand is not
        // treated as insider-exclusive and does not get a NEW_ARRIVALS_FREE_SHIPPING faire-funded
        // promo, which would otherwise outrank Insider free shipping under dedup and suppress the
        // insider label.
        brandToken = testSetupHelper.createBrand(
            basedInCountry = Country.USA,
            firstActiveAt = clock.currentDateTime().minusDays(30),
        ).token
        brand = getBrandFromDb(brandToken)
    }

    @Test
    fun `can get insider labels for brand tiles`() {
        setUpInsiderMembershipForRetailer(retailerUser.token)

        val brandTile = produceBrandTile()

        with(brandTile) {
            assertThat(insiderBenefits).isNotNull()
            assertThat(insiderLabel).isNotNull()
            assertThat(insiderLabel!!.tooltipTitle).isNull()
            assertThat(insiderLabel!!.tooltipMessage).isNull()
            assertThat(insiderLabel!!.tooltipCtaUrl).isNull()
            assertThat(insiderLabel!!.tooltipCtaText).isNull()
        }
    }

    @Test
    fun `minimum order amount is set on brand tile`() {
        testSetupHelper.updateBrand(brandToken) { event ->
            event.copy(
                minimums = listOf(
                    Brand.Minimum(
                        country = "USA",
                        retailerRegion = RetailerRegions.USA_RETAILER_REGION,
                        firstOrderMinimum = moneyOf(2000, USD),
                        reorderMinimum = moneyOf(20000, USD),
                    ),
                ),
            )
        }
        brand = getBrandFromDb(brandToken)
        val brandTile = produceBrandTile()
        assertThat(brandTile.minimumOrderAmount).isEqualTo(moneyOf(2000, USD))
    }

    @Test
    fun `isFollowing is set when retailer is following a brand`() {
        val brandTile1 = produceBrandTile()
        assertThat(brandTile1.isFollowing).isNull()

        val originalEvent = testSetupHelper.createRetailerBrandFollow(retailerUser.token, brandToken)
        val brandTile2 = produceBrandTile()
        assertThat(brandTile2.isFollowing).isTrue()

        testSetupHelper.deleteRetailerBrandFollow(originalEvent)
        val brandTile3 = produceBrandTile()
        assertThat(brandTile3.isFollowing).isNull()
    }

    @Test
    fun `brand with new products shows on brand tile`() {
        val brandTile1 = produceBrandTile()
        assertThat(brandTile1.hasNewProducts).isFalse()

        testSetupHelper.updateBrand(brandToken) { event ->
            event.copy(
                lastProductAddedAt = clock.currentDateTime(),
            )
        }
        brand = getBrandFromDb(brandToken)

        val brandTile2 = produceBrandTile()
        assertThat(brandTile2.hasNewProducts).isTrue()
    }

    @Test
    fun `review rating are populated on brand tiles`() {
        testSetupHelper.createBrandReviewSummary(
            brandToken = brandToken,
            totalReviews = 3,
            overallRating = 4F,
        )

        val brandTile = produceBrandTile()
        assertThat(brandTile.avgBrandReviewRating).isEqualTo("4.0")
    }

    @Test
    fun `faire funded promo is set on brand tile`() {
        testSetupHelper.createPersonalOffer(
            retailerToken = retailerUser.token,
            offerName = Offer.RetailerOfferName.OPENING_ORDER_DISCOUNT,
            discountBenefit = Offer.BrandDiscountBenefit(
                brandDiscountType = BrandDiscount.Type.OPENING_ORDER_DISCOUNT,
                discountBps = 20_00L,
                firstOrderForBrand = true,
            ),
            expireAt = clock.currentDateTime().plusDays(7),
            recurring = false,
            membershipPrice = null,
        )
        val brandTile = produceBrandTile()

        assertThat(brandTile.brandPromoString).isEqualTo("20% off")
    }

    @Test
    fun `the highlighted promotional field is set on the brand tile`() {
        val insiderRetailer = retailerUserTesterFactory.create()
        setUpInsiderMembershipForRetailer(insiderRetailer.token)

        assertThat(produceBrandTile(insiderRetailer).isHighlightedBrandForPromotionalEvent)
            .isFalse()

        val promotionalEventStart = clock.currentDateTime().plusDays(2)
        val promotionalEventEnd = promotionalEventStart.plusDays(5)
        val marketListTimeStart = promotionalEventStart.minusDays(2)
        val insiderEarlyAccessStart = promotionalEventStart.minusDays(1)

        testSetupHelper.createPromotionalEvent(
            overrideLegacyEventType = PromotionalEventType.FAIRE_MARKET_JANUARY_2025,
            startAt = promotionalEventStart,
            endAt = promotionalEventEnd,
            marketListLaunchTime = marketListTimeStart,
            insiderEarlyAccessStartAt = insiderEarlyAccessStart,
            preComputeHomepageLaunchTime = marketListTimeStart,
        )
        val product = testSetupHelper.createProductForBrand(brandToken)
        testSetupHelper.createBrandPromoCollection(
            brandToken = brandToken,
            type = BrandPromoCollection.Type.TIERED,
            program = BrandPromoCollection.Program.BRAND_PROMOTION,
            promotionalEventType = PromotionalEventType.FAIRE_MARKET_JANUARY_2025,
            startAt = clock.currentDateTime(),
            endAt = null,
            childPromos = listOf(
                testSetupHelper.createBrandPromo(
                    productToken = product.token,
                    discountBps = 40_00L,
                ),
            ),
        )
        brand = getBrandFromDb(brandToken)

        // Market Pre-show
        clock.setNow(marketListTimeStart)
        assertThat(produceBrandTile(retailerUser).isHighlightedBrandForPromotionalEvent).isFalse()
        assertThat(produceBrandTile(insiderRetailer).isHighlightedBrandForPromotionalEvent).isFalse()

        // Market insider early access
        clock.setNow(insiderEarlyAccessStart)
        assertThat(produceBrandTile(insiderRetailer).isHighlightedBrandForPromotionalEvent).isTrue()
        assertThat(produceBrandTile(retailerUser).isHighlightedBrandForPromotionalEvent).isFalse()

        // Market Showtime
        clock.setNow(promotionalEventStart)
        assertThat(produceBrandTile(retailerUser).isHighlightedBrandForPromotionalEvent).isTrue()
    }

    @Test
    fun `brand tiles do not have impression ids at producer level`() {
        // Impression IDs are generated per-occurrence in populateImpressionIdsForBrandTiles,
        // not at the producer level. This ensures that the same brand appearing in multiple
        // carousels/positions gets unique impression IDs for position-level attribution.
        val brand2Token = testSetupHelper.createBrand(basedInCountry = Country.USA).token

        val brandTiles = retailerUser.inSession {
            layoutBrandTileAdapter.toBrandTiles(setOf(brandToken, brand2Token), displayPage = ComponentDisplayPage.DISPLAY_PAGE_UNKNOWN)
        }

        val impressionIds = brandTiles.values.map { it.impressionId }
        assertThat(impressionIds).hasSize(2)
        assertThat(impressionIds).allSatisfy { !it.isNullOrBlank() }
        assertThat(impressionIds).doesNotHaveDuplicates()
    }

    @Test
    fun `isTopShop is set correctly on brand tile`() {
        // Initially, brand should not be a top shop
        val brandTile1 = produceBrandTile()
        assertThat(brandTile1.isTopShop).isNull()

        // Update brand to be a top shop
        testSetupHelper.updateBrand(brandToken) { event ->
            event.copy(isCurrentlyTopShop = true)
        }
        brand = getBrandFromDb(brandToken)

        val brandTile2 = produceBrandTile()
        assertThat(brandTile2.isTopShop).isTrue()

        // Update brand to no longer be a top shop
        testSetupHelper.updateBrand(brandToken) { event ->
            event.copy(isCurrentlyTopShop = false)
        }
        brand = getBrandFromDb(brandToken)

        val brandTile3 = produceBrandTile()
        assertThat(brandTile3.isTopShop).isNull()
    }

    @Test
    fun `keeps the faire source label when a brand promo wins free shipping in the shared minimum experiment`() {
        settingsMutator.writeSingleValue(ENABLE_SHARED_MINIMUM_COPY_CHANGES_261112, true)
        val insiderEligibleRetailer = createInsiderEligibleRetailer()
        val faireSourceBrandToken = createFaireSourceBrandWithPromoFreeShipping(insiderEligibleRetailer.token)

        with(produceBrandTile(insiderEligibleRetailer, faireSourceBrandToken)) {
            assertThat(insiderLabel).isNull()
            assertThat(faireSourceLabel?.type).isEqualTo(InformationMessage.Type.FAIRE_SOURCE_BADGE)
        }
    }

    @Test
    fun `drops the faire source label when a brand promo wins free shipping outside the shared minimum experiment`() {
        settingsMutator.writeSingleValue(ENABLE_SHARED_MINIMUM_COPY_CHANGES_261112, false)
        val insiderEligibleRetailer = createInsiderEligibleRetailer()
        val faireSourceBrandToken = createFaireSourceBrandWithPromoFreeShipping(insiderEligibleRetailer.token)

        with(produceBrandTile(insiderEligibleRetailer, faireSourceBrandToken)) {
            assertThat(insiderLabel).isNull()
            assertThat(faireSourceLabel).isNull()
        }
    }

    private fun produceBrandTile(
        retailerUserTester: RetailerUserTester = retailerUser,
        tileBrandToken: Token<BRAND> = brandToken,
    ): BrandTile {
        return retailerUserTester.inSession {
            layoutBrandTileAdapter.toBrandTiles(setOf(tileBrandToken), displayPage = ComponentDisplayPage.DISPLAY_PAGE_UNKNOWN)
                .getValue(tileBrandToken)
        }
    }

    private fun createInsiderEligibleRetailer(): RetailerUserTester {
        settingsMutator.writeSingleValue(
            setting = AVAILABLE_MEMBERSHIP_OPTIONS,
            value = membershipTestUtils.allMembershipsByName,
        )
        val insiderEligibleRetailer = retailerUserTesterFactory.create()
        membershipTestUtils.grantMembershipEligibility(retailerToken = insiderEligibleRetailer.token, bucketCode = NAM_V4_LOW)
        return insiderEligibleRetailer
    }

    private fun createFaireSourceBrandWithPromoFreeShipping(retailerToken: Token<RETAILER>): Token<BRAND> {
        val faireSourceBrandToken = testSetupHelper.createBrand(
            basedInCountry = Country.USA,
            firstActiveAt = clock.currentDateTime().minusDays(30),
            fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US,
        ).token
        testSetupHelper.addInsiderBenefitsForRetailer(
            retailerToken,
            faireSourceBrandToken,
            FreeShippingInformation.FreeShippingReason.INSIDER_MEMBERSHIP3_BY_STATE,
        )
        testSetupHelper.createBrandPromoCollection(
            brandToken = faireSourceBrandToken,
            childPromos = listOf(
                testSetupHelper.createBrandPromo(
                    minimumAmount = moneyOf(100_00L, USD),
                    discountBps = 20_00L,
                    freeShipping = true,
                ),
            ),
        )
        return faireSourceBrandToken
    }

    private fun setUpInsiderMembershipForRetailer(retailerUserToken: Token<RETAILER>) {
        testSetupHelper.addInsiderBenefitsForRetailer(
            retailerUserToken,
            brandToken,
            FreeShippingInformation.FreeShippingReason.INSIDER_MEMBERSHIP3_BY_RELATIONSHIP,
        )

        testSetupHelper.updateRetailer(retailerUserToken) { event ->
            event.copy(
                membershipEligibility = MembershipEligibility.NAM_V3_1999.name,
                latestMembership = SIMPLE_MEMBERSHIP.copy(
                    active = true,
                    state = Membership.State.ACTIVE,
                ),
            )
        }
    }

    private fun getBrandFromDb(brandToken: Token<BRAND>): LayoutBrand {
        return transactor.callPrimaryReadOnly { session ->
            wireAdapter.toWire(BrandQueries.findByToken(session, brandToken))
        }
    }
}
