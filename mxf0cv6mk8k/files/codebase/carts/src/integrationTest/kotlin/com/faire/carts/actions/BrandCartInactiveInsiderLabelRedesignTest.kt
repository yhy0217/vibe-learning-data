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
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.session.useragent.UserAgent
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_FIRST_ORDER_WAIVED_THRESHOLD
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_FREE_DUTIES
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_FREE_DUTIES_WITH_THRESHOLD
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_FREE_SHIPPING
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_FREE_SHIPPING_WITH_THRESHOLD
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.InformationMessage.Type.INSIDER_UPSELL
import com.faire.proto.data.Offer
import com.faire.retailers.insider.InsiderCoreSetting.INSIDER_PALETTE_SWAP_XP_261202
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
 * Inactive-insider (Eligible / Churned / Paused) brand-cart wiring tests for the Insider label
 * and the upsell banner produced for `InsiderInformationMessage`. The pure label decision tree
 * and per-state banner-text dispatch live in `InsiderInformationMessageGeneratorComponentTest`;
 * this class only holds the end-to-end flows that the component test cannot exercise on its own:
 * the DB-backed waived-threshold offer, the per-state upsell banner end-to-end with full
 * `decorateMessage` settings reads, and mobile-detection wiring through
 * `ActionScopedOptional<RequestInformation>`.
 *
 * For active-insider coverage see `BrandCartInsiderLabelRedesignTest`.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.INSIDER)
internal class BrandCartInactiveInsiderLabelRedesignTest {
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
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var brand: BrandEvent
    private lateinit var product: TestSetupProduct

    @BeforeEach
    fun setup() {
        settingsMutator.writeSingleValue(INSIDER_PALETTE_SWAP_XP_261202, false)
        membershipUtils.configureAllMembershipBuckets()

        brand = testSetupHelper.createBrand(
            basedInCountry = USA,
            shipsFromCountry = USA,
            inferredShipsFromCountry = USA,
            firstOrderMinimumAmountCents = 200_00L,
        )

        product = productBuilderProvider.get()
            .setPricesByWholesale(20_00L)
            .setUnitMultiplier(1L)
            .setMinOrderQuantity(1L)
            .build(brand)
    }

    @Test
    fun `eligible retailer sees strikethrough label with waived threshold offer`() {
        val retailer = createEligibleRetailer()
        testSetupHelper.addInsiderBenefitsForRetailer(
            retailerToken = retailer.retailerToken,
            brandToken = brand.token,
            applicableBenefits = ApplicableMembershipBenefits(
                benefits = listOf(INSIDER_FREE_SHIPPING, INSIDER_FIRST_ORDER_WAIVED_THRESHOLD),
                waivedMinimumOrderAmount = moneyOf(300_00, USD),
            ),
        )
        testSetupHelper.createOffer(
            retailerToken = retailer.retailerToken,
            offerName = Offer.RetailerOfferName.INSIDER_THRESHOLD_WAIVING_FOR_NEW_RETAILERS,
        )

        retailer.assertInsiderCartLabels("Free shipping <s>over \$300</s>", expectedHasWaivedThreshold = true)
        retailer.assertInsiderUpsellBanner(
            expectedBannerText = "Unlock free shipping when you join Insider. No shipping minimum on your first order.",
            expectedCtaText = "Learn more",
            expectedHasWaivedThreshold = true,
        )
    }

    @Test
    fun `eligible retailer sees free shipping label without threshold`() {
        val retailer = createEligibleRetailer()
        addBenefits(retailer, INSIDER_FREE_SHIPPING)

        retailer.assertInsiderCartLabels("Free shipping with Insider")
        retailer.assertInsiderUpsellBanner(
            expectedBannerText = "Unlock <b><span style=\"color:#36676A\">free shipping</span></b> on thousands of brands with an Insider membership. Free for 30 days.",
            expectedCtaText = "Learn more",
        )
    }

    @Test
    fun `eligible retailer sees free shipping label with threshold`() {
        val retailer = createEligibleRetailer()
        addBenefitsWithThreshold(retailer, INSIDER_FREE_SHIPPING_WITH_THRESHOLD)

        retailer.assertInsiderCartLabels("Free shipping over \$300 with Insider")
        retailer.assertInsiderUpsellBanner(
            expectedBannerText = "<b><span style=\"color:#36676A\">Free shipping</span></b> if you spend \$280 more. Only with an Insider membership. Free for 30 days.",
            expectedCtaText = "Learn more",
        )
    }

    @Test
    fun `eligible retailer hides threshold copy when threshold equals brand minimum`() {
        val retailer = createEligibleRetailer()
        addBenefitsWithCustomThreshold(
            retailer = retailer,
            threshold = moneyOf(200_00, USD),
            INSIDER_FREE_SHIPPING_WITH_THRESHOLD,
        )

        retailer.assertInsiderCartLabels("Free shipping with Insider")
        retailer.assertInsiderUpsellBanner(
            expectedBannerText = "Unlock <b><span style=\"color:#36676A\">free shipping</span></b> on thousands of brands with an Insider membership. Free for 30 days.",
            expectedCtaText = "Learn more",
        )
    }

    @Test
    fun `eligible retailer hides threshold copy when brand minimum is above threshold`() {
        val retailer = createEligibleRetailer()
        addBenefitsWithCustomThreshold(
            retailer = retailer,
            threshold = moneyOf(100_00, USD),
            INSIDER_FREE_SHIPPING_WITH_THRESHOLD,
        )

        retailer.assertInsiderCartLabels("Free shipping with Insider")
        retailer.assertInsiderUpsellBanner(
            expectedBannerText = "Unlock <b><span style=\"color:#36676A\">free shipping</span></b> on thousands of brands with an Insider membership. Free for 30 days.",
            expectedCtaText = "Learn more",
        )
    }

    @Test
    fun `eligible retailer sees free shipping and duties label without threshold`() {
        val retailer = createEligibleRetailer()
        addBenefits(retailer, INSIDER_FREE_SHIPPING, INSIDER_FREE_DUTIES)

        retailer.assertInsiderCartLabels("Free shipping & duties with Insider")
        retailer.assertInsiderUpsellBanner(
            expectedBannerText = "Unlock <b><span style=\"color:#36676A\">free shipping and duties</span></b> on thousands of brands with an Insider membership. Free for 30 days.",
            expectedCtaText = "Learn more",
        )
    }

    @Test
    fun `eligible retailer sees free shipping and duties label with threshold`() {
        val retailer = createEligibleRetailer()
        addBenefitsWithThreshold(retailer, INSIDER_FREE_SHIPPING_WITH_THRESHOLD, INSIDER_FREE_DUTIES_WITH_THRESHOLD)

        retailer.assertInsiderCartLabels("Free shipping & duties over \$300 with Insider")
        retailer.assertInsiderUpsellBanner(
            expectedBannerText = "<b><span style=\"color:#36676A\">Free shipping and duties</span></b> if you spend \$280 more. Only with an Insider membership. Free for 30 days.",
            expectedCtaText = "Learn more",
        )
    }

    @Test
    fun `eligible retailer sees free shipping label with waived threshold`() {
        val retailer = createEligibleRetailer()
        addBenefitsWithWaivedThreshold(retailer, INSIDER_FREE_SHIPPING)

        retailer.assertInsiderCartLabels(
            "Free shipping <s>over \$300</s> with Insider",
            expectedHasWaivedThreshold = true,
        )
        retailer.assertInsiderUpsellBanner(
            expectedBannerText = "<b><span style=\"color:#36676A\">Free shipping</span></b> if you spend \$280 more. Only with an Insider membership. Free for 30 days.",
            expectedCtaText = "Learn more",
            expectedHasWaivedThreshold = true,
        )
    }

    @Test
    fun `churned retailer sees free shipping label without threshold`() {
        val retailer = createChurnedRetailer()
        addBenefits(retailer, INSIDER_FREE_SHIPPING)

        retailer.assertInsiderCartLabels("Free shipping with Insider")
        retailer.assertInsiderUpsellBanner(
            expectedBannerText = "<b><span style=\"color:#36676A\">Free shipping</span></b> available with an Insider membership.",
            expectedCtaText = "Rejoin Insider",
        )
    }

    @Test
    fun `churned retailer sees free shipping label with threshold`() {
        val retailer = createChurnedRetailer()
        addBenefitsWithThreshold(retailer, INSIDER_FREE_SHIPPING_WITH_THRESHOLD)

        retailer.assertInsiderCartLabels("Free shipping over \$300 with Insider")
        retailer.assertInsiderUpsellBanner(
            expectedBannerText = "Come back to Insider and get free shipping with this order when you spend \$280 more.",
            expectedCtaText = "Rejoin Insider",
        )
    }

    @Test
    fun `churned retailer hides threshold copy when threshold equals brand minimum`() {
        val retailer = createChurnedRetailer()
        addBenefitsWithCustomThreshold(
            retailer = retailer,
            threshold = moneyOf(200_00, USD),
            INSIDER_FREE_SHIPPING_WITH_THRESHOLD,
        )

        retailer.assertInsiderCartLabels("Free shipping with Insider")
        retailer.assertInsiderUpsellBanner(
            expectedBannerText = "<b><span style=\"color:#36676A\">Free shipping</span></b> available with an Insider membership.",
            expectedCtaText = "Rejoin Insider",
        )
    }

    @Test
    fun `churned retailer hides threshold copy when brand minimum is above threshold`() {
        val retailer = createChurnedRetailer()
        addBenefitsWithCustomThreshold(
            retailer = retailer,
            threshold = moneyOf(100_00, USD),
            INSIDER_FREE_SHIPPING_WITH_THRESHOLD,
        )

        retailer.assertInsiderCartLabels("Free shipping with Insider")
        retailer.assertInsiderUpsellBanner(
            expectedBannerText = "<b><span style=\"color:#36676A\">Free shipping</span></b> available with an Insider membership.",
            expectedCtaText = "Rejoin Insider",
        )
    }

    @Test
    fun `churned retailer sees free shipping and duties label without threshold`() {
        val retailer = createChurnedRetailer()
        addBenefits(retailer, INSIDER_FREE_SHIPPING, INSIDER_FREE_DUTIES)

        retailer.assertInsiderCartLabels("Free shipping & duties with Insider")
        retailer.assertInsiderUpsellBanner(
            expectedBannerText = "<b><span style=\"color:#36676A\">Free shipping & duties</span></b> available with an Insider membership.",
            expectedCtaText = "Rejoin Insider",
        )
    }

    @Test
    fun `churned retailer sees free shipping and duties label with threshold`() {
        val retailer = createChurnedRetailer()
        addBenefitsWithThreshold(retailer, INSIDER_FREE_SHIPPING_WITH_THRESHOLD, INSIDER_FREE_DUTIES_WITH_THRESHOLD)

        retailer.assertInsiderCartLabels("Free shipping & duties over \$300 with Insider")
        retailer.assertInsiderUpsellBanner(
            expectedBannerText = "Come back to Insider and get free shipping and duties with this order when you spend \$280 more.",
            expectedCtaText = "Rejoin Insider",
        )
    }

    @Test
    fun `churned retailer sees free shipping label with waived threshold`() {
        val retailer = createChurnedRetailer()
        addBenefitsWithWaivedThreshold(retailer, INSIDER_FREE_SHIPPING)

        retailer.assertInsiderCartLabels(
            "Free shipping <s>over \$300</s> with Insider",
            expectedHasWaivedThreshold = true,
        )
        retailer.assertInsiderUpsellBanner(
            expectedBannerText = "Come back to Insider and get free shipping with this order when you spend \$280 more.",
            expectedCtaText = "Rejoin Insider",
            expectedHasWaivedThreshold = true,
        )
    }

    @Test
    fun `paused retailer sees free shipping label without threshold`() {
        val retailer = createPausedRetailer()
        addBenefits(retailer, INSIDER_FREE_SHIPPING)

        retailer.assertInsiderCartLabels("Free shipping with Insider")
        retailer.assertInsiderUpsellBanner(
            expectedBannerText = "Unlock <b>free shipping</b> on this order with an Insider membership.",
            expectedCtaText = "Resume membership",
        )
    }

    @Test
    fun `paused retailer sees free shipping label with threshold`() {
        val retailer = createPausedRetailer()
        addBenefitsWithThreshold(retailer, INSIDER_FREE_SHIPPING_WITH_THRESHOLD)

        retailer.assertInsiderCartLabels("Free shipping over \$300 with Insider")
        retailer.assertInsiderUpsellBanner(
            expectedBannerText = "Join Insider to unlock <b>free shipping</b> on this order when you spend over \$300 per order with this brand.",
            expectedCtaText = "Resume membership",
        )
    }

    @Test
    fun `paused retailer hides threshold copy when threshold equals brand minimum`() {
        val retailer = createPausedRetailer()
        addBenefitsWithCustomThreshold(
            retailer = retailer,
            threshold = moneyOf(200_00, USD),
            INSIDER_FREE_SHIPPING_WITH_THRESHOLD,
        )

        retailer.assertInsiderCartLabels("Free shipping with Insider")
        retailer.assertInsiderUpsellBanner(
            expectedBannerText = "Unlock <b>free shipping</b> on this order with an Insider membership.",
            expectedCtaText = "Resume membership",
        )
    }

    @Test
    fun `paused retailer hides threshold copy when brand minimum is above threshold`() {
        val retailer = createPausedRetailer()
        addBenefitsWithCustomThreshold(
            retailer = retailer,
            threshold = moneyOf(100_00, USD),
            INSIDER_FREE_SHIPPING_WITH_THRESHOLD,
        )

        retailer.assertInsiderCartLabels("Free shipping with Insider")
        retailer.assertInsiderUpsellBanner(
            expectedBannerText = "Unlock <b>free shipping</b> on this order with an Insider membership.",
            expectedCtaText = "Resume membership",
        )
    }

    @Test
    fun `paused retailer sees free shipping and duties label without threshold`() {
        val retailer = createPausedRetailer()
        addBenefits(retailer, INSIDER_FREE_SHIPPING, INSIDER_FREE_DUTIES)

        retailer.assertInsiderCartLabels("Free shipping & duties with Insider")
        retailer.assertInsiderUpsellBanner(
            expectedBannerText = "Unlock <b>free shipping & free import duties</b> on this order with an Insider membership.",
            expectedCtaText = "Resume membership",
        )
    }

    @Test
    fun `paused retailer sees free shipping and duties label with threshold`() {
        val retailer = createPausedRetailer()
        addBenefitsWithThreshold(retailer, INSIDER_FREE_SHIPPING_WITH_THRESHOLD, INSIDER_FREE_DUTIES_WITH_THRESHOLD)

        retailer.assertInsiderCartLabels("Free shipping & duties over \$300 with Insider")
        retailer.assertInsiderUpsellBanner(
            expectedBannerText = "Join Insider to unlock <b>free shipping and import duties</b> on this order when you spend over \$300 per order with this brand.",
            expectedCtaText = "Resume membership",
        )
    }

    @Test
    fun `paused retailer sees free shipping label with waived threshold`() {
        val retailer = createPausedRetailer()
        addBenefitsWithWaivedThreshold(retailer, INSIDER_FREE_SHIPPING)

        retailer.assertInsiderCartLabels(
            "Free shipping <s>over \$300</s> with Insider",
            expectedHasWaivedThreshold = true,
        )
        retailer.assertInsiderUpsellBanner(
            expectedBannerText = "Join Insider to unlock <b>free shipping</b> on this order when you spend over \$300 per order with this brand.",
            expectedCtaText = "Resume membership",
            expectedHasWaivedThreshold = true,
        )
    }

    @Test
    fun `eligible retailer on mobile app sees short form label - treatment`() {
        val retailer = createEligibleRetailer()
        addBenefits(retailer, INSIDER_FREE_SHIPPING)

        actionScopedRequestInformationProvider.asMobileClient {
            retailer.assertInsiderCartLabels("Free shipping")
        }
    }

    @Test
    fun `eligible retailer on mobile web sees short form label - treatment`() {
        val retailer = createEligibleRetailer()
        addBenefits(retailer, INSIDER_FREE_SHIPPING)

        val mobileWebUserAgent = UserAgent.from(
            "Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 " +
                "(KHTML, like Gecko) Version/17.0 Mobile/15E148 Safari/604.1",
        )
        actionScopedRequestInformationProvider.withRequestInformationOverride(userAgent = mobileWebUserAgent) {
            retailer.assertInsiderCartLabels("Free shipping")
        }
    }

    private fun RetailerUserTester.assertInsiderCartLabels(
        expectedLabel: String,
        expectedHasWaivedThreshold: Boolean? = null,
    ) {
        // Test cart page endpoint (/api/v2/carts/brand-carts)
        with(getBrandCarts().brandCarts.single().insiderLabel!!) {
            assertThat(text).isEqualTo(expectedLabel)
            assertThat(hasWaivedThreshold).isEqualTo(expectedHasWaivedThreshold)
        }

        // Test cart details endpoint (/api/v2/carts/{cartToken})
        with(getCart().brandCarts.single().insiderLabel!!) {
            assertThat(text).isEqualTo(expectedLabel)
            assertThat(hasWaivedThreshold).isEqualTo(expectedHasWaivedThreshold)
        }
    }

    private fun RetailerUserTester.assertInsiderUpsellBanner(
        expectedBannerText: String,
        expectedCtaText: String,
        expectedHasWaivedThreshold: Boolean? = null,
    ) {
        val brandCart = getCart().brandCarts.single()

        val messages = brandCart.insiderInformationMessages
        assertThat(messages).isNotEmpty()

        val upsellMessage = messages.first()
        assertThat(upsellMessage.text).isEqualTo(expectedBannerText)
        assertThat(upsellMessage.ctaText).isEqualTo(expectedCtaText)
        assertThat(upsellMessage.type).isEqualTo(INSIDER_UPSELL)
        assertThat(upsellMessage.helpLink).isEqualTo("https://www.faire.com/user/insider/info")
        assertThat(upsellMessage.iconUrl).isEqualTo("https://cdn.faire.com/fastly/f71aef145f83ff280fc4721e9891669db01be9c0f63634e442ac84b77a05f630.png")
        assertThat(upsellMessage.backgroundColor).isEqualTo("F2F5F5")
        assertThat(upsellMessage.hasWaivedThreshold).isEqualTo(expectedHasWaivedThreshold)

        // backwards compatibility
        assertThat(brandCart.insiderInformationMessage).isEqualTo(upsellMessage)
    }

    private fun createEligibleRetailer(): RetailerUserTester {
        val retailer = retailerUserTesterFactory.create(country = USA, currency = USD)
        retailer.addToCart(product)
        membershipUtils.grantMembershipEligibility(retailer.retailerToken, NAM_V4_LOW)
        return retailer
    }

    private fun createChurnedRetailer(): RetailerUserTester {
        val retailer = createEligibleRetailer()
        val membershipToken = membershipUtils.enrollInInsider(retailer.retailerToken, NAM_V4_LOW).token
        membershipUtils.cancelMembership(retailer.retailerToken, membershipToken)
        return retailer
    }

    private fun createPausedRetailer(): RetailerUserTester {
        val retailer = createEligibleRetailer()
        val membershipToken = membershipUtils.enrollInInsider(retailer.retailerToken, NAM_V4_LOW).token
        membershipUtils.pauseMembership(retailer.retailerToken, membershipToken)
        return retailer
    }

    private fun addBenefits(retailer: RetailerUserTester, vararg benefits: ApplicableMembershipBenefitType) {
        testSetupHelper.addInsiderBenefitsForRetailer(
            retailerToken = retailer.retailerToken,
            brandToken = brand.token,
            applicableBenefits = ApplicableMembershipBenefits(benefits = benefits.toList()),
        )
    }

    private fun addBenefitsWithThreshold(retailer: RetailerUserTester, vararg benefits: ApplicableMembershipBenefitType) {
        addBenefitsWithCustomThreshold(
            retailer = retailer,
            threshold = moneyOf(300_00, USD),
            *benefits,
        )
    }

    private fun addBenefitsWithCustomThreshold(
        retailer: RetailerUserTester,
        threshold: FaireMoney,
        vararg benefits: ApplicableMembershipBenefitType,
    ) {
        testSetupHelper.addInsiderBenefitsForRetailer(
            retailerToken = retailer.retailerToken,
            brandToken = brand.token,
            applicableBenefits = ApplicableMembershipBenefits(
                benefits = benefits.toList(),
                minimumOrderAmount = threshold,
            ),
        )
    }

    private fun addBenefitsWithWaivedThreshold(
        retailer: RetailerUserTester,
        vararg benefits: ApplicableMembershipBenefitType,
    ) {
        testSetupHelper.addInsiderBenefitsForRetailer(
            retailerToken = retailer.retailerToken,
            brandToken = brand.token,
            applicableBenefits = ApplicableMembershipBenefits(
                benefits = benefits.toList() + INSIDER_FIRST_ORDER_WAIVED_THRESHOLD,
                waivedMinimumOrderAmount = moneyOf(300_00, USD),
            ),
        )
    }
}
