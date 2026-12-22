package com.faire.brand_page

import com.faire.address.AddressFixtures.UWATERLOO_ADDRESS
import com.faire.address.Country
import com.faire.address.FaireEncodedH3Index
import com.faire.address.LegacyStateOrProvince
import com.faire.api.isNotFound
import com.faire.brand_view.BrandViewHeaderResponse
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.IMAGE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.AnonymousUserTester
import com.faire.layout.users.RetailerUserTester
import com.faire.orders.brand_orders.CoreBrandOrderSetting
import com.faire.proto.data.ExclusivityAgreement
import com.faire.proto.data.Image
import com.faire.proto.data.PromoDisplayText.PromoType.VOLUME_PRICING
import com.faire.proximity_insight.BrandPageProximityInsightSetting.ENABLE_BRAND_PAGE_PROXIMITY_INSIGHT_260826
import com.faire.relationship_statistics.VolumeBasedDiscountTierEnum
import com.faire.retailers.RadiusCalculator
import com.faire.search.settings.BrandPageCategoryNavigationUxSetting.BRAND_PAGE_CATEGORY_NAVIGATION_UX_260514
import com.faire.settings.ExclusivitySetting.ENABLE_EXCLUSIVITY_AGREEMENTS_FOR_RETAILERS_230915
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val NOW = DateTime(2026, 6, 23, 12, 0, DateTimeZone.UTC)
private val PROGRAM_END_DATE = DateTime(2026, 7, 3, 12, 0, DateTimeZone.UTC)

private const val BRAND_NAME = "Header Smoke Brand"
private const val PROFILE_IMAGE_URL = "https://cdn.faire.com/fastly/header-smoke-profile.jpg"
private const val BRICK_AND_MORTAR = "Brick and mortar retail store"
private val AGREEMENT_GEO_INDEX = FaireEncodedH3Index("8f2830828052d25")

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_PAGE_HEADER)
internal class LayoutBrandPageHeaderActionSmokeTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var radiusCalculator: RadiusCalculator

    private lateinit var brandToken: Token<BRAND>

    @BeforeEach
    fun setUp() {
        clock.setNow(NOW)
        settingsMutator.writeSingleValue(CoreBrandOrderSetting.ENABLE_VOLUME_BASED_DISCOUNTS_250207, true)
        settingsMutator.writeSingleValue(CoreBrandOrderSetting.VOLUME_PRICING_DISABLED_251021, false)
        settingsMutator.writeSingleValue(CoreBrandOrderSetting.VOLUME_PRICING_DISABLED_ASYNC_251030, false)
        settingsMutator.writeSingleValue(CoreBrandOrderSetting.VOLUME_PRICING_PROGRESS_TRACKING_DISABLED_251021, true)
        settingsMutator.writeSingleValue(CoreBrandOrderSetting.VOLUME_PRICING_PROGRAM_END_DATE, PROGRAM_END_DATE)
        settingsMutator.writeSingleValue(ENABLE_EXCLUSIVITY_AGREEMENTS_FOR_RETAILERS_230915, false)
        settingsMutator.writeSingleValue(ENABLE_BRAND_PAGE_PROXIMITY_INSIGHT_260826, false)

        brandToken = testSetupHelper.createBrand(
            name = BRAND_NAME,
            basedInState = LegacyStateOrProvince.NY,
            basedInCity = "Brooklyn",
            basedInCountry = Country.USA,
            profileImage = Image(token = Token.generate<IMAGE>().id, url = PROFILE_IMAGE_URL),
            firstOrderMinimumAmountCents = 200_00L,
            reorderMinimumAmountCents = 100_00L,
        ).token
    }

    @Test
    fun `a logged-out request is served by the pre-fold graph`() {
        // Category navigation needs a retailer or brand session, so it cannot select the folded graph here.
        settingsMutator.writeSingleValue(BRAND_PAGE_CATEGORY_NAVIGATION_UX_260514, true)

        val response = anonymousUserTesterFactory.create().getBrandPageHeader(brandToken)

        response.assertBasics()
        assertThat(response.canMessageBrand).isNotEqualTo(true)
        assertThat(response.isFollowing).isNotEqualTo(true)
        assertThat(response.promoDisplayTexts).isEmpty()
    }

    @Test
    fun `a retailer without category navigation is served by the pre-fold graph`() {
        settingsMutator.writeSingleValue(BRAND_PAGE_CATEGORY_NAVIGATION_UX_260514, false)
        val retailerUser = retailerUserTesterFactory.create()
        givenVolumePricingTier(retailerUser)

        val response = retailerUser.getBrandPageHeader(brandToken)

        response.assertBasics()
        assertThat(response.canMessageBrand).isTrue()
        assertThat(response.promoDisplayTexts).isEmpty()
    }

    @Test
    fun `a retailer with category navigation is served by the folded graph`() {
        settingsMutator.writeSingleValue(BRAND_PAGE_CATEGORY_NAVIGATION_UX_260514, true)
        val retailerUser = retailerUserTesterFactory.create()
        givenVolumePricingTier(retailerUser)

        val response = retailerUser.getBrandPageHeader(brandToken)

        response.assertBasics()
        assertThat(response.canMessageBrand).isTrue()
        assertThat(response.promoDisplayTexts.map { it.type }).containsExactly(VOLUME_PRICING)
    }

    @Test
    fun `a retailer gets shipping details under both graphs`() {
        val retailerUser = retailerUserTesterFactory.create()

        settingsMutator.writeSingleValue(BRAND_PAGE_CATEGORY_NAVIGATION_UX_260514, false)
        assertThat(retailerUser.getBrandPageHeader(brandToken).shippingDetails).isNotNull()

        settingsMutator.writeSingleValue(BRAND_PAGE_CATEGORY_NAVIGATION_UX_260514, true)
        assertThat(retailerUser.getBrandPageHeader(brandToken).shippingDetails).isNotNull()
    }

    @Test
    fun `a missing brand is not found under either graph`() {
        val retailerUser = retailerUserTesterFactory.create()
        val missingBrandToken = Token.generate<BRAND>()

        settingsMutator.writeSingleValue(BRAND_PAGE_CATEGORY_NAVIGATION_UX_260514, false)
        assertThatThrownBy { retailerUser.getBrandPageHeader(missingBrandToken) }.isNotFound()
        assertThatThrownBy { anonymousUserTesterFactory.create().getBrandPageHeader(missingBrandToken) }.isNotFound()

        settingsMutator.writeSingleValue(BRAND_PAGE_CATEGORY_NAVIGATION_UX_260514, true)
        assertThatThrownBy { retailerUser.getBrandPageHeader(missingBrandToken) }.isNotFound()
    }

    @Test
    fun `an inactive brand is not found under either graph`() {
        val retailerUser = retailerUserTesterFactory.create()
        val inactiveBrandToken = testSetupHelper.createBrand(active = false).token

        settingsMutator.writeSingleValue(BRAND_PAGE_CATEGORY_NAVIGATION_UX_260514, false)
        assertThatThrownBy { retailerUser.getBrandPageHeader(inactiveBrandToken) }.isNotFound()

        settingsMutator.writeSingleValue(BRAND_PAGE_CATEGORY_NAVIGATION_UX_260514, true)
        assertThatThrownBy { retailerUser.getBrandPageHeader(inactiveBrandToken) }.isNotFound()
    }

    @Test
    fun `an exclusivity offer is shown under both graphs when the retailer is eligible`() {
        enableExclusivity()
        val retailerUser = givenEligibleRetailer()

        settingsMutator.writeSingleValue(BRAND_PAGE_CATEGORY_NAVIGATION_UX_260514, false)
        assertThat(retailerUser.getBrandPageHeader(brandToken).tags.map { it.label }).contains("Exclusivity available")

        settingsMutator.writeSingleValue(BRAND_PAGE_CATEGORY_NAVIGATION_UX_260514, true)
        val folded = retailerUser.getBrandPageHeader(brandToken)
        assertThat(folded.tags.map { it.label }).contains("Exclusivity available")
        assertThat(folded.promoDisplayTexts.map { it.title }).contains("Exclusivity is available in your area")
    }

    @Test
    fun `no exclusivity is shown when the exclusivity setting is off for the retailer`() {
        val retailerUser = givenEligibleRetailer()
        settingsMutator.writeSingleValue(ENABLE_EXCLUSIVITY_AGREEMENTS_FOR_RETAILERS_230915, false)

        settingsMutator.writeSingleValue(BRAND_PAGE_CATEGORY_NAVIGATION_UX_260514, false)
        assertThat(retailerUser.getBrandPageHeader(brandToken).tags.map { it.label })
            .doesNotContain("Exclusivity available")

        settingsMutator.writeSingleValue(BRAND_PAGE_CATEGORY_NAVIGATION_UX_260514, true)
        val folded = retailerUser.getBrandPageHeader(brandToken)
        assertThat(folded.tags.map { it.label }).doesNotContain("Exclusivity available")
        assertThat(folded.promoDisplayTexts.map { it.title }).doesNotContain("Exclusivity is available in your area")
    }

    @Test
    fun `an active exclusivity agreement shows the remaining spend under both graphs`() {
        enableExclusivity()
        val retailerUser = givenEligibleRetailer()
        testSetupHelper.createExclusivityAgreement(
            retailerToken = retailerUser.token,
            brandToken = brandToken,
            state = ExclusivityAgreement.State.ACTIVE,
            startAt = clock.currentDateTime().minusMonths(1),
            endAt = clock.currentDateTime().plusMonths(6),
            applicableGeoIndex = AGREEMENT_GEO_INDEX,
        )

        settingsMutator.writeSingleValue(BRAND_PAGE_CATEGORY_NAVIGATION_UX_260514, false)
        assertThat(retailerUser.getBrandPageHeader(brandToken).tags.mapNotNull { it.label })
            .anyMatch { it.startsWith("Exclusivity: \$200 left to spend by ") }

        settingsMutator.writeSingleValue(BRAND_PAGE_CATEGORY_NAVIGATION_UX_260514, true)
        assertThat(retailerUser.getBrandPageHeader(brandToken).tags.mapNotNull { it.label })
            .anyMatch { it.startsWith("Exclusivity: \$200 left to spend by ") }
    }

    private fun BrandViewHeaderResponse.assertBasics() {
        assertThat(brandToken).isEqualTo(this@LayoutBrandPageHeaderActionSmokeTest.brandToken.id)
        assertThat(brandName).isEqualTo(BRAND_NAME)
        assertThat(avatarImage!!.url).isEqualTo(PROFILE_IMAGE_URL)
        assertThat(locationText).isEqualTo("Brooklyn, New York")
        assertThat(orderMinimumText).isEqualTo("\$200 minimum")
        assertThat(hasPreviousOrders).isNotEqualTo(true)
    }

    private fun givenVolumePricingTier(retailerUser: RetailerUserTester) {
        testSetupHelper.createRetailerBrandVolumeBasedDiscountStatus(
            retailerToken = retailerUser.token,
            brandToken = brandToken,
            year = NOW.year,
            tier = VolumeBasedDiscountTierEnum.SILVER,
        )
        testSetupHelper.createRetailerBrandYearlyStats(
            retailerToken = retailerUser.token,
            brandToken = brandToken,
            year = NOW.year,
            retailerGrossItemsMinor = 8_000_00L,
        )
    }

    private fun enableExclusivity() {
        settingsMutator.writeSingleValue(ENABLE_EXCLUSIVITY_AGREEMENTS_FOR_RETAILERS_230915, true)
    }

    private fun givenEligibleRetailer(): RetailerUserTester {
        return retailerUserTesterFactory.create(
            bestAddressH3Index = radiusCalculator.getValidatedH3FromLatLong(
                UWATERLOO_ADDRESS.latitude,
                UWATERLOO_ADDRESS.longitude,
            )!!,
            businessType = BRICK_AND_MORTAR,
        )
    }
}
