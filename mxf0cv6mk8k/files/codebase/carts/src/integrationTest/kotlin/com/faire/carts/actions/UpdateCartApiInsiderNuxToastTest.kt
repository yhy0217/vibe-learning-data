package com.faire.carts.actions

import com.faire.address.Country.USA
import com.faire.brands.BrandEvent
import com.faire.carts.MembershipTestUtils
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.ProductBuilder
import com.faire.carts.test.TestSetupProduct
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_FREE_SHIPPING
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_FREE_SHIPPING_WITH_THRESHOLD
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.InformationMessage.Type.INSIDER_UNDER_THRESHOLD
import com.faire.proto.data.InformationMessage.Type.INSIDER_UPSELL
import com.faire.proto.data.Membership
import com.faire.retailers.insider.InsiderCoreSetting
import com.faire.retailers.insider.MembershipEligibility.NAM_V4_LOW
import com.faire.settings.SettingsMutator
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * Covers the Insider NUX add-to-cart toast message returned on
 * [com.faire.proto.carts.UpdateCartResponseV2.UpdatedBrandData.insiderInformationMessage].
 *
 * Brand minimum is $50 and the product is $20/unit, so `cases` controls whether the brand minimum
 * and the Insider free-shipping threshold are reached:
 *   - cases = 1  -> $20  (below brand minimum)
 *   - cases = 5  -> $100 (above brand minimum, below a $200 Insider threshold)
 *   - cases = 11 -> $220 (above a $200 Insider threshold)
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.INSIDER)
internal class UpdateCartApiInsiderNuxToastTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var membershipUtils: MembershipTestUtils

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var retailer: RetailerUserTester
    private lateinit var brand: BrandEvent
    private lateinit var product: TestSetupProduct

    @BeforeEach
    fun setup() {
        retailer = retailerUserTesterFactory.create(country = USA, currency = USD)
        membershipUtils.configureAllMembershipBuckets()
        membershipUtils.grantMembershipEligibility(retailerToken = retailer.retailerToken, bucketCode = NAM_V4_LOW)

        brand = testSetupHelper.createBrand(
            basedInCountry = USA,
            shipsFromCountry = USA,
            inferredShipsFromCountry = USA,
            firstOrderMinimumAmountCents = 50_00L,
        )
        product = productBuilderProvider.get()
            .setPricesByWholesale(20_00L)
            .setUnitMultiplier(1L)
            .setMinOrderQuantity(1L)
            .build(brand)
    }

    @Test
    fun `evergreen, brand minimum not reached, returns advertise message`() {
        enrollEvergreen()
        setNuxTreatment(true)
        addThresholdBenefits(threshold = 200_00L)

        val message = addToCartAndGetMessage(cases = 1)

        assertThat(message?.title).isEqualTo("Free shipping over $200")
        assertThat(message?.type).isEqualTo(INSIDER_UPSELL)
        assertThat(message?.iconUrl).isNotNull()
        assertThat(message?.backgroundColor).isNotNull()
    }

    @Test
    fun `evergreen, brand minimum reached but threshold not met, returns add amount message`() {
        enrollEvergreen()
        setNuxTreatment(true)
        addThresholdBenefits(threshold = 200_00L)

        val message = addToCartAndGetMessage(cases = 5)

        assertThat(message?.title).isEqualTo("Add $100 for free shipping")
        assertThat(message?.type).isEqualTo(INSIDER_UNDER_THRESHOLD)
    }

    @Test
    fun `evergreen, threshold met, returns unlocked message`() {
        enrollEvergreen()
        setNuxTreatment(true)
        addThresholdBenefits(threshold = 200_00L)

        val message = addToCartAndGetMessage(cases = 11)

        assertThat(message?.title).isEqualTo("Free shipping unlocked")
        assertThat(message?.type).isEqualTo(INSIDER_UPSELL)
    }

    @Test
    fun `trial appends with Insider suffix`() {
        enrollTrial()
        setNuxTreatment(true)
        addThresholdBenefits(threshold = 200_00L)

        val message = addToCartAndGetMessage(cases = 1)

        assertThat(message?.title).isEqualTo("Free shipping over $200 with Insider")
    }

    @Test
    fun `T0 unconditional free shipping returns unlocked below brand minimum`() {
        enrollEvergreen()
        setNuxTreatment(true)
        addUnconditionalBenefits()

        val message = addToCartAndGetMessage(cases = 1)

        assertThat(message?.title).isEqualTo("Free shipping unlocked")
    }

    @Test
    fun `non-insider brand returns no message`() {
        enrollEvergreen()
        setNuxTreatment(true)
        // No insider benefits seeded for the brand.

        val message = addToCartAndGetMessage(cases = 1)

        assertThat(message).isNull()
    }

    @Test
    fun `not in treatment returns no message`() {
        enrollEvergreen()
        setNuxTreatment(false)
        addThresholdBenefits(threshold = 200_00L)

        val message = addToCartAndGetMessage(cases = 1)

        assertThat(message).isNull()
    }

    @Test
    fun `unenrolled retailer returns no message`() {
        setNuxTreatment(true)
        addThresholdBenefits(threshold = 200_00L)

        val message = addToCartAndGetMessage(cases = 1)

        assertThat(message).isNull()
    }

    private fun addToCartAndGetMessage(cases: Long): InformationMessage? =
        retailer.addToCart(product, cases = cases).updatedBrandData.single().insiderInformationMessage

    private fun enrollEvergreen() =
        membershipUtils.enrollInInsider(retailer.retailerToken, NAM_V4_LOW, state = Membership.State.ACTIVE)

    private fun enrollTrial() =
        membershipUtils.enrollInInsider(retailer.retailerToken, NAM_V4_LOW, state = Membership.State.TRIALING)

    private fun setNuxTreatment(enabled: Boolean) =
        settingsMutator.writeSingleValue(InsiderCoreSetting.INSIDER_NUX_XP_260508, enabled)

    private fun addThresholdBenefits(threshold: Long) {
        testSetupHelper.addInsiderBenefitsForRetailer(
            retailerToken = retailer.retailerToken,
            brandToken = brand.token,
            applicableBenefits = ApplicableMembershipBenefits(
                benefits = listOf(INSIDER_FREE_SHIPPING_WITH_THRESHOLD),
                minimumOrderAmount = moneyOf(threshold, USD),
            ),
        )
    }

    private fun addUnconditionalBenefits() {
        testSetupHelper.addInsiderBenefitsForRetailer(
            retailerToken = retailer.retailerToken,
            brandToken = brand.token,
            applicableBenefits = ApplicableMembershipBenefits(benefits = listOf(INSIDER_FREE_SHIPPING)),
        )
    }
}
