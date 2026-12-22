package com.faire.carts.actions

import com.faire.carts.BrandCartDetailsComputer
import com.faire.carts.MembershipTestUtils
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.retailers.RetailerUserTester
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_FREE_SHIPPING
import com.faire.proto.data.Membership
import com.faire.retailers.insider.InsiderCoreSetting
import com.faire.retailers.insider.MembershipEligibility
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class GetBrandCartsInsiderTrialBannerTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var membershipTestUtils: MembershipTestUtils

    @Inject
    private lateinit var brandCartDetailsComputer: BrandCartDetailsComputer

    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun setup() {
        retailerUser = retailerUserTesterFactory.create()
        membershipTestUtils.configureAllMembershipBuckets()
    }

    @Test
    fun `populates insiderBanner without cta when all brands on page are ifs`() {
        enrollTrial()
        setNuxTreatment(true)
        addBrandWithItemInCart(addIfsBenefits = true)

        val banner = retailerUser.getBrandCarts().insiderBanner!!

        with(banner) {
            assertThat(title).isEqualTo("Get Insider free shipping on brands in your cart")
            assertThat(text).startsWith("Just ")
            assertThat(ctaText).isNull()
            assertThat(helpLinkUri).isNull()
        }
        with(banner.banner!!) {
            assertThat(label).isEqualTo(banner.title)
            assertThat(descriptionRichText!!.segments.single().content).isEqualTo(banner.text)
            assertThat(actionOnClick).isEmpty()
        }
    }

    @Test
    fun `populates insiderBanner with cta when page has a non-ifs brand`() {
        enrollTrial()
        setNuxTreatment(true)
        val ifsBrandToken = addBrandWithItemInCart(addIfsBenefits = true)
        addBrandWithItemInCart(addIfsBenefits = false)

        val banner = retailerUser.getBrandCarts().insiderBanner!!

        with(banner) {
            assertThat(title).isEqualTo("Get Insider free shipping on brands in your cart")
            assertThat(ctaText).isEqualTo("See Insider brands")
            assertThat(helpLinkUri).contains(ifsBrandToken.id)
        }
        with(banner.banner!!) {
            assertThat(label).isEqualTo(banner.title)
            assertThat(actionLabel).isEqualTo(banner.ctaText)
            assertThat(actionOnClick.single().navigate!!.link).isEqualTo(banner.helpLinkUri)
        }
    }

    @Test
    fun `populates insiderBanner without cta when every brand on page has ifs`() {
        enrollTrial()
        setNuxTreatment(true)
        addBrandWithItemInCart(addIfsBenefits = true)
        addBrandWithItemInCart(addIfsBenefits = true)

        val banner = retailerUser.getBrandCarts().insiderBanner!!

        assertThat(banner.ctaText).isNull()
        assertThat(banner.helpLinkUri).isNull()
    }

    @Test
    fun `does not populate insiderBanner when no ifs brand in cart`() {
        enrollTrial()
        setNuxTreatment(true)
        addBrandWithItemInCart(addIfsBenefits = false)

        assertThat(retailerUser.getBrandCarts().insiderBanner).isNull()
    }

    @Test
    fun `does not populate insiderBanner when experiment is off`() {
        enrollTrial()
        setNuxTreatment(false)
        addBrandWithItemInCart(addIfsBenefits = true)

        assertThat(retailerUser.getBrandCarts().insiderBanner).isNull()
    }

    @Test
    fun `does not populate insiderBanner for an evergreen member`() {
        membershipTestUtils.enrollInInsider(
            retailerUser.retailerToken,
            MembershipEligibility.NAM_V4_LOW,
            state = Membership.State.ACTIVE,
        )
        setNuxTreatment(true)
        addBrandWithItemInCart(addIfsBenefits = true)

        assertThat(retailerUser.getBrandCarts().insiderBanner).isNull()
    }

    @Test
    fun `does not populate insiderBanner on a paginated follow-up page`() {
        enrollTrial()
        setNuxTreatment(true)
        addBrandWithItemInCart(addIfsBenefits = true)
        addBrandWithItemInCart(addIfsBenefits = true)

        val firstPage = retailerUser.getBrandCarts(maxResults = 1)
        val firstPageBanner = firstPage.insiderBanner!!
        assertThat(firstPageBanner.ctaText).isNull()
        assertThat(firstPage.cursor).isNotNull()

        val secondPage = retailerUser.getBrandCarts(maxResults = 1, cursor = firstPage.cursor)
        assertThat(secondPage.insiderBanner).isNull()
    }

    private fun enrollTrial() =
        membershipTestUtils.enrollInInsider(
            retailerUser.retailerToken,
            MembershipEligibility.NAM_V4_LOW,
            state = Membership.State.TRIALING,
        )

    private fun setNuxTreatment(enabled: Boolean) =
        settingsMutator.writeSingleValue(InsiderCoreSetting.INSIDER_NUX_XP_260508, enabled)

    private fun addBrandWithItemInCart(addIfsBenefits: Boolean): Token<BRAND> {
        val brand = testSetupHelper.createBrand(firstOrderMinimumAmountCents = 200_00L)
        val product = testSetupHelper.publishProduct(unitMultiplier = 10L, brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(productToken = product.token)
        if (addIfsBenefits) {
            testSetupHelper.addInsiderBenefitsForRetailer(
                retailerToken = retailerUser.retailerToken,
                brandToken = brand.token,
                applicableBenefits = ApplicableMembershipBenefits(benefits = listOf(INSIDER_FREE_SHIPPING)),
            )
        }
        retailerUser.addToCart(product, productOption, 30L)
        brandCartDetailsComputer.updateBrandCartDetails(
            retailerToken = retailerUser.retailerToken,
            brandTokens = setOf(brand.token),
        )
        return brand.token
    }
}
