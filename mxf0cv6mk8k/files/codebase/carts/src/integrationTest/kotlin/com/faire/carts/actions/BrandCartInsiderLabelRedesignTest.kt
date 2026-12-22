package com.faire.carts.actions

import com.faire.address.Country.FRA
import com.faire.address.Country.USA
import com.faire.brands.BrandEvent
import com.faire.carts.MembershipTestUtils
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.ProductBuilder
import com.faire.carts.test.TestSetupProduct
import com.faire.common.Token
import com.faire.common.TokenType.MEMBERSHIP
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.localization.CurrencyLocaleKey
import com.faire.localization.LocaleKey.Companion.FRENCH
import com.faire.localization.MoneyFormatter
import com.faire.localization.StringTranslator
import com.faire.money.MoneyChanger
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_FIRST_ORDER_WAIVED_THRESHOLD
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_FREE_DUTIES
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_FREE_DUTIES_WITH_THRESHOLD
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_FREE_SHIPPING
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_FREE_SHIPPING_WITH_THRESHOLD
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.InformationMessage.Type.INSIDER_UPSELL
import com.faire.proto.data.Offer
import com.faire.retailers.insider.InsiderCoreSetting.INSIDER_PALETTE_SWAP_XP_261202
import com.faire.retailers.insider.InsiderCoreSetting.INSIDER_WAIVED_THRESHOLD_OFFER_HTML_TITLE_FEATURE_TOGGLE_260129
import com.faire.retailers.insider.MembershipEligibility
import com.faire.retailers.insider.MembershipEligibility.NAM_V4_LOW
import com.faire.settings.SettingsMutator
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.EUR
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val FRENCH_CURRENCY_LOCALE_KEY = CurrencyLocaleKey.getCurrencyLocaleKeyFor(FRENCH)

/**
 * Insider label tests for active Insiders. For other insider states use BrandCartInactiveInsiderLabelRedesignTest
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.INSIDER)
internal class BrandCartInsiderLabelRedesignTest {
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

    @Inject
    private lateinit var stringTranslator: StringTranslator

    @Inject
    private lateinit var moneyChanger: MoneyChanger

    @Inject
    private lateinit var moneyFormatter: MoneyFormatter

    private lateinit var retailer: RetailerUserTester
    private lateinit var frenchRetailer: RetailerUserTester
    private lateinit var brand: BrandEvent
    private lateinit var product: TestSetupProduct
    private lateinit var membershipToken: Token<MEMBERSHIP>

    @BeforeEach
    fun setup() {
        settingsMutator.writeSingleValue(INSIDER_PALETTE_SWAP_XP_261202, false)
        retailer = retailerUserTesterFactory.create(country = USA, currency = USD)
        frenchRetailer = retailerUserTesterFactory.create(country = FRA, currency = EUR, localeKey = FRENCH)

        membershipUtils.configureAllMembershipBuckets()
        membershipUtils.grantMembershipEligibility(
            retailerToken = retailer.retailerToken,
            bucketCode = NAM_V4_LOW,
        )
        membershipUtils.grantMembershipEligibility(
            retailerToken = frenchRetailer.retailerToken,
            bucketCode = MembershipEligibility.MOCK_EU,
        )
        membershipToken = membershipUtils.enrollInInsider(retailer.retailerToken, NAM_V4_LOW).token
        membershipUtils.enrollInInsider(frenchRetailer.retailerToken, MembershipEligibility.MOCK_EU)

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

        retailer.addToCart(product)
        frenchRetailer.addToCart(product)
    }

    @Test
    fun `does not return any insider information when no insider benefits available`() {
        addBenefits()
        retailer.assertRedesignedInsiderMessaging(null)
    }

    @Test
    fun `returns free shipping unlocked for no threshold free shipping when setting enabled`() {
        addBenefits(INSIDER_FREE_SHIPPING)
        retailer.assertRedesignedInsiderMessaging("Free shipping unlocked")
        frenchRetailer.assertRedesignedInsiderMessaging(
            expectedContent = stringTranslator.get(FRENCH, "insider.cart_page.cart_redesign.free_shipping.unlocked"),
        )
    }

    @Test
    fun `returns free shipping and duties unlocked for no threshold free shipping and no threshold free duties when setting enabled`() {
        addBenefits(INSIDER_FREE_SHIPPING, INSIDER_FREE_DUTIES)
        retailer.assertRedesignedInsiderMessaging("Free shipping & duties unlocked")
        frenchRetailer.assertRedesignedInsiderMessaging(
            expectedContent = stringTranslator.get(FRENCH, "insider.cart_page.cart_redesign.free_shipping_duties.unlocked"),
        )
    }

    @Test
    fun `returns progress towards free shipping for free shipping with thresholds when setting enabled`() {
        // The retailer has $20 in their cart, threshold is $300 (> brand minimum of $200)
        addBenefits(INSIDER_FREE_SHIPPING_WITH_THRESHOLD) { copy(minimumOrderAmount = moneyOf(300_00, USD)) }
        retailer.assertRedesignedInsiderMessaging("Add $280.00 for free shipping")

        val formattedFrenchMoney = moneyFormatter.formatWithLocale(
            currencyLocaleKey = FRENCH_CURRENCY_LOCALE_KEY,
            money = moneyChanger.convert(moneyOf(280_00L, USD), EUR),
        )
        frenchRetailer.assertRedesignedInsiderMessaging(
            expectedContent = stringTranslator.get(FRENCH, "insider.cart_page.cart_redesign.free_shipping.countdown", formattedFrenchMoney),
        )

        retailer.addToCart(product, cases = 15) // $320
        frenchRetailer.addToCart(product, cases = 15) // above minimum
        retailer.assertRedesignedInsiderMessaging("Free shipping unlocked")
        frenchRetailer.assertRedesignedInsiderMessaging(
            expectedContent = stringTranslator.get(FRENCH, "insider.cart_page.cart_redesign.free_shipping.unlocked"),
        )
    }

    @Test
    fun `returns progress towards free shipping and duties for free shipping with thresholds and any free duties when setting enabled`() {
        // The retailer has $20 in their cart, threshold is $300 (> brand minimum of $200)
        addBenefits(INSIDER_FREE_SHIPPING_WITH_THRESHOLD, INSIDER_FREE_DUTIES_WITH_THRESHOLD) {
            copy(minimumOrderAmount = moneyOf(300_00, USD))
        }
        retailer.assertRedesignedInsiderMessaging("Add $280.00 for free shipping & duties")
        val formattedFrenchMoney = moneyFormatter.formatWithLocale(
            currencyLocaleKey = FRENCH_CURRENCY_LOCALE_KEY,
            money = moneyChanger.convert(moneyOf(280_00L, USD), EUR),
        )
        frenchRetailer.assertRedesignedInsiderMessaging(
            expectedContent = stringTranslator.get(FRENCH, "insider.cart_page.cart_redesign.free_shipping_duties.countdown", formattedFrenchMoney),
        )

        retailer.addToCart(product, cases = 15) // $320
        frenchRetailer.addToCart(product, cases = 15) // above minimum
        retailer.assertRedesignedInsiderMessaging("Free shipping & duties unlocked")
        frenchRetailer.assertRedesignedInsiderMessaging(
            expectedContent = stringTranslator.get(FRENCH, "insider.cart_page.cart_redesign.free_shipping_duties.unlocked"),
        )
    }

    @Test
    fun `uses a legacy waived threshold label only when the HTML toggle is enabled`() {
        testSetupHelper.createOffer(
            retailerToken = retailer.retailerToken,
            offerName = Offer.RetailerOfferName.INSIDER_THRESHOLD_WAIVING_FOR_NEW_RETAILERS,
        )
        addBenefits(INSIDER_FREE_SHIPPING, INSIDER_FIRST_ORDER_WAIVED_THRESHOLD) {
            copy(waivedMinimumOrderAmount = moneyOf(300_00L, USD))
        }
        retailer.assertRedesignedInsiderMessaging(
            "Free shipping <s>over $300</s>",
            InformationMessage(
                label = "Free shipping <s>over $300</s>",
                title = "Free shipping <s>over $300</s>",
                text = "Enjoy free shipping with Insider. No shipping minimum on your first order.",
                titleColor = "#154548",
                type = INSIDER_UPSELL,
                backgroundColor = "F2F5F5",
                iconUrl = "https://cdn.faire.com/fastly/f71aef145f83ff280fc4721e9891669db01be9c0f63634e442ac84b77a05f630.png",
                position = InformationMessage.Position.DEFAULT,
                hasWaivedThreshold = true,
            ),
            expectedBannerLabel = "Free shipping",
        )

        settingsMutator.writeSingleValue(INSIDER_WAIVED_THRESHOLD_OFFER_HTML_TITLE_FEATURE_TOGGLE_260129, false)

        retailer.assertRedesignedInsiderMessaging(
            expectedContent = null,
            expectedInformationMessage = InformationMessage(
                title = "Free shipping",
                text = "Enjoy free shipping with Insider. No shipping minimum on your first order.",
                titleColor = "#154548",
                type = INSIDER_UPSELL,
                decoratedTitleSuffix = "over $300",
                decoratedTitleSuffixColor = "#154548",
                backgroundColor = "F2F5F5",
                iconUrl = "https://cdn.faire.com/fastly/f71aef145f83ff280fc4721e9891669db01be9c0f63634e442ac84b77a05f630.png",
                position = InformationMessage.Position.DEFAULT,
            ),
            expectedBannerLabel = "Free shipping over $300",
        )
    }

    @Test
    fun `returns regular unlocked message when waived threshold is less than brand minimum`() {
        testSetupHelper.createOffer(
            retailerToken = retailer.retailerToken,
            offerName = Offer.RetailerOfferName.INSIDER_THRESHOLD_WAIVING_FOR_NEW_RETAILERS,
        )
        addBenefits(INSIDER_FREE_SHIPPING, INSIDER_FIRST_ORDER_WAIVED_THRESHOLD) {
            copy(waivedMinimumOrderAmount = moneyOf(100_00L, USD))
        }
        with(retailer.getCart().brandCarts.single()) {
            assertThat(minimumOrderAmount).isEqualTo(moneyOf(200_00L, USD))
        }
        retailer.assertRedesignedInsiderMessaging(
            "Free shipping unlocked",
            InformationMessage(
                label = "Free shipping unlocked",
                text = "Free shipping unlocked",
                textColor = "#36676A",
                type = INSIDER_UPSELL,
                backgroundColor = "F2F5F5",
                iconUrl = "https://cdn.faire.com/fastly/f71aef145f83ff280fc4721e9891669db01be9c0f63634e442ac84b77a05f630.png",
                position = InformationMessage.Position.BELOW_ORDER_MINIMUM,
            ),
        )
    }

    @Test
    fun `returns regular unlocked message when waived threshold equals brand minimum`() {
        testSetupHelper.createOffer(
            retailerToken = retailer.retailerToken,
            offerName = Offer.RetailerOfferName.INSIDER_THRESHOLD_WAIVING_FOR_NEW_RETAILERS,
        )
        addBenefits(INSIDER_FREE_SHIPPING, INSIDER_FIRST_ORDER_WAIVED_THRESHOLD) {
            copy(waivedMinimumOrderAmount = moneyOf(200_00L, USD))
        }
        with(retailer.getCart().brandCarts.single()) {
            assertThat(minimumOrderAmount).isEqualTo(moneyOf(200_00L, USD))
        }
        retailer.assertRedesignedInsiderMessaging(
            "Free shipping unlocked",
            InformationMessage(
                label = "Free shipping unlocked",
                text = "Free shipping unlocked",
                textColor = "#36676A",
                type = INSIDER_UPSELL,
                backgroundColor = "F2F5F5",
                iconUrl = "https://cdn.faire.com/fastly/f71aef145f83ff280fc4721e9891669db01be9c0f63634e442ac84b77a05f630.png",
                position = InformationMessage.Position.BELOW_ORDER_MINIMUM,
            ),
        )
    }

    @Test
    fun `returns waived threshold message when waived threshold is greater than brand minimum`() {
        testSetupHelper.createOffer(
            retailerToken = retailer.retailerToken,
            offerName = Offer.RetailerOfferName.INSIDER_THRESHOLD_WAIVING_FOR_NEW_RETAILERS,
        )
        addBenefits(INSIDER_FREE_SHIPPING, INSIDER_FIRST_ORDER_WAIVED_THRESHOLD) {
            copy(waivedMinimumOrderAmount = moneyOf(300_00L, USD))
        }
        with(retailer.getCart().brandCarts.single()) {
            assertThat(minimumOrderAmount).isEqualTo(moneyOf(200_00L, USD))
        }
        retailer.assertRedesignedInsiderMessaging(
            "Free shipping <s>over $300</s>",
            InformationMessage(
                label = "Free shipping <s>over $300</s>",
                title = "Free shipping <s>over $300</s>",
                text = "Enjoy free shipping with Insider. No shipping minimum on your first order.",
                titleColor = "#154548",
                type = INSIDER_UPSELL,
                backgroundColor = "F2F5F5",
                iconUrl = "https://cdn.faire.com/fastly/f71aef145f83ff280fc4721e9891669db01be9c0f63634e442ac84b77a05f630.png",
                position = InformationMessage.Position.DEFAULT,
                hasWaivedThreshold = true,
            ),
            expectedBannerLabel = "Free shipping",
        )
    }

    @Test
    fun `returns regular unlocked message with duties when waived threshold is less than brand minimum`() {
        testSetupHelper.createOffer(
            retailerToken = retailer.retailerToken,
            offerName = Offer.RetailerOfferName.INSIDER_THRESHOLD_WAIVING_FOR_NEW_RETAILERS,
        )
        addBenefits(INSIDER_FREE_SHIPPING, INSIDER_FREE_DUTIES, INSIDER_FIRST_ORDER_WAIVED_THRESHOLD) {
            copy(waivedMinimumOrderAmount = moneyOf(150_00L, USD))
        }
        with(retailer.getCart().brandCarts.single()) {
            assertThat(minimumOrderAmount).isEqualTo(moneyOf(200_00L, USD))
        }
        retailer.assertRedesignedInsiderMessaging(
            "Free shipping & duties unlocked",
            InformationMessage(
                label = "Free shipping & duties unlocked",
                text = "Free shipping & duties unlocked",
                textColor = "#36676A",
                type = INSIDER_UPSELL,
                backgroundColor = "F2F5F5",
                iconUrl = "https://cdn.faire.com/fastly/f71aef145f83ff280fc4721e9891669db01be9c0f63634e442ac84b77a05f630.png",
                position = InformationMessage.Position.BELOW_ORDER_MINIMUM,
            ),
        )
    }

    @Test
    fun `returns regular unlocked message with duties when regular insider threshold is less than brand minimum`() {
        addBenefits(INSIDER_FREE_SHIPPING_WITH_THRESHOLD, INSIDER_FREE_DUTIES_WITH_THRESHOLD) {
            copy(minimumOrderAmount = moneyOf(150_00L, USD))
        }
        with(retailer.getCart().brandCarts.single()) {
            assertThat(minimumOrderAmount).isEqualTo(moneyOf(200_00L, USD))
        }
        retailer.assertRedesignedInsiderMessaging("Free shipping & duties unlocked")
    }

    @Test
    fun `returns regular unlocked message when regular insider threshold is less than brand minimum`() {
        addBenefits(INSIDER_FREE_SHIPPING_WITH_THRESHOLD) {
            copy(minimumOrderAmount = moneyOf(100_00L, USD))
        }
        with(retailer.getCart().brandCarts.single()) {
            assertThat(minimumOrderAmount).isEqualTo(moneyOf(200_00L, USD))
        }
        retailer.assertRedesignedInsiderMessaging("Free shipping unlocked")
    }

    @Test
    fun `returns regular unlocked message when regular insider threshold equals brand minimum`() {
        addBenefits(INSIDER_FREE_SHIPPING_WITH_THRESHOLD) {
            copy(minimumOrderAmount = moneyOf(200_00L, USD))
        }
        with(retailer.getCart().brandCarts.single()) {
            assertThat(minimumOrderAmount).isEqualTo(moneyOf(200_00L, USD))
        }
        retailer.assertRedesignedInsiderMessaging("Free shipping unlocked")
    }

    @Test
    fun `returns countdown message when regular insider threshold is greater than brand minimum`() {
        addBenefits(INSIDER_FREE_SHIPPING_WITH_THRESHOLD) {
            copy(minimumOrderAmount = moneyOf(300_00L, USD))
        }
        with(retailer.getCart().brandCarts.single()) {
            assertThat(minimumOrderAmount).isEqualTo(moneyOf(200_00L, USD))
        }
        retailer.assertRedesignedInsiderMessaging("Add $280.00 for free shipping")
    }

    private fun addBenefits(
        vararg benefits: ApplicableMembershipBenefitType,
        extraRetailer: RetailerUserTester? = null,
        extraSetup: ApplicableMembershipBenefits.() -> ApplicableMembershipBenefits = { this },
    ) {
        for (currentRetailer in listOfNotNull(retailer, frenchRetailer, extraRetailer)) {
            testSetupHelper.addInsiderBenefitsForRetailer(
                retailerToken = currentRetailer.retailerToken,
                brandToken = brand.token,
                applicableBenefits = ApplicableMembershipBenefits(
                    benefits = benefits.toList(),
                ).run(extraSetup),
            )
        }
    }
}

private fun RetailerUserTester.assertRedesignedInsiderMessaging(
    expectedContent: String?,
    expectedInformationMessage: InformationMessage? = null,
    expectedBannerLabel: String? = expectedContent,
) {
    val previewLabel = getBrandCarts().brandCarts.single().insiderLabel
    if (expectedContent == null) {
        assertThat(previewLabel).isNull()
    } else {
        assertThat(previewLabel?.text).isEqualTo(expectedContent)
    }

    with(getCart().brandCarts.single()) {
        assertThat(insiderInformationMessage?.copy(banner = null)).isEqualTo(expectedInformationMessage)
        if (expectedInformationMessage != null) {
            val message = insiderInformationMessage!!
            assertThat(message.banner!!.label).isEqualTo(expectedBannerLabel)
            assertThat(insiderInformationMessages).containsExactly(message)
        } else {
            assertThat(insiderInformationMessages).isEmpty()
        }
        assertThat(statusBadge).isNull()

        if (expectedContent == null) {
            assertThat(insiderLabel).isNull()
        }
        assertThat(insiderLabel?.text).isEqualTo(expectedContent)
        assertThat(insiderLabel?.hasWaivedThreshold).isEqualTo(expectedInformationMessage?.hasWaivedThreshold)
        assertThat(insiderLabel?.title).isNull()
        assertThat(insiderLabel?.ctaText).isNull()
        assertThat(insiderLabel?.ctaLink).isNull()
        assertThat(insiderLabel?.tooltipCtaText).isNull()
    }
}
