package com.faire.carts.actions

import com.faire.address.GeoConstraints.USA_GEOCONSTRAINT
import com.faire.brands.BrandEvent
import com.faire.carts.MembershipTestUtils
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.retailers.RetailerUserTester
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_FREE_SHIPPING
import com.faire.proto.data.FulfilledByFaireStatusType
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.Membership
import com.faire.proto.data.ProductOption
import com.faire.retailers.insider.InsiderCoreSetting.INSIDER_PALETTE_SWAP_XP_261202
import com.faire.retailers.insider.MembershipEligibility
import com.faire.settings.FulfilledByFaireSetting.ENABLE_INSIDER_UPSELL_UPDATES_261124
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val FAIRE_SOURCE_UPSELL_TEXT_WITHOUT_TRIAL =
    "Unlock <b><span style=\"color:#36676A\">free shipping</span></b> on every Faire Source order" +
        " with an Insider membership."

@MiskTest(startService = true)
@TagProductArea(ProductArea.FAIRE_SOURCE)
internal class GetFaireSourceCartInsiderUpsellTest {
    @MiskTestModule
    private val module = TestCartsAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var membershipTestUtils: MembershipTestUtils

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var brand1: BrandEvent
    private lateinit var brand1Product: ProductEvent
    private lateinit var brand1ProductOption: ProductOptionEvent
    private lateinit var brand2: BrandEvent
    private lateinit var brand2Product: ProductEvent
    private lateinit var brand2ProductOption: ProductOptionEvent

    @BeforeEach
    fun setup() {
        settingsMutator.writeSingleValue(INSIDER_PALETTE_SWAP_XP_261202, false)
        brand1 = testSetupHelper.createBrand(
            name = "Brand1",
            fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US,
        )
        brand1Product = testSetupHelper.publishProduct(brandToken = brand1.token)
        brand1ProductOption = testSetupHelper.createProductOption(
            productToken = brand1Product.token,
            prices = listOf(
                ProductOption.Price(
                    geoConstraint = USA_GEOCONSTRAINT,
                    wholesalePrice = moneyOf(10_00L, USD),
                    retailPrice = moneyOf(20_00L, USD),
                ),
            ),
        )

        brand2 = testSetupHelper.createBrand(
            name = "Brand2",
            fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US,
        )
        brand2Product = testSetupHelper.publishProduct(brandToken = brand2.token)
        brand2ProductOption = testSetupHelper.createProductOption(
            productToken = brand2Product.token,
            prices = listOf(
                ProductOption.Price(
                    geoConstraint = USA_GEOCONSTRAINT,
                    wholesalePrice = moneyOf(125_00L, USD),
                    retailPrice = moneyOf(249_99L, USD),
                ),
            ),
        )
    }

    @Test
    fun `insider upsell message is surfaced end-to-end for eligible non-insider when all brands share benefits`() {
        val eligibleRetailer = retailerUserTesterFactory.create()
        membershipTestUtils.configureAllMembershipBuckets()
        membershipTestUtils.grantMembershipEligibility(eligibleRetailer.retailerToken, MembershipEligibility.NAM_V4_LOW)

        val sharedBenefits = ApplicableMembershipBenefits(
            benefits = listOf(INSIDER_FREE_SHIPPING),
        )
        testSetupHelper.addInsiderBenefitsForRetailer(
            retailerToken = eligibleRetailer.retailerToken,
            brandToken = brand1.token,
            applicableBenefits = sharedBenefits,
        )
        testSetupHelper.addInsiderBenefitsForRetailer(
            retailerToken = eligibleRetailer.retailerToken,
            brandToken = brand2.token,
            applicableBenefits = sharedBenefits,
        )
        eligibleRetailer.addToCart(brand1Product, brand1ProductOption)
        eligibleRetailer.addToCart(brand2Product, brand2ProductOption)

        val response = eligibleRetailer.getFaireSourceCart(eligibleRetailer.cartToken)

        with(response.insiderInformationMessage!!) {
            assertThat(type).isEqualTo(InformationMessage.Type.INSIDER_UPSELL)
            assertThat(text).isEqualTo(
                "Unlock <b><span style=\"color:#36676A\">free shipping</span></b> on every Faire Source order" +
                    " with an Insider membership. Free for 30 days.",
            )
            assertThat(iconUrl).isEqualTo(
                "https://cdn.faire.com/fastly/f71aef145f83ff280fc4721e9891669db01be9c0f63634e442ac84b77a05f630.png",
            )
            assertThat(backgroundColor).isEqualTo("F2F5F5")
            assertThat(ctaText).isEqualTo("Learn more")
            assertThat(helpLink).isEqualTo("https://www.faire.com/user/insider/info")
        }
    }

    @Test
    fun `eligible non-insider sees the generic upsell copy when the Faire Source Insider upsell XP is off`() {
        settingsMutator.writeSingleValue(ENABLE_INSIDER_UPSELL_UPDATES_261124, false)
        val eligibleRetailer = retailerUserTesterFactory.create()
        membershipTestUtils.configureAllMembershipBuckets()
        membershipTestUtils.grantMembershipEligibility(eligibleRetailer.retailerToken, MembershipEligibility.NAM_V4_LOW)
        eligibleRetailer.fillFaireSourceCartWithSharedFreeShipping()

        val response = eligibleRetailer.getFaireSourceCart(eligibleRetailer.cartToken)

        assertThat(response.insiderInformationMessage?.text).isEqualTo(
            "Unlock <b><span style=\"color:#36676A\">free shipping</span></b> on thousands of brands" +
                " with an Insider membership. Free for 30 days.",
        )
    }

    @Test
    fun `churned retailer sees the Faire Source upsell copy with a rejoin cta`() {
        val churnedRetailer = retailerUserTesterFactory.create()
        membershipTestUtils.configureAllMembershipBuckets()
        membershipTestUtils.enrollInInsider(
            retailerToken = churnedRetailer.retailerToken,
            bucketCode = MembershipEligibility.NAM_V4_LOW,
            state = Membership.State.CANCELED,
        )
        churnedRetailer.fillFaireSourceCartWithSharedFreeShipping()

        val response = churnedRetailer.getFaireSourceCart(churnedRetailer.cartToken)

        with(response.insiderInformationMessage!!) {
            assertThat(text).isEqualTo(FAIRE_SOURCE_UPSELL_TEXT_WITHOUT_TRIAL)
            assertThat(ctaText).isEqualTo("Rejoin Insider")
        }
    }

    @Test
    fun `paused retailer sees the Faire Source upsell copy with a resume cta`() {
        val pausedRetailer = retailerUserTesterFactory.create()
        membershipTestUtils.configureAllMembershipBuckets()
        membershipTestUtils.enrollInInsider(
            retailerToken = pausedRetailer.retailerToken,
            bucketCode = MembershipEligibility.NAM_V4_LOW,
            state = Membership.State.PAUSED,
        )
        pausedRetailer.fillFaireSourceCartWithSharedFreeShipping()

        val response = pausedRetailer.getFaireSourceCart(pausedRetailer.cartToken)

        with(response.insiderInformationMessage!!) {
            assertThat(text).isEqualTo(FAIRE_SOURCE_UPSELL_TEXT_WITHOUT_TRIAL)
            assertThat(ctaText).isEqualTo("Resume membership")
        }
    }

    @Test
    fun `insiderInformationMessage is not returned for active insider but insiderLabel is still populated`() {
        val activeInsiderRetailer = retailerUserTesterFactory.create()
        membershipTestUtils.enrollInInsider(activeInsiderRetailer.retailerToken, MembershipEligibility.NAM_V4_LOW)

        val sharedBenefits = ApplicableMembershipBenefits(
            benefits = listOf(INSIDER_FREE_SHIPPING),
        )
        testSetupHelper.addInsiderBenefitsForRetailer(
            retailerToken = activeInsiderRetailer.retailerToken,
            brandToken = brand1.token,
            applicableBenefits = sharedBenefits,
        )
        testSetupHelper.addInsiderBenefitsForRetailer(
            retailerToken = activeInsiderRetailer.retailerToken,
            brandToken = brand2.token,
            applicableBenefits = sharedBenefits,
        )
        activeInsiderRetailer.addToCart(brand1Product, brand1ProductOption)
        activeInsiderRetailer.addToCart(brand2Product, brand2ProductOption)

        val response = activeInsiderRetailer.getFaireSourceCart(activeInsiderRetailer.cartToken)

        assertThat(response.insiderInformationMessage).isNull()
        // The label is still derived from the suppressed message so active insiders keep their benefit-state label.
        assertThat(response.insiderLabel?.text).isNotNull()
    }

    private fun RetailerUserTester.fillFaireSourceCartWithSharedFreeShipping() {
        val sharedBenefits = ApplicableMembershipBenefits(
            benefits = listOf(INSIDER_FREE_SHIPPING),
        )
        testSetupHelper.addInsiderBenefitsForRetailer(
            retailerToken = retailerToken,
            brandToken = brand1.token,
            applicableBenefits = sharedBenefits,
        )
        testSetupHelper.addInsiderBenefitsForRetailer(
            retailerToken = retailerToken,
            brandToken = brand2.token,
            applicableBenefits = sharedBenefits,
        )
        addToCart(brand1Product, brand1ProductOption)
        addToCart(brand2Product, brand2ProductOption)
    }
}
