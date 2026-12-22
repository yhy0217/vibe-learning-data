package com.faire.carts.actions

import com.faire.address.Country.GBR
import com.faire.address.Country.USA
import com.faire.address.GeoConstraints.USA_GEOCONSTRAINT
import com.faire.carts.MembershipTestUtils
import com.faire.carts.MembershipTestUtils.Companion.MOCK_GBR_PROFITABILITY_BUCKET_NAME
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.retailers.RetailerUserTester
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.time.TestClock
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_FREE_DUTIES
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_FREE_DUTIES_WITH_THRESHOLD
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_FREE_SHIPPING
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_FREE_SHIPPING_WITH_THRESHOLD
import com.faire.proto.data.FreeShippingInformation.FreeShippingReason.INSIDER_MEMBERSHIP_EUROPEAN_BRAND_CO_FUNDED_SUBSIDY
import com.faire.proto.data.InformationMessage.Type.INSIDER_UPSELL
import com.faire.proto.data.ProductOption
import com.faire.retailers.insider.InsiderCoreSetting.INSIDER_PALETTE_SWAP_XP_261202
import com.faire.retailers.insider.MembershipEligibility
import com.faire.settings.SettingsMutator
import com.faire.shipments.CoreShipmentSetting.RETAILER_EUROPEAN_BRAND_CO_FUNDED_SUBSIDIES_AVAILABLE
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.GBP
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class GetCartInsiderUpsellTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var membershipUtils: MembershipTestUtils

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var clock: TestClock

    @BeforeEach
    fun pinInsiderPaletteSwapControl() {
        settingsMutator.writeSingleValue(INSIDER_PALETTE_SWAP_XP_261202, false)
    }

    @Test
    fun `NUX Insider upsell banner is populated properly`() {
        val retailerUser = retailerUserTesterFactory.create(country = GBR, currency = GBP)
        membershipUtils.configureAllMembershipBuckets()
        membershipUtils.grantMembershipEligibility(
            retailerUser.retailerToken,
            MembershipEligibility.MOCK_GBR_PROFITABILITY,
        )

        val localBrand = testSetupHelper.createBrand(
            basedInCountry = GBR,
            shipsFromCountry = GBR,
            inferredShipsFromCountry = GBR,
        )
        val usBrand = testSetupHelper.createBrand(
            basedInCountry = USA,
            shipsFromCountry = USA,
            inferredShipsFromCountry = USA,
        )

        for (brand in listOf(localBrand, usBrand)) {
            val product = testSetupHelper.publishProduct(brandToken = brand.token)
            val productOption = testSetupHelper.createProductOption(product.token)
            retailerUser.addToCart(product, productOption)
        }

        testSetupHelper.addInsiderBenefitsForRetailer(
            retailerUser.retailerToken,
            localBrand.token,
            freeShippingReason = INSIDER_MEMBERSHIP_EUROPEAN_BRAND_CO_FUNDED_SUBSIDY,
        )

        testSetupHelper.addInsiderBenefitsForRetailer(
            retailerUser.retailerToken,
            usBrand.token,
            freeShippingReason = INSIDER_MEMBERSHIP_EUROPEAN_BRAND_CO_FUNDED_SUBSIDY,
            hasFreeDuties = true,
        )

        val freeShippingBenefit = ApplicableMembershipBenefits(
            benefits = listOf(INSIDER_FREE_SHIPPING),
            discountPercentage = 0,
        )

        val freeShippingAndDutiesBenefit = ApplicableMembershipBenefits(
            benefits = listOf(INSIDER_FREE_SHIPPING, INSIDER_FREE_DUTIES),
            discountPercentage = 0,
        )

        val brandCarts = retailerUser.getCart().brandCarts

        val brandCartLocalBrand = brandCarts.single { it.brandToken == localBrand.token.id }
        assertThat(brandCartLocalBrand.insiderBenefits).isEqualTo(freeShippingBenefit)
        with(brandCartLocalBrand.insiderInformationMessages.single()) {
            assertThat(type).isEqualTo(INSIDER_UPSELL)
            assertThat(text).isEqualTo("Unlock <b><span style=\"color:#36676A\">free shipping</span></b> on thousands of brands with an Insider membership. Free for 30 days.")
            assertThat(iconUrl).isEqualTo("https://cdn.faire.com/fastly/f71aef145f83ff280fc4721e9891669db01be9c0f63634e442ac84b77a05f630.png")
            assertThat(backgroundColor).isEqualTo("F2F5F5")
            assertThat(ctaText).isEqualTo("Learn more")
            assertThat(helpLink).isEqualTo("https://www.faire.com/user/insider/info")
        }
        assertThat(brandCartLocalBrand.insiderInformationMessage).isEqualTo(brandCartLocalBrand.insiderInformationMessages.single())

        val brandCartUsBrand = brandCarts.single { it.brandToken == usBrand.token.id }
        assertThat(brandCartUsBrand.insiderBenefits).isEqualTo(freeShippingAndDutiesBenefit)
        with(brandCartUsBrand.insiderInformationMessages.single()) {
            assertThat(type).isEqualTo(INSIDER_UPSELL)
            assertThat(text).isEqualTo("Unlock <b><span style=\"color:#36676A\">free shipping and duties</span></b> on thousands of brands with an Insider membership. Free for 30 days.")
            assertThat(iconUrl).isEqualTo("https://cdn.faire.com/fastly/f71aef145f83ff280fc4721e9891669db01be9c0f63634e442ac84b77a05f630.png")
            assertThat(backgroundColor).isEqualTo("F2F5F5")
            assertThat(ctaText).isEqualTo("Learn more")
            assertThat(helpLink).isEqualTo("https://www.faire.com/user/insider/info")
        }
        assertThat(brandCartUsBrand.insiderInformationMessage).isEqualTo(brandCartUsBrand.insiderInformationMessages.single())

        // retailer no longer sees the upsell banner after enrolling into Insider
        settingsMutator.writeSingleValue(RETAILER_EUROPEAN_BRAND_CO_FUNDED_SUBSIDIES_AVAILABLE, true)
        membershipUtils.enrollInInsider(retailerUser.retailerToken, MOCK_GBR_PROFITABILITY_BUCKET_NAME)

        val brandCartsEnrolled = retailerUser.getCart().brandCarts

        val brandCartLocalBrandEnrolled = brandCartsEnrolled.single { it.brandToken == localBrand.token.id }
        assertThat(brandCartLocalBrandEnrolled.insiderBenefits).isEqualTo(freeShippingBenefit)

        val brandCartUsBrandEnrolled = brandCartsEnrolled.single { it.brandToken == usBrand.token.id }
        assertThat(brandCartUsBrandEnrolled.insiderBenefits).isEqualTo(freeShippingAndDutiesBenefit)
    }

    @Test
    fun `NUX insider upsell banner is populated properly - trial in months`() {
        val retailerUser = retailerUserTesterFactory.create(country = GBR, currency = GBP)
        membershipUtils.configureAllMembershipBuckets()
        membershipUtils.grantMembershipEligibility(
            retailerUser.retailerToken,
            MembershipEligibility.MOCK_EU_PROFITABILITY,
        )

        val localBrand = testSetupHelper.createBrand(
            basedInCountry = GBR,
            shipsFromCountry = GBR,
            inferredShipsFromCountry = GBR,
        )
        val usBrand = testSetupHelper.createBrand(
            basedInCountry = USA,
            shipsFromCountry = USA,
            inferredShipsFromCountry = USA,
        )

        for (brand in listOf(localBrand, usBrand)) {
            val product = testSetupHelper.publishProduct(brandToken = brand.token)
            val productOption = testSetupHelper.createProductOption(product.token)
            retailerUser.addToCart(product, productOption)
        }

        testSetupHelper.addInsiderBenefitsForRetailer(
            retailerUser.retailerToken,
            localBrand.token,
            freeShippingReason = INSIDER_MEMBERSHIP_EUROPEAN_BRAND_CO_FUNDED_SUBSIDY,
        )

        testSetupHelper.addInsiderBenefitsForRetailer(
            retailerUser.retailerToken,
            usBrand.token,
            freeShippingReason = INSIDER_MEMBERSHIP_EUROPEAN_BRAND_CO_FUNDED_SUBSIDY,
            hasFreeDuties = true,
        )

        val freeShippingBenefit = ApplicableMembershipBenefits(
            benefits = listOf(INSIDER_FREE_SHIPPING),
            discountPercentage = 0,
        )

        val freeShippingAndDutiesBenefit = ApplicableMembershipBenefits(
            benefits = listOf(INSIDER_FREE_SHIPPING, INSIDER_FREE_DUTIES),
            discountPercentage = 0,
        )

        val brandCarts = retailerUser.getCart().brandCarts

        val brandCartLocalBrand = brandCarts.single { it.brandToken == localBrand.token.id }
        assertThat(brandCartLocalBrand.insiderBenefits).isEqualTo(freeShippingBenefit)
        with(brandCartLocalBrand.insiderInformationMessages.single()) {
            assertThat(type).isEqualTo(INSIDER_UPSELL)
            assertThat(text).isEqualTo("Unlock <b><span style=\"color:#36676A\">free shipping</span></b> on thousands of brands with an Insider membership. Free for 3 months.")
            assertThat(iconUrl).isEqualTo("https://cdn.faire.com/fastly/f71aef145f83ff280fc4721e9891669db01be9c0f63634e442ac84b77a05f630.png")
            assertThat(backgroundColor).isEqualTo("F2F5F5")
            assertThat(ctaText).isEqualTo("Learn more")
            assertThat(helpLink).isEqualTo("https://www.faire.com/user/insider/info")
        }
        assertThat(brandCartLocalBrand.insiderInformationMessage).isEqualTo(brandCartLocalBrand.insiderInformationMessages.single())

        val brandCartUsBrand = brandCarts.single { it.brandToken == usBrand.token.id }
        assertThat(brandCartUsBrand.insiderBenefits).isEqualTo(freeShippingAndDutiesBenefit)
        with(brandCartUsBrand.insiderInformationMessages.single()) {
            assertThat(type).isEqualTo(INSIDER_UPSELL)
            assertThat(text).isEqualTo("Unlock <b><span style=\"color:#36676A\">free shipping and duties</span></b> on thousands of brands with an Insider membership. Free for 3 months.")
            assertThat(iconUrl).isEqualTo("https://cdn.faire.com/fastly/f71aef145f83ff280fc4721e9891669db01be9c0f63634e442ac84b77a05f630.png")
            assertThat(backgroundColor).isEqualTo("F2F5F5")
            assertThat(ctaText).isEqualTo("Learn more")
            assertThat(helpLink).isEqualTo("https://www.faire.com/user/insider/info")
        }
        assertThat(brandCartUsBrand.insiderInformationMessage).isEqualTo(brandCartUsBrand.insiderInformationMessages.single())

        // retailer no longer sees the upsell banner after enrolling into Insider
        settingsMutator.writeSingleValue(RETAILER_EUROPEAN_BRAND_CO_FUNDED_SUBSIDIES_AVAILABLE, true)
        membershipUtils.enrollInInsider(retailerUser.retailerToken, MOCK_GBR_PROFITABILITY_BUCKET_NAME)

        val brandCartsEnrolled = retailerUser.getCart().brandCarts

        val brandCartLocalBrandEnrolled = brandCartsEnrolled.single { it.brandToken == localBrand.token.id }
        assertThat(brandCartLocalBrandEnrolled.insiderBenefits).isEqualTo(freeShippingBenefit)

        val brandCartUsBrandEnrolled = brandCartsEnrolled.single { it.brandToken == usBrand.token.id }
        assertThat(brandCartUsBrandEnrolled.insiderBenefits).isEqualTo(freeShippingAndDutiesBenefit)
    }

    @Test
    fun `NUX Insider upsell banner is populated properly on mobile`() {
        val retailerUser = retailerUserTesterFactory.create(country = GBR, currency = GBP)
        membershipUtils.configureAllMembershipBuckets()
        membershipUtils.grantMembershipEligibility(
            retailerUser.retailerToken,
            MembershipEligibility.MOCK_GBR_PROFITABILITY,
        )

        val localBrand = testSetupHelper.createBrand(
            basedInCountry = GBR,
            shipsFromCountry = GBR,
            inferredShipsFromCountry = GBR,
        )
        val usBrand = testSetupHelper.createBrand(
            basedInCountry = USA,
            shipsFromCountry = USA,
            inferredShipsFromCountry = USA,
        )

        for (brand in listOf(localBrand, usBrand)) {
            val product = testSetupHelper.publishProduct(brandToken = brand.token)
            val productOption = testSetupHelper.createProductOption(product.token)
            retailerUser.addToCart(product, productOption)
        }

        testSetupHelper.addInsiderBenefitsForRetailer(
            retailerUser.retailerToken,
            localBrand.token,
            freeShippingReason = INSIDER_MEMBERSHIP_EUROPEAN_BRAND_CO_FUNDED_SUBSIDY,
        )

        testSetupHelper.addInsiderBenefitsForRetailer(
            retailerUser.retailerToken,
            usBrand.token,
            freeShippingReason = INSIDER_MEMBERSHIP_EUROPEAN_BRAND_CO_FUNDED_SUBSIDY,
            hasFreeDuties = true,
        )

        val freeShippingBenefit = ApplicableMembershipBenefits(
            benefits = listOf(INSIDER_FREE_SHIPPING),
            discountPercentage = 0,
        )

        val freeShippingAndDutiesBenefit = ApplicableMembershipBenefits(
            benefits = listOf(INSIDER_FREE_SHIPPING, INSIDER_FREE_DUTIES),
            discountPercentage = 0,
        )

        actionScopedRequestInformationProvider.asMobileClient {
            val brandCarts = retailerUser.getCart().brandCarts

            val brandCartLocalBrand = brandCarts.single { it.brandToken == localBrand.token.id }
            assertThat(brandCartLocalBrand.insiderBenefits).isEqualTo(freeShippingBenefit)
            with(brandCartLocalBrand.insiderInformationMessages.single()) {
                assertThat(type).isEqualTo(INSIDER_UPSELL)
                assertThat(text).isEqualTo("Unlock <b><span style=\"color:#36676A\">free shipping</span></b> on thousands of brands with an Insider membership. Free for 30 days.")
                assertThat(iconUrl).isEqualTo("https://cdn.faire.com/fastly/f71aef145f83ff280fc4721e9891669db01be9c0f63634e442ac84b77a05f630.png")
                assertThat(backgroundColor).isEqualTo("F2F5F5")
                assertThat(ctaText).isEqualTo("Learn more")
                assertThat(helpLink).isEqualTo("https://www.faire.com/user/insider/info/enrol")
            }
            assertThat(brandCartLocalBrand.insiderInformationMessage).isEqualTo(brandCartLocalBrand.insiderInformationMessages.single())

            val brandCartUsBrand = brandCarts.single { it.brandToken == usBrand.token.id }
            assertThat(brandCartUsBrand.insiderBenefits).isEqualTo(freeShippingAndDutiesBenefit)
            with(brandCartUsBrand.insiderInformationMessages.single()) {
                assertThat(type).isEqualTo(INSIDER_UPSELL)
                assertThat(text).isEqualTo("Unlock <b><span style=\"color:#36676A\">free shipping and duties</span></b> on thousands of brands with an Insider membership. Free for 30 days.")
                assertThat(iconUrl).isEqualTo("https://cdn.faire.com/fastly/f71aef145f83ff280fc4721e9891669db01be9c0f63634e442ac84b77a05f630.png")
                assertThat(backgroundColor).isEqualTo("F2F5F5")
                assertThat(ctaText).isEqualTo("Learn more")
                assertThat(helpLink).isEqualTo("https://www.faire.com/user/insider/info/enrol")
            }
            assertThat(brandCartUsBrand.insiderInformationMessage).isEqualTo(brandCartUsBrand.insiderInformationMessages.single())

            // retailer no longer sees the upsell banner after enrolling into Insider
            settingsMutator.writeSingleValue(RETAILER_EUROPEAN_BRAND_CO_FUNDED_SUBSIDIES_AVAILABLE, true)
            membershipUtils.enrollInInsider(retailerUser.retailerToken, MOCK_GBR_PROFITABILITY_BUCKET_NAME)

            val brandCartsEnrolled = retailerUser.getCart().brandCarts

            val brandCartLocalBrandEnrolled = brandCartsEnrolled.single { it.brandToken == localBrand.token.id }
            assertThat(brandCartLocalBrandEnrolled.insiderBenefits).isEqualTo(freeShippingBenefit)
            assertThat(brandCartLocalBrandEnrolled.insiderInformationMessages).isEmpty()
            assertThat(brandCartLocalBrandEnrolled.insiderInformationMessage).isNull()

            val brandCartUsBrandEnrolled = brandCartsEnrolled.single { it.brandToken == usBrand.token.id }
            assertThat(brandCartUsBrandEnrolled.insiderBenefits).isEqualTo(freeShippingAndDutiesBenefit)
            assertThat(brandCartUsBrandEnrolled.insiderInformationMessages).isEmpty()
            assertThat(brandCartUsBrandEnrolled.insiderInformationMessage).isNull()
        }
    }

    @Test
    fun `NUX insider upsell banner is populated properly on mobile - trial in months`() {
        val retailerUser = retailerUserTesterFactory.create(country = GBR, currency = GBP)
        membershipUtils.configureAllMembershipBuckets()
        membershipUtils.grantMembershipEligibility(
            retailerUser.retailerToken,
            MembershipEligibility.MOCK_EU_PROFITABILITY,
        )

        val localBrand = testSetupHelper.createBrand(
            basedInCountry = GBR,
            shipsFromCountry = GBR,
            inferredShipsFromCountry = GBR,
        )
        val usBrand = testSetupHelper.createBrand(
            basedInCountry = USA,
            shipsFromCountry = USA,
            inferredShipsFromCountry = USA,
        )

        for (brand in listOf(localBrand, usBrand)) {
            val product = testSetupHelper.publishProduct(brandToken = brand.token)
            val productOption = testSetupHelper.createProductOption(product.token)
            retailerUser.addToCart(product, productOption)
        }

        testSetupHelper.addInsiderBenefitsForRetailer(
            retailerUser.retailerToken,
            localBrand.token,
            freeShippingReason = INSIDER_MEMBERSHIP_EUROPEAN_BRAND_CO_FUNDED_SUBSIDY,
        )

        testSetupHelper.addInsiderBenefitsForRetailer(
            retailerUser.retailerToken,
            usBrand.token,
            freeShippingReason = INSIDER_MEMBERSHIP_EUROPEAN_BRAND_CO_FUNDED_SUBSIDY,
            hasFreeDuties = true,
        )

        val freeShippingBenefit = ApplicableMembershipBenefits(
            benefits = listOf(INSIDER_FREE_SHIPPING),
            discountPercentage = 0,
        )

        val freeShippingAndDutiesBenefit = ApplicableMembershipBenefits(
            benefits = listOf(INSIDER_FREE_SHIPPING, INSIDER_FREE_DUTIES),
            discountPercentage = 0,
        )

        actionScopedRequestInformationProvider.asMobileClient {
            val brandCarts = retailerUser.getCart().brandCarts

            val brandCartLocalBrand = brandCarts.single { it.brandToken == localBrand.token.id }
            assertThat(brandCartLocalBrand.insiderBenefits).isEqualTo(freeShippingBenefit)
            with(brandCartLocalBrand.insiderInformationMessages.single()) {
                assertThat(type).isEqualTo(INSIDER_UPSELL)
                assertThat(text).isEqualTo("Unlock <b><span style=\"color:#36676A\">free shipping</span></b> on thousands of brands with an Insider membership. Free for 3 months.")
                assertThat(iconUrl).isEqualTo("https://cdn.faire.com/fastly/f71aef145f83ff280fc4721e9891669db01be9c0f63634e442ac84b77a05f630.png")
                assertThat(backgroundColor).isEqualTo("F2F5F5")
                assertThat(ctaText).isEqualTo("Learn more")
                assertThat(helpLink).isEqualTo("https://www.faire.com/user/insider/info/enrol")
            }
            assertThat(brandCartLocalBrand.insiderInformationMessage).isEqualTo(brandCartLocalBrand.insiderInformationMessages.single())

            val brandCartUsBrand = brandCarts.single { it.brandToken == usBrand.token.id }
            assertThat(brandCartUsBrand.insiderBenefits).isEqualTo(freeShippingAndDutiesBenefit)
            with(brandCartUsBrand.insiderInformationMessages.single()) {
                assertThat(type).isEqualTo(INSIDER_UPSELL)
                assertThat(text).isEqualTo("Unlock <b><span style=\"color:#36676A\">free shipping and duties</span></b> on thousands of brands with an Insider membership. Free for 3 months.")
                assertThat(iconUrl).isEqualTo("https://cdn.faire.com/fastly/f71aef145f83ff280fc4721e9891669db01be9c0f63634e442ac84b77a05f630.png")
                assertThat(backgroundColor).isEqualTo("F2F5F5")
                assertThat(ctaText).isEqualTo("Learn more")
                assertThat(helpLink).isEqualTo("https://www.faire.com/user/insider/info/enrol")
            }
            assertThat(brandCartUsBrand.insiderInformationMessage).isEqualTo(brandCartUsBrand.insiderInformationMessages.single())

            // retailer no longer sees the upsell banner after enrolling into Insider
            settingsMutator.writeSingleValue(RETAILER_EUROPEAN_BRAND_CO_FUNDED_SUBSIDIES_AVAILABLE, true)
            membershipUtils.enrollInInsider(retailerUser.retailerToken, MOCK_GBR_PROFITABILITY_BUCKET_NAME)

            val brandCartsEnrolled = retailerUser.getCart().brandCarts

            val brandCartLocalBrandEnrolled = brandCartsEnrolled.single { it.brandToken == localBrand.token.id }
            assertThat(brandCartLocalBrandEnrolled.insiderBenefits).isEqualTo(freeShippingBenefit)
            assertThat(brandCartLocalBrandEnrolled.insiderInformationMessages).isEmpty()
            assertThat(brandCartLocalBrandEnrolled.insiderInformationMessage).isNull()

            val brandCartUsBrandEnrolled = brandCartsEnrolled.single { it.brandToken == usBrand.token.id }
            assertThat(brandCartUsBrandEnrolled.insiderBenefits).isEqualTo(freeShippingAndDutiesBenefit)
            assertThat(brandCartUsBrandEnrolled.insiderInformationMessages).isEmpty()
            assertThat(brandCartUsBrandEnrolled.insiderInformationMessage).isNull()
        }
    }

    @Test
    fun `INSIDER_UPSELL message is populated properly for Faire direct retailer - no threshold`() {
        val localBrand = testSetupHelper.createBrand(
            basedInCountry = GBR,
            shipsFromCountry = GBR,
            inferredShipsFromCountry = GBR,
        )
        val usBrand = testSetupHelper.createBrand(
            basedInCountry = USA,
            shipsFromCountry = USA,
            inferredShipsFromCountry = USA,
        )

        // FD relationship with localBrand
        val retailerUser1 = retailerUserTesterFactory.create(country = GBR, currency = GBP)
        membershipUtils.configureAllMembershipBuckets()
        membershipUtils.grantMembershipEligibility(
            retailerUser1.retailerToken,
            MembershipEligibility.MOCK_GBR_PROFITABILITY,
        )
        createFaireDirectRelationship(
            brandToken = localBrand.token,
            retailerToken = retailerUser1.retailerToken,
        )

        // FD relationship with usBrand
        val retailerUser2 = retailerUserTesterFactory.create(country = GBR, currency = GBP)
        membershipUtils.configureAllMembershipBuckets()
        membershipUtils.grantMembershipEligibility(
            retailerUser2.retailerToken,
            MembershipEligibility.MOCK_GBR_PROFITABILITY,
        )

        createFaireDirectRelationship(
            brandToken = usBrand.token,
            retailerToken = retailerUser2.retailerToken,
        )

        for (brand in listOf(localBrand, usBrand)) {
            val product = testSetupHelper.publishProduct(brandToken = brand.token)
            val productOption = testSetupHelper.createProductOption(product.token)
            retailerUser1.addToCart(product, productOption)
            retailerUser2.addToCart(product, productOption)
        }

        testSetupHelper.addInsiderBenefitsForRetailer(
            retailerUser1.retailerToken,
            localBrand.token,
            freeShippingReason = INSIDER_MEMBERSHIP_EUROPEAN_BRAND_CO_FUNDED_SUBSIDY,
        )
        testSetupHelper.addInsiderBenefitsForRetailer(
            retailerUser2.retailerToken,
            localBrand.token,
            freeShippingReason = INSIDER_MEMBERSHIP_EUROPEAN_BRAND_CO_FUNDED_SUBSIDY,
        )

        testSetupHelper.addInsiderBenefitsForRetailer(
            retailerUser1.retailerToken,
            usBrand.token,
            freeShippingReason = INSIDER_MEMBERSHIP_EUROPEAN_BRAND_CO_FUNDED_SUBSIDY,
            hasFreeDuties = true,
        )
        testSetupHelper.addInsiderBenefitsForRetailer(
            retailerUser2.retailerToken,
            usBrand.token,
            freeShippingReason = INSIDER_MEMBERSHIP_EUROPEAN_BRAND_CO_FUNDED_SUBSIDY,
            hasFreeDuties = true,
        )

        val freeShippingBenefit = ApplicableMembershipBenefits(
            benefits = listOf(INSIDER_FREE_SHIPPING),
            discountPercentage = 0,
        )

        val freeShippingAndDutiesBenefit = ApplicableMembershipBenefits(
            benefits = listOf(INSIDER_FREE_SHIPPING, INSIDER_FREE_DUTIES),
            discountPercentage = 0,
        )

        val brandCartsRetailerUser1 = retailerUser1.getCart().brandCarts

        // don't show INSIDER_UPSELL banner when there is only free shipping benefit
        val brandCartLocalBrandRetailerUser1 = brandCartsRetailerUser1.single { it.brandToken == localBrand.token.id }
        assertThat(brandCartLocalBrandRetailerUser1.insiderBenefits).isEqualTo(freeShippingBenefit)
        assertThat(brandCartLocalBrandRetailerUser1.insiderInformationMessages).isEmpty()
        assertThat(brandCartLocalBrandRetailerUser1.insiderInformationMessage).isNull()

        // non-FD messaging
        val brandCartUsBrandRetailerUser1 = brandCartsRetailerUser1.single { it.brandToken == usBrand.token.id }
        assertThat(brandCartUsBrandRetailerUser1.insiderBenefits).isEqualTo(freeShippingAndDutiesBenefit)
        with(brandCartUsBrandRetailerUser1.insiderInformationMessages.single()) {
            assertThat(type).isEqualTo(INSIDER_UPSELL)
            assertThat(text).isEqualTo("Unlock <b><span style=\"color:#36676A\">free shipping and duties</span></b> on thousands of brands with an Insider membership. Free for 30 days.")
            assertThat(iconUrl).isEqualTo("https://cdn.faire.com/fastly/f71aef145f83ff280fc4721e9891669db01be9c0f63634e442ac84b77a05f630.png")
            assertThat(backgroundColor).isEqualTo("F2F5F5")
            assertThat(ctaText).isEqualTo("Learn more")
        }
        assertThat(brandCartUsBrandRetailerUser1.insiderInformationMessage).isEqualTo(brandCartUsBrandRetailerUser1.insiderInformationMessages.single())

        val brandCartsRetailerUser2 = retailerUser2.getCart().brandCarts

        // non-FD messaging
        val brandCartLocalBrandRetailerUser2 = brandCartsRetailerUser2.single { it.brandToken == localBrand.token.id }
        assertThat(brandCartLocalBrandRetailerUser2.insiderBenefits).isEqualTo(freeShippingBenefit)
        with(brandCartLocalBrandRetailerUser2.insiderInformationMessages.single()) {
            assertThat(type).isEqualTo(INSIDER_UPSELL)
            assertThat(text).isEqualTo("Unlock <b><span style=\"color:#36676A\">free shipping</span></b> on thousands of brands with an Insider membership. Free for 30 days.")
            assertThat(iconUrl).isEqualTo("https://cdn.faire.com/fastly/f71aef145f83ff280fc4721e9891669db01be9c0f63634e442ac84b77a05f630.png")
            assertThat(backgroundColor).isEqualTo("F2F5F5")
            assertThat(ctaText).isEqualTo("Learn more")
        }
        assertThat(brandCartLocalBrandRetailerUser2.insiderInformationMessage).isEqualTo(brandCartLocalBrandRetailerUser2.insiderInformationMessages.single())

        // show the same banner as no-FD retailers when there are both free shipping and free duties benefits
        val brandCartUsBrandRetailerUser2 = brandCartsRetailerUser2.single { it.brandToken == usBrand.token.id }
        assertThat(brandCartUsBrandRetailerUser2.insiderBenefits).isEqualTo(freeShippingAndDutiesBenefit)
        with(brandCartUsBrandRetailerUser2.insiderInformationMessages.single()) {
            assertThat(type).isEqualTo(INSIDER_UPSELL)
            assertThat(text).isEqualTo("Unlock <b><span style=\"color:#36676A\">free shipping and duties</span></b> on thousands of brands with an Insider membership. Free for 30 days.")
            assertThat(iconUrl).isEqualTo("https://cdn.faire.com/fastly/f71aef145f83ff280fc4721e9891669db01be9c0f63634e442ac84b77a05f630.png")
            assertThat(backgroundColor).isEqualTo("F2F5F5")
            assertThat(ctaText).isEqualTo("Learn more")
        }
        assertThat(brandCartUsBrandRetailerUser2.insiderInformationMessage).isEqualTo(brandCartUsBrandRetailerUser2.insiderInformationMessages.single())
    }

    @Test
    fun `INSIDER_UPSELL message is populated properly for Faire direct retailer - threshold`() {
        val localBrand = testSetupHelper.createBrand(
            basedInCountry = GBR,
            shipsFromCountry = GBR,
            inferredShipsFromCountry = GBR,
        )
        val usBrand = testSetupHelper.createBrand(
            basedInCountry = USA,
            shipsFromCountry = USA,
            inferredShipsFromCountry = USA,
        )

        // FD relationship with localBrand
        val retailerUser1 = retailerUserTesterFactory.create(country = GBR, currency = GBP)
        membershipUtils.configureAllMembershipBuckets()
        membershipUtils.grantMembershipEligibility(
            retailerUser1.retailerToken,
            MembershipEligibility.MOCK_GBR_PROFITABILITY,
        )
        createFaireDirectRelationship(
            brandToken = localBrand.token,
            retailerToken = retailerUser1.retailerToken,
        )

        // FD relationship with usBrand
        val retailerUser2 = retailerUserTesterFactory.create(country = GBR, currency = GBP)
        membershipUtils.configureAllMembershipBuckets()
        membershipUtils.grantMembershipEligibility(
            retailerUser2.retailerToken,
            MembershipEligibility.MOCK_GBR_PROFITABILITY,
        )

        createFaireDirectRelationship(
            brandToken = usBrand.token,
            retailerToken = retailerUser2.retailerToken,
        )

        val localBrandProduct = testSetupHelper.publishProduct(brandToken = localBrand.token)
        val localBrandProductOption = testSetupHelper.createProductOption(
            productToken = localBrandProduct.token,
            prices = listOf(
                ProductOption.Price(
                    geoConstraint = USA_GEOCONSTRAINT,
                    wholesalePrice = moneyOf(10_00L, GBP),
                    retailPrice = moneyOf(20_00L, GBP),
                ),
            ),
        )
        val usBrandProduct = testSetupHelper.publishProduct(brandToken = usBrand.token)
        val usBrandProductOption = testSetupHelper.createProductOption(
            productToken = usBrandProduct.token,
            prices = listOf(
                ProductOption.Price(
                    geoConstraint = USA_GEOCONSTRAINT,
                    wholesalePrice = moneyOf(10_00L, GBP),
                    retailPrice = moneyOf(20_00L, GBP),
                ),
            ),
        )

        val freeShippingWithThresholdBenefit = ApplicableMembershipBenefits(
            benefits = listOf(INSIDER_FREE_SHIPPING_WITH_THRESHOLD),
            minimumOrderAmount = moneyOf(300_00L, GBP),
        )

        val freeShippingAndDutiesWithThresholdBenefit = ApplicableMembershipBenefits(
            benefits = listOf(
                INSIDER_FREE_DUTIES_WITH_THRESHOLD,
                INSIDER_FREE_SHIPPING_WITH_THRESHOLD,
            ),
            minimumOrderAmount = moneyOf(300_00L, GBP),
        )

        testSetupHelper.addInsiderBenefitsForRetailer(
            retailerUser1.retailerToken,
            localBrand.token,
            applicableBenefits = freeShippingWithThresholdBenefit,
        )

        testSetupHelper.addInsiderBenefitsForRetailer(
            retailerUser2.retailerToken,
            usBrand.token,
            applicableBenefits = freeShippingAndDutiesWithThresholdBenefit,
        )

        // threshold unmet, still need £300 - £10 = £290 more
        retailerUser1.addToCart(localBrandProduct, localBrandProductOption, quantity = 1L)
        retailerUser2.addToCart(usBrandProduct, usBrandProductOption, quantity = 1L)
        val brandCartsRetailerUser1ThresholdUnmet = retailerUser1.getCart().brandCarts
        val brandCartsRetailerUser2ThresholdUnmet = retailerUser2.getCart().brandCarts

        // don't show INSIDER_UPSELL banner when there is only free shipping benefit
        val brandCartLocalBrandRetailerUser1ThresholdUnmet =
            brandCartsRetailerUser1ThresholdUnmet.single { it.brandToken == localBrand.token.id }
        assertThat(brandCartLocalBrandRetailerUser1ThresholdUnmet.insiderBenefits).isEqualTo(
            freeShippingWithThresholdBenefit,
        )
        assertThat(brandCartLocalBrandRetailerUser1ThresholdUnmet.insiderInformationMessages).isEmpty()
        assertThat(brandCartLocalBrandRetailerUser1ThresholdUnmet.insiderInformationMessage).isNull()

        // show the same banner as non-FD retailers when there are both free shipping and free duties benefits
        val brandCartUsBrandRetailerUser2ThresholdUnmet =
            brandCartsRetailerUser2ThresholdUnmet.single { it.brandToken == usBrand.token.id }
        assertThat(brandCartUsBrandRetailerUser2ThresholdUnmet.insiderBenefits).isEqualTo(
            freeShippingAndDutiesWithThresholdBenefit,
        )
        with(brandCartUsBrandRetailerUser2ThresholdUnmet.insiderInformationMessages.single()) {
            assertThat(type).isEqualTo(INSIDER_UPSELL)
            assertThat(text).isEqualTo("<b><span style=\"color:#36676A\">Free shipping and duties</span></b> if you spend £290 more. Only with an Insider membership. Free for 30 days.")
            assertThat(iconUrl).isEqualTo("https://cdn.faire.com/fastly/f71aef145f83ff280fc4721e9891669db01be9c0f63634e442ac84b77a05f630.png")
            assertThat(backgroundColor).isEqualTo("F2F5F5")
            assertThat(ctaText).isEqualTo("Learn more")
        }
        assertThat(brandCartUsBrandRetailerUser2ThresholdUnmet.insiderInformationMessage).isEqualTo(brandCartUsBrandRetailerUser2ThresholdUnmet.insiderInformationMessages.single())

        // threshold met
        retailerUser1.addToCart(localBrandProduct, localBrandProductOption, quantity = 30L)
        retailerUser2.addToCart(usBrandProduct, usBrandProductOption, quantity = 30L)
        val brandCartsRetailerUser1ThresholdMet = retailerUser1.getCart().brandCarts
        val brandCartsRetailerUser2ThresholdMet = retailerUser2.getCart().brandCarts

        val brandCartLocalBrandRetailerUser1ThresholdMet =
            brandCartsRetailerUser1ThresholdMet.single { it.brandToken == localBrand.token.id }
        assertThat(brandCartLocalBrandRetailerUser1ThresholdMet.insiderBenefits).isEqualTo(
            freeShippingWithThresholdBenefit,
        )
        assertThat(brandCartLocalBrandRetailerUser1ThresholdMet.insiderInformationMessages).isEmpty()
        assertThat(brandCartLocalBrandRetailerUser1ThresholdMet.insiderInformationMessage).isNull()

        val brandCartLocalBrandRetailerUser2ThresholdMet =
            brandCartsRetailerUser2ThresholdMet.single { it.brandToken == usBrand.token.id }
        assertThat(brandCartLocalBrandRetailerUser2ThresholdMet.insiderBenefits).isEqualTo(
            freeShippingAndDutiesWithThresholdBenefit,
        )
        with(brandCartLocalBrandRetailerUser2ThresholdMet.insiderInformationMessages.single()) {
            assertThat(type).isEqualTo(INSIDER_UPSELL)
            assertThat(text).isEqualTo("<b><span style=\"color:#36676A\">Free shipping and duties</span></b> available with an Insider membership! Try Insider, free for 30 days.")
            assertThat(iconUrl).isEqualTo("https://cdn.faire.com/fastly/f71aef145f83ff280fc4721e9891669db01be9c0f63634e442ac84b77a05f630.png")
            assertThat(backgroundColor).isEqualTo("F2F5F5")
            assertThat(ctaText).isEqualTo("Learn more")
        }
        assertThat(brandCartLocalBrandRetailerUser2ThresholdMet.insiderInformationMessage).isEqualTo(brandCartLocalBrandRetailerUser2ThresholdMet.insiderInformationMessages.single())
    }

    private fun createFaireDirectRelationship(
        brandToken: Token<BRAND>,
        retailerToken: Token<RETAILER>,
    ) {
        testSetupHelper.createBrandRelationship(
            brandToken,
            retailerToken,
            confirmedAt = clock.currentDateTime(),
        )

        testSetupHelper.createElevateSignupDiscount(
            retailerToken,
            brandToken,
            amount = moneyOf(70_00, GBP),
            expiresAt = clock.currentDateTime().plusDays(30),
            freeShippingUntil = clock.currentDateTime().plusYears(1),
        )
    }
}
