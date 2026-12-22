package com.faire.carts.actions

import com.faire.address.Country.GBR
import com.faire.address.Country.USA
import com.faire.address.GeoConstraints.USA_GEOCONSTRAINT
import com.faire.carts.MembershipTestUtils
import com.faire.carts.MembershipTestUtils.Companion.MOCK_GBR_PROFITABILITY_BUCKET_NAME
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.retailers.RetailerUserTester
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_FREE_DUTIES_WITH_THRESHOLD
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_FREE_SHIPPING_WITH_THRESHOLD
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
internal class GetCartInsiderThresholdUpsellTest {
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

    @BeforeEach
    fun pinInsiderPaletteSwapControl() {
        settingsMutator.writeSingleValue(INSIDER_PALETTE_SWAP_XP_261202, false)
    }

    @Test
    fun `eligible retailer sees NUX Insider upsell banner copy with threshold`() {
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
            benefits = listOf(INSIDER_FREE_DUTIES_WITH_THRESHOLD, INSIDER_FREE_SHIPPING_WITH_THRESHOLD),
            minimumOrderAmount = moneyOf(300_00L, GBP),
        )

        testSetupHelper.addInsiderBenefitsForRetailer(
            retailerUser.retailerToken,
            localBrand.token,
            applicableBenefits = freeShippingWithThresholdBenefit,
        )

        testSetupHelper.addInsiderBenefitsForRetailer(
            retailerUser.retailerToken,
            usBrand.token,
            applicableBenefits = freeShippingAndDutiesWithThresholdBenefit,
        )

        // threshold unmet, still need £300 - £10 = £290 more
        retailerUser.addToCart(localBrandProduct, localBrandProductOption, quantity = 1L)
        retailerUser.addToCart(usBrandProduct, usBrandProductOption, quantity = 1L)
        val brandCartsThresholdUnmet = retailerUser.getCart().brandCarts

        val brandCartLocalBrandThresholdUnmet = brandCartsThresholdUnmet.single { it.brandToken == localBrand.token.id }
        assertThat(brandCartLocalBrandThresholdUnmet.insiderBenefits).isEqualTo(freeShippingWithThresholdBenefit)
        with(brandCartLocalBrandThresholdUnmet.insiderInformationMessages.single()) {
            assertThat(type).isEqualTo(INSIDER_UPSELL)
            assertThat(text).isEqualTo("<b><span style=\"color:#36676A\">Free shipping</span></b> if you spend £290 more. Only with an Insider membership. Free for 30 days.")
            assertThat(iconUrl).isEqualTo("https://cdn.faire.com/fastly/f71aef145f83ff280fc4721e9891669db01be9c0f63634e442ac84b77a05f630.png")
            assertThat(backgroundColor).isEqualTo("F2F5F5")
            assertThat(ctaText).isEqualTo("Learn more")
            assertThat(helpLink).isEqualTo("https://www.faire.com/user/insider/info")
        }
        assertThat(brandCartLocalBrandThresholdUnmet.insiderInformationMessage).isEqualTo(brandCartLocalBrandThresholdUnmet.insiderInformationMessages.single())

        val brandCartUsBrandThresholdUnmet = brandCartsThresholdUnmet.single { it.brandToken == usBrand.token.id }
        assertThat(brandCartUsBrandThresholdUnmet.insiderBenefits).isEqualTo(freeShippingAndDutiesWithThresholdBenefit)
        with(brandCartUsBrandThresholdUnmet.insiderInformationMessages.single()) {
            assertThat(type).isEqualTo(INSIDER_UPSELL)
            assertThat(text).isEqualTo("<b><span style=\"color:#36676A\">Free shipping and duties</span></b> if you spend £290 more. Only with an Insider membership. Free for 30 days.")
            assertThat(iconUrl).isEqualTo("https://cdn.faire.com/fastly/f71aef145f83ff280fc4721e9891669db01be9c0f63634e442ac84b77a05f630.png")
            assertThat(backgroundColor).isEqualTo("F2F5F5")
            assertThat(ctaText).isEqualTo("Learn more")
            assertThat(helpLink).isEqualTo("https://www.faire.com/user/insider/info")
        }
        assertThat(brandCartUsBrandThresholdUnmet.insiderInformationMessage).isEqualTo(brandCartUsBrandThresholdUnmet.insiderInformationMessages.single())

        // threshold met
        retailerUser.addToCart(localBrandProduct, localBrandProductOption, quantity = 30L)
        retailerUser.addToCart(usBrandProduct, usBrandProductOption, quantity = 30L)
        val brandCartsThresholdMet = retailerUser.getCart().brandCarts

        val brandCartLocalBrandThresholdMet = brandCartsThresholdMet.single { it.brandToken == localBrand.token.id }
        assertThat(brandCartLocalBrandThresholdMet.insiderBenefits).isEqualTo(freeShippingWithThresholdBenefit)
        with(brandCartLocalBrandThresholdMet.insiderInformationMessages.single()) {
            assertThat(type).isEqualTo(INSIDER_UPSELL)
            assertThat(text).isEqualTo("<b><span style=\"color:#36676A\">Free shipping</span></b> available with an Insider membership! Try Insider, free for 30 days.")
            assertThat(iconUrl).isEqualTo("https://cdn.faire.com/fastly/f71aef145f83ff280fc4721e9891669db01be9c0f63634e442ac84b77a05f630.png")
            assertThat(backgroundColor).isEqualTo("F2F5F5")
            assertThat(ctaText).isEqualTo("Learn more")
            assertThat(helpLink).isEqualTo("https://www.faire.com/user/insider/info")
        }
        assertThat(brandCartLocalBrandThresholdMet.insiderInformationMessage).isEqualTo(brandCartLocalBrandThresholdMet.insiderInformationMessages.single())

        val brandCartUsBrandThresholdMet = brandCartsThresholdMet.single { it.brandToken == usBrand.token.id }
        assertThat(brandCartUsBrandThresholdMet.insiderBenefits).isEqualTo(freeShippingAndDutiesWithThresholdBenefit)
        with(brandCartUsBrandThresholdMet.insiderInformationMessages.single()) {
            assertThat(type).isEqualTo(INSIDER_UPSELL)
            assertThat(text).isEqualTo("<b><span style=\"color:#36676A\">Free shipping and duties</span></b> available with an Insider membership! Try Insider, free for 30 days.")
            assertThat(iconUrl).isEqualTo("https://cdn.faire.com/fastly/f71aef145f83ff280fc4721e9891669db01be9c0f63634e442ac84b77a05f630.png")
            assertThat(backgroundColor).isEqualTo("F2F5F5")
            assertThat(ctaText).isEqualTo("Learn more")
            assertThat(helpLink).isEqualTo("https://www.faire.com/user/insider/info")
        }
        assertThat(brandCartUsBrandThresholdMet.insiderInformationMessage).isEqualTo(brandCartUsBrandThresholdMet.insiderInformationMessages.single())

        // retailer no longer sees the upsell banner after enrolling into Insider
        settingsMutator.writeSingleValue(RETAILER_EUROPEAN_BRAND_CO_FUNDED_SUBSIDIES_AVAILABLE, true)
        membershipUtils.enrollInInsider(retailerUser.retailerToken, MOCK_GBR_PROFITABILITY_BUCKET_NAME)

        val brandCartsEnrolled = retailerUser.getCart().brandCarts

        val brandCartLocalBrandEnrolled = brandCartsEnrolled.single { it.brandToken == localBrand.token.id }
        assertThat(brandCartLocalBrandEnrolled.insiderBenefits).isEqualTo(freeShippingWithThresholdBenefit)

        val brandCartUsBrandEnrolled = brandCartsEnrolled.single { it.brandToken == usBrand.token.id }
        assertThat(brandCartUsBrandEnrolled.insiderBenefits).isEqualTo(freeShippingAndDutiesWithThresholdBenefit)
    }

    @Test
    fun `eligible retailer sees NUX Insider upsell banner copy with threshold - trial in months`() {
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
            benefits = listOf(INSIDER_FREE_DUTIES_WITH_THRESHOLD, INSIDER_FREE_SHIPPING_WITH_THRESHOLD),
            minimumOrderAmount = moneyOf(300_00L, GBP),
        )

        testSetupHelper.addInsiderBenefitsForRetailer(
            retailerUser.retailerToken,
            localBrand.token,
            applicableBenefits = freeShippingWithThresholdBenefit,
        )

        testSetupHelper.addInsiderBenefitsForRetailer(
            retailerUser.retailerToken,
            usBrand.token,
            applicableBenefits = freeShippingAndDutiesWithThresholdBenefit,
        )

        // threshold unmet, still need £300 - £10 = £290 more
        retailerUser.addToCart(localBrandProduct, localBrandProductOption, quantity = 1L)
        retailerUser.addToCart(usBrandProduct, usBrandProductOption, quantity = 1L)
        val brandCartsThresholdUnmet = retailerUser.getCart().brandCarts

        val brandCartLocalBrandThresholdUnmet = brandCartsThresholdUnmet.single { it.brandToken == localBrand.token.id }
        assertThat(brandCartLocalBrandThresholdUnmet.insiderBenefits).isEqualTo(freeShippingWithThresholdBenefit)
        with(brandCartLocalBrandThresholdUnmet.insiderInformationMessages.single()) {
            assertThat(type).isEqualTo(INSIDER_UPSELL)
            assertThat(text).isEqualTo("<b><span style=\"color:#36676A\">Free shipping</span></b> if you spend £290 more. Only with an Insider membership. Free for 3 months.")
            assertThat(iconUrl).isEqualTo("https://cdn.faire.com/fastly/f71aef145f83ff280fc4721e9891669db01be9c0f63634e442ac84b77a05f630.png")
            assertThat(backgroundColor).isEqualTo("F2F5F5")
            assertThat(ctaText).isEqualTo("Learn more")
            assertThat(helpLink).isEqualTo("https://www.faire.com/user/insider/info")
        }
        assertThat(brandCartLocalBrandThresholdUnmet.insiderInformationMessage).isEqualTo(brandCartLocalBrandThresholdUnmet.insiderInformationMessages.single())

        val brandCartUsBrandThresholdUnmet = brandCartsThresholdUnmet.single { it.brandToken == usBrand.token.id }
        assertThat(brandCartUsBrandThresholdUnmet.insiderBenefits).isEqualTo(freeShippingAndDutiesWithThresholdBenefit)
        with(brandCartUsBrandThresholdUnmet.insiderInformationMessages.single()) {
            assertThat(type).isEqualTo(INSIDER_UPSELL)
            assertThat(text).isEqualTo("<b><span style=\"color:#36676A\">Free shipping and duties</span></b> if you spend £290 more. Only with an Insider membership. Free for 3 months.")
            assertThat(iconUrl).isEqualTo("https://cdn.faire.com/fastly/f71aef145f83ff280fc4721e9891669db01be9c0f63634e442ac84b77a05f630.png")
            assertThat(backgroundColor).isEqualTo("F2F5F5")
            assertThat(ctaText).isEqualTo("Learn more")
            assertThat(helpLink).isEqualTo("https://www.faire.com/user/insider/info")
        }
        assertThat(brandCartUsBrandThresholdUnmet.insiderInformationMessage).isEqualTo(brandCartUsBrandThresholdUnmet.insiderInformationMessages.single())

        // threshold met
        retailerUser.addToCart(localBrandProduct, localBrandProductOption, quantity = 30L)
        retailerUser.addToCart(usBrandProduct, usBrandProductOption, quantity = 30L)
        val brandCartsThresholdMet = retailerUser.getCart().brandCarts

        val brandCartLocalBrandThresholdMet = brandCartsThresholdMet.single { it.brandToken == localBrand.token.id }
        assertThat(brandCartLocalBrandThresholdMet.insiderBenefits).isEqualTo(freeShippingWithThresholdBenefit)
        with(brandCartLocalBrandThresholdMet.insiderInformationMessages.single()) {
            assertThat(type).isEqualTo(INSIDER_UPSELL)
            assertThat(text).isEqualTo("<b><span style=\"color:#36676A\">Free shipping</span></b> available with an Insider membership! Try Insider, free for 3 months.")
            assertThat(iconUrl).isEqualTo("https://cdn.faire.com/fastly/f71aef145f83ff280fc4721e9891669db01be9c0f63634e442ac84b77a05f630.png")
            assertThat(backgroundColor).isEqualTo("F2F5F5")
            assertThat(ctaText).isEqualTo("Learn more")
        }
        assertThat(brandCartLocalBrandThresholdMet.insiderInformationMessage).isEqualTo(brandCartLocalBrandThresholdMet.insiderInformationMessages.single())

        val brandCartUsBrandThresholdMet = brandCartsThresholdMet.single { it.brandToken == usBrand.token.id }
        assertThat(brandCartUsBrandThresholdMet.insiderBenefits).isEqualTo(freeShippingAndDutiesWithThresholdBenefit)
        with(brandCartUsBrandThresholdMet.insiderInformationMessages.single()) {
            assertThat(type).isEqualTo(INSIDER_UPSELL)
            assertThat(text).isEqualTo("<b><span style=\"color:#36676A\">Free shipping and duties</span></b> available with an Insider membership! Try Insider, free for 3 months.")
            assertThat(iconUrl).isEqualTo("https://cdn.faire.com/fastly/f71aef145f83ff280fc4721e9891669db01be9c0f63634e442ac84b77a05f630.png")
            assertThat(backgroundColor).isEqualTo("F2F5F5")
            assertThat(ctaText).isEqualTo("Learn more")
        }
        assertThat(brandCartUsBrandThresholdMet.insiderInformationMessage).isEqualTo(brandCartUsBrandThresholdMet.insiderInformationMessages.single())

        // retailer no longer sees the upsell banner after enrolling into Insider
        settingsMutator.writeSingleValue(RETAILER_EUROPEAN_BRAND_CO_FUNDED_SUBSIDIES_AVAILABLE, true)
        membershipUtils.enrollInInsider(retailerUser.retailerToken, MOCK_GBR_PROFITABILITY_BUCKET_NAME)

        val brandCartsEnrolled = retailerUser.getCart().brandCarts

        val brandCartLocalBrandEnrolled = brandCartsEnrolled.single { it.brandToken == localBrand.token.id }
        assertThat(brandCartLocalBrandEnrolled.insiderBenefits).isEqualTo(freeShippingWithThresholdBenefit)

        val brandCartUsBrandEnrolled = brandCartsEnrolled.single { it.brandToken == usBrand.token.id }
        assertThat(brandCartUsBrandEnrolled.insiderBenefits).isEqualTo(freeShippingAndDutiesWithThresholdBenefit)
    }

    @Test
    fun `eligible retailer sees NUX message on mobile - threshold and trial in days`() {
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
            benefits = listOf(INSIDER_FREE_DUTIES_WITH_THRESHOLD, INSIDER_FREE_SHIPPING_WITH_THRESHOLD),
            minimumOrderAmount = moneyOf(300_00L, GBP),
        )

        testSetupHelper.addInsiderBenefitsForRetailer(
            retailerUser.retailerToken,
            localBrand.token,
            applicableBenefits = freeShippingWithThresholdBenefit,
        )

        testSetupHelper.addInsiderBenefitsForRetailer(
            retailerUser.retailerToken,
            usBrand.token,
            applicableBenefits = freeShippingAndDutiesWithThresholdBenefit,
        )

        actionScopedRequestInformationProvider.asMobileClient {
            // threshold unmet, still need £300 - £10 = £290 more
            retailerUser.addToCart(localBrandProduct, localBrandProductOption, quantity = 1L)
            retailerUser.addToCart(usBrandProduct, usBrandProductOption, quantity = 1L)
            val brandCartsThresholdUnmet = retailerUser.getCart().brandCarts

            val brandCartLocalBrandThresholdUnmet = brandCartsThresholdUnmet.single { it.brandToken == localBrand.token.id }
            assertThat(brandCartLocalBrandThresholdUnmet.insiderBenefits).isEqualTo(freeShippingWithThresholdBenefit)
            with(brandCartLocalBrandThresholdUnmet.insiderInformationMessages.single()) {
                assertThat(type).isEqualTo(INSIDER_UPSELL)
                assertThat(text).isEqualTo("<b><span style=\"color:#36676A\">Free shipping</span></b> if you spend £290 more. Only with an Insider membership. Free for 30 days.")
                assertThat(iconUrl).isEqualTo("https://cdn.faire.com/fastly/f71aef145f83ff280fc4721e9891669db01be9c0f63634e442ac84b77a05f630.png")
                assertThat(backgroundColor).isEqualTo("F2F5F5")
                assertThat(ctaText).isEqualTo("Learn more")
                assertThat(helpLink).isEqualTo("https://www.faire.com/user/insider/info/enrol")
            }
            assertThat(brandCartLocalBrandThresholdUnmet.insiderInformationMessage).isEqualTo(brandCartLocalBrandThresholdUnmet.insiderInformationMessages.single())

            val brandCartUsBrandThresholdUnmet = brandCartsThresholdUnmet.single { it.brandToken == usBrand.token.id }
            assertThat(brandCartUsBrandThresholdUnmet.insiderBenefits).isEqualTo(freeShippingAndDutiesWithThresholdBenefit)
            with(brandCartUsBrandThresholdUnmet.insiderInformationMessages.single()) {
                assertThat(type).isEqualTo(INSIDER_UPSELL)
                assertThat(text).isEqualTo("<b><span style=\"color:#36676A\">Free shipping and duties</span></b> if you spend £290 more. Only with an Insider membership. Free for 30 days.")
                assertThat(iconUrl).isEqualTo("https://cdn.faire.com/fastly/f71aef145f83ff280fc4721e9891669db01be9c0f63634e442ac84b77a05f630.png")
                assertThat(backgroundColor).isEqualTo("F2F5F5")
                assertThat(ctaText).isEqualTo("Learn more")
                assertThat(helpLink).isEqualTo("https://www.faire.com/user/insider/info/enrol")
            }
            assertThat(brandCartUsBrandThresholdUnmet.insiderInformationMessage).isEqualTo(brandCartUsBrandThresholdUnmet.insiderInformationMessages.single())

            // threshold met
            retailerUser.addToCart(localBrandProduct, localBrandProductOption, quantity = 30L)
            retailerUser.addToCart(usBrandProduct, usBrandProductOption, quantity = 30L)
            val brandCartsThresholdMet = retailerUser.getCart().brandCarts

            val brandCartLocalBrandThresholdMet = brandCartsThresholdMet.single { it.brandToken == localBrand.token.id }
            assertThat(brandCartLocalBrandThresholdMet.insiderBenefits).isEqualTo(freeShippingWithThresholdBenefit)
            with(brandCartLocalBrandThresholdMet.insiderInformationMessages.single()) {
                assertThat(type).isEqualTo(INSIDER_UPSELL)
                assertThat(text).isEqualTo("<b><span style=\"color:#36676A\">Free shipping</span></b> available with an Insider membership! Try Insider, free for 30 days.")
                assertThat(iconUrl).isEqualTo("https://cdn.faire.com/fastly/f71aef145f83ff280fc4721e9891669db01be9c0f63634e442ac84b77a05f630.png")
                assertThat(backgroundColor).isEqualTo("F2F5F5")
                assertThat(ctaText).isEqualTo("Learn more")
                assertThat(helpLink).isEqualTo("https://www.faire.com/user/insider/info/enrol")
            }
            assertThat(brandCartLocalBrandThresholdMet.insiderInformationMessage).isEqualTo(brandCartLocalBrandThresholdMet.insiderInformationMessages.single())

            val brandCartUsBrandThresholdMet = brandCartsThresholdMet.single { it.brandToken == usBrand.token.id }
            assertThat(brandCartUsBrandThresholdMet.insiderBenefits).isEqualTo(freeShippingAndDutiesWithThresholdBenefit)
            with(brandCartUsBrandThresholdMet.insiderInformationMessages.single()) {
                assertThat(type).isEqualTo(INSIDER_UPSELL)
                assertThat(text).isEqualTo("<b><span style=\"color:#36676A\">Free shipping and duties</span></b> available with an Insider membership! Try Insider, free for 30 days.")
                assertThat(iconUrl).isEqualTo("https://cdn.faire.com/fastly/f71aef145f83ff280fc4721e9891669db01be9c0f63634e442ac84b77a05f630.png")
                assertThat(backgroundColor).isEqualTo("F2F5F5")
                assertThat(ctaText).isEqualTo("Learn more")
                assertThat(helpLink).isEqualTo("https://www.faire.com/user/insider/info/enrol")
            }
            assertThat(brandCartUsBrandThresholdMet.insiderInformationMessage).isEqualTo(brandCartUsBrandThresholdMet.insiderInformationMessages.single())
        }
    }

    @Test
    fun `eligible retailer sees NUX Insider upsell banner copy on mobile - threshold and trial in months`() {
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
            benefits = listOf(INSIDER_FREE_DUTIES_WITH_THRESHOLD, INSIDER_FREE_SHIPPING_WITH_THRESHOLD),
            minimumOrderAmount = moneyOf(300_00L, GBP),
        )

        testSetupHelper.addInsiderBenefitsForRetailer(
            retailerUser.retailerToken,
            localBrand.token,
            applicableBenefits = freeShippingWithThresholdBenefit,
        )

        testSetupHelper.addInsiderBenefitsForRetailer(
            retailerUser.retailerToken,
            usBrand.token,
            applicableBenefits = freeShippingAndDutiesWithThresholdBenefit,
        )

        actionScopedRequestInformationProvider.asMobileClient {
            // threshold unmet, still need £300 - £10 = £290 more
            retailerUser.addToCart(localBrandProduct, localBrandProductOption, quantity = 1L)
            retailerUser.addToCart(usBrandProduct, usBrandProductOption, quantity = 1L)
            val brandCartsThresholdUnmet = retailerUser.getCart().brandCarts

            val brandCartLocalBrandThresholdUnmet = brandCartsThresholdUnmet.single { it.brandToken == localBrand.token.id }
            assertThat(brandCartLocalBrandThresholdUnmet.insiderBenefits).isEqualTo(freeShippingWithThresholdBenefit)
            with(brandCartLocalBrandThresholdUnmet.insiderInformationMessages.single()) {
                assertThat(type).isEqualTo(INSIDER_UPSELL)
                assertThat(text).isEqualTo("<b><span style=\"color:#36676A\">Free shipping</span></b> if you spend £290 more. Only with an Insider membership. Free for 3 months.")
                assertThat(iconUrl).isEqualTo("https://cdn.faire.com/fastly/f71aef145f83ff280fc4721e9891669db01be9c0f63634e442ac84b77a05f630.png")
                assertThat(backgroundColor).isEqualTo("F2F5F5")
                assertThat(ctaText).isEqualTo("Learn more")
                assertThat(helpLink).isEqualTo("https://www.faire.com/user/insider/info/enrol")
            }
            assertThat(brandCartLocalBrandThresholdUnmet.insiderInformationMessage).isEqualTo(brandCartLocalBrandThresholdUnmet.insiderInformationMessages.single())

            val brandCartUsBrandThresholdUnmet = brandCartsThresholdUnmet.single { it.brandToken == usBrand.token.id }
            assertThat(brandCartUsBrandThresholdUnmet.insiderBenefits).isEqualTo(freeShippingAndDutiesWithThresholdBenefit)
            with(brandCartUsBrandThresholdUnmet.insiderInformationMessages.single()) {
                assertThat(type).isEqualTo(INSIDER_UPSELL)
                assertThat(text).isEqualTo("<b><span style=\"color:#36676A\">Free shipping and duties</span></b> if you spend £290 more. Only with an Insider membership. Free for 3 months.")
                assertThat(iconUrl).isEqualTo("https://cdn.faire.com/fastly/f71aef145f83ff280fc4721e9891669db01be9c0f63634e442ac84b77a05f630.png")
                assertThat(backgroundColor).isEqualTo("F2F5F5")
                assertThat(ctaText).isEqualTo("Learn more")
                assertThat(helpLink).isEqualTo("https://www.faire.com/user/insider/info/enrol")
            }
            assertThat(brandCartUsBrandThresholdUnmet.insiderInformationMessage).isEqualTo(brandCartUsBrandThresholdUnmet.insiderInformationMessages.single())

            // threshold met
            retailerUser.addToCart(localBrandProduct, localBrandProductOption, quantity = 30L)
            retailerUser.addToCart(usBrandProduct, usBrandProductOption, quantity = 30L)
            val brandCartsThresholdMet = retailerUser.getCart().brandCarts

            val brandCartLocalBrandThresholdMet = brandCartsThresholdMet.single { it.brandToken == localBrand.token.id }
            assertThat(brandCartLocalBrandThresholdMet.insiderBenefits).isEqualTo(freeShippingWithThresholdBenefit)
            with(brandCartLocalBrandThresholdMet.insiderInformationMessages.single()) {
                assertThat(type).isEqualTo(INSIDER_UPSELL)
                assertThat(text).isEqualTo("<b><span style=\"color:#36676A\">Free shipping</span></b> available with an Insider membership! Try Insider, free for 3 months.")
                assertThat(iconUrl).isEqualTo("https://cdn.faire.com/fastly/f71aef145f83ff280fc4721e9891669db01be9c0f63634e442ac84b77a05f630.png")
                assertThat(backgroundColor).isEqualTo("F2F5F5")
                assertThat(ctaText).isEqualTo("Learn more")
                assertThat(helpLink).isEqualTo("https://www.faire.com/user/insider/info/enrol")
            }
            assertThat(brandCartLocalBrandThresholdMet.insiderInformationMessage).isEqualTo(brandCartLocalBrandThresholdMet.insiderInformationMessages.single())

            val brandCartUsBrandThresholdMet = brandCartsThresholdMet.single { it.brandToken == usBrand.token.id }
            assertThat(brandCartUsBrandThresholdMet.insiderBenefits).isEqualTo(freeShippingAndDutiesWithThresholdBenefit)
            with(brandCartUsBrandThresholdMet.insiderInformationMessages.single()) {
                assertThat(type).isEqualTo(INSIDER_UPSELL)
                assertThat(text).isEqualTo("<b><span style=\"color:#36676A\">Free shipping and duties</span></b> available with an Insider membership! Try Insider, free for 3 months.")
                assertThat(iconUrl).isEqualTo("https://cdn.faire.com/fastly/f71aef145f83ff280fc4721e9891669db01be9c0f63634e442ac84b77a05f630.png")
                assertThat(backgroundColor).isEqualTo("F2F5F5")
                assertThat(ctaText).isEqualTo("Learn more")
                assertThat(helpLink).isEqualTo("https://www.faire.com/user/insider/info/enrol")
            }
            assertThat(brandCartUsBrandThresholdMet.insiderInformationMessage).isEqualTo(brandCartUsBrandThresholdMet.insiderInformationMessages.single())

            // retailer no longer sees the upsell banner after enrolling into Insider
            settingsMutator.writeSingleValue(RETAILER_EUROPEAN_BRAND_CO_FUNDED_SUBSIDIES_AVAILABLE, true)
            membershipUtils.enrollInInsider(retailerUser.retailerToken, MOCK_GBR_PROFITABILITY_BUCKET_NAME)

            val brandCartsEnrolled = retailerUser.getCart().brandCarts

            val brandCartLocalBrandEnrolled = brandCartsEnrolled.single { it.brandToken == localBrand.token.id }
            assertThat(brandCartLocalBrandEnrolled.insiderBenefits).isEqualTo(freeShippingWithThresholdBenefit)
            assertThat(brandCartLocalBrandEnrolled.insiderInformationMessages).isEmpty()
            assertThat(brandCartLocalBrandEnrolled.insiderInformationMessage).isNull()

            val brandCartUsBrandEnrolled = brandCartsEnrolled.single { it.brandToken == usBrand.token.id }
            assertThat(brandCartUsBrandEnrolled.insiderBenefits).isEqualTo(freeShippingAndDutiesWithThresholdBenefit)
            assertThat(brandCartUsBrandEnrolled.insiderInformationMessages).isEmpty()
            assertThat(brandCartUsBrandEnrolled.insiderInformationMessage).isNull()
        }
    }
}
