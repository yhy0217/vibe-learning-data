package com.faire.carts.v2

import com.faire.brand.BrandMinimums
import com.faire.carts.ApplicableMembershipBenefitsFixture
import com.faire.carts.CartBrandFixture
import com.faire.carts.CartRetailerFixture
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSessionCurrencyProvider
import com.faire.layout.server_driven_ui_converters.SDUIRichTextElementBuilder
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
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.InformationMessage.Type.INSIDER_UPSELL
import com.faire.proto.data.Membership
import com.faire.proto.data.Retailer.InsiderMembershipState
import com.faire.retailers.free_shipping.FreeShippingChecker
import com.faire.retailers.insider.CoreInsiderBrandLabelBuilder
import com.faire.retailers.insider.CoreInsiderEligibilityService
import com.faire.retailers.insider.CoreInsiderMembershipStateService
import com.faire.retailers.insider.CoreInsiderUiUtils
import com.faire.retailers.insider.CoreInsiderUiUtils.MembershipTrialLengthFormattingData
import com.faire.retailers.insider.InsiderCoreSetting
import com.faire.retailers.insider.InsiderCoreSetting.INSIDER_PALETTE_SWAP_XP_261202
import com.faire.retailers.insider.InsiderMessageBannerFactory
import com.faire.retailers.insider.InsiderPaletteSwapStringKeys
import com.faire.retailers.insider.InsiderSettingV2
import com.faire.settings.FulfilledByFaireSetting.ENABLE_INSIDER_UPSELL_UPDATES_261124
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * Covers the cart label / upsell-banner decision tree in
 * [InsiderInformationMessageGenerator.buildCartInformationMessages] for inactive insiders
 * (ELIGIBLE / CHURNED / PAUSED). The `StringTranslator` is mocked with an `answers` block that
 * returns `"<key>[<args>]"`; assertions then check that the right translation key + args were
 * selected for each input combination.
 */
@TagProductArea(ProductArea.INSIDER)
internal class InsiderInformationMessageGeneratorComponentTest {

    private val coreInsiderMembershipStateService = mockk<CoreInsiderMembershipStateService>()
    private val insiderEligibilityService = mockk<CoreInsiderEligibilityService>()
    private val coreInsiderUiUtils = mockk<CoreInsiderUiUtils>()
    private val settings = mockk<Settings>()
    private val stringTranslator = mockk<StringTranslator>()
    private val moneyFormatter = mockk<MoneyFormatter>()
    private val coreInsiderBrandLabelBuilder = mockk<CoreInsiderBrandLabelBuilder>()
    private val userSessionCurrencyProvider = mockk<UserSessionCurrencyProvider>()
    private val moneyChanger = mockk<MoneyChanger>()
    private val freeShippingChecker = mockk<FreeShippingChecker>()
    private val sessionDataProvider = mockk<SessionDataProvider>()
    private val actionScopedRequestInformation = mockk<ActionScopedOptional<RequestInformation>>()
    private val brandMinimums = mockk<BrandMinimums>()
    private val cartBrandLoader = mockk<CartBrandLoader>()
    private val inactiveCartUpsellMessageBuilder = InsiderInactiveCartUpsellMessageBuilder(
        stringTranslator = stringTranslator,
        moneyFormatter = moneyFormatter,
        coreInsiderUiUtils = coreInsiderUiUtils,
        actionScopedRequestInformation = actionScopedRequestInformation,
        settings = settings,
        sessionDataProvider = sessionDataProvider,
        paletteSwapStringKeys = InsiderPaletteSwapStringKeys.forTesting(settings, sessionDataProvider),
    )

    private val generator = InsiderInformationMessageGenerator(
        coreInsiderMembershipStateService = coreInsiderMembershipStateService,
        insiderEligibilityService = insiderEligibilityService,
        coreInsiderUiUtils = coreInsiderUiUtils,
        settings = settings,
        stringTranslator = stringTranslator,
        moneyFormatter = moneyFormatter,
        coreInsiderBrandLabelBuilder = coreInsiderBrandLabelBuilder,
        userSessionCurrencyProvider = userSessionCurrencyProvider,
        moneyChanger = moneyChanger,
        freeShippingChecker = freeShippingChecker,
        sessionDataProvider = sessionDataProvider,
        actionScopedRequestInformation = actionScopedRequestInformation,
        brandMinimums = brandMinimums,
        cartBrandLoader = cartBrandLoader,
        inactiveCartUpsellMessageBuilder = inactiveCartUpsellMessageBuilder,
        bannerFactory = InsiderMessageBannerFactory.forTesting(
            SDUIRichTextElementBuilder.Factory.forTesting(
                stringTranslator = stringTranslator,
                slateDesignTokenConverter = mockk(relaxed = true),
            ),
        ),
    )

    private val brandToken = Token.generate<BRAND>()
    private val retailer = CartRetailerFixture.create()
    private val cartBrand = CartBrandFixture.create(token = brandToken)
    private val eligibleMembership = mockk<Membership>(relaxed = true)
    private val retailerSessionData = mockk<RetailerSessionData>(relaxed = true)

    @BeforeEach
    fun setUp() {
        every { stringTranslator.get(any<String>()) } answers { firstArg() }
        every { stringTranslator.get(any<String>(), *anyVararg()) } answers {
            val key = firstArg<String>()
            // Kotlin compiles vararg into a single `Array<Any?>` arg at the JVM call site.
            val varargs = (invocation.args.getOrNull(1) as? Array<*>)?.toList().orEmpty()
            if (varargs.isEmpty()) key else "$key[${varargs.joinToString(",")}]"
        }
        every { stringTranslator.get(any<String>(), any<Map<String, Any>>()) } answers {
            val key = firstArg<String>()
            val namedArgs = secondArg<Map<String, Any>>()
            if (namedArgs.isEmpty()) key else "$key[${namedArgs.values.joinToString(",")}]"
        }

        every { moneyFormatter.format(any<FaireMoney>(), any(), any()) } answers {
            "$${firstArg<FaireMoney>().amountCents!! / 100}"
        }

        every { moneyChanger.convert(any<FaireMoney>(), any()) } answers { firstArg() }

        every { userSessionCurrencyProvider.get(any()) } returns USD

        every { settings.get(InsiderCoreSetting.INSIDER_KEY_ICON_URL) } returns "icon-url"
        every { settings.get(InsiderSettingV2.INSIDER_SURFACE_COLOR) } returns "F2F5F5"
        every { settings.get(InsiderCoreSetting.INSIDER_TITLE_COLOR) } returns "title-color"
        every {
            settings.get(
                any<RetailerSessionData>(),
                InsiderCoreSetting.INSIDER_WAIVED_THRESHOLD_OFFER_HTML_TITLE_FEATURE_TOGGLE_260129,
            )
        } returns false
        every { settings.get(any<RetailerSessionData>(), INSIDER_PALETTE_SWAP_XP_261202) } returns false

        every { sessionDataProvider.get() } returns retailerSessionData
        every { actionScopedRequestInformation.getIfInScope() } returns null

        // Empty cart-brand map means `getBrandMinimums` returns an empty map; per-brand lookups
        // then yield null and the generator treats brand minimum as absent. Individual tests
        // override `cartBrandLoader` + `brandMinimums` together when they need a specific value.
        every { cartBrandLoader.loadCartBrands(any(), any()) } returns mapOf()

        // The generator delegates threshold visibility to `coreInsiderBrandLabelBuilder`; the
        // documented contract is `threshold > brandMinimum`, so model that directly so each
        // `givenBrandMinimum*` helper picks the right branch deterministically.
        every {
            coreInsiderBrandLabelBuilder.hasThresholdGreaterThanBrandMinimum(any(), any())
        } answers {
            val threshold = firstArg<FaireMoney?>()
            val brandMinimum = secondArg<FaireMoney?>()
            (threshold?.amountCents ?: 0) > (brandMinimum?.amountCents ?: 0)
        }

        every { freeShippingChecker.hasFaireDirectFreeShipping(any()) } returns false

        every { insiderEligibilityService.getEligibleMembership(any()) } returns eligibleMembership
        every { coreInsiderUiUtils.getTrialLengthFormattingData(eligibleMembership) } returns
            MembershipTrialLengthFormattingData(shouldFormatAsDays = false, trialLengthShown = 1)
        every { coreInsiderUiUtils.getEnrolmentCtaUrl(any()) } returns "cta-url"
    }

    // ELIGIBLE retailer

    @Test
    fun `eligible free shipping no threshold treatment uses long-form Insider label`() {
        givenMembershipState(InsiderMembershipState.ELIGIBLE)

        val message = buildMessageWithBenefits(INSIDER_FREE_SHIPPING)

        assertThat(message.label).isEqualTo("insider_messaging.insider_free_shipping.nux")
        assertThat(message.type).isEqualTo(INSIDER_UPSELL)
        assertBannerCopyAndAction(message)
    }

    @Test
    fun `eligible upsell text keeps the accent copy key in insider palette swap control`() {
        givenMembershipState(InsiderMembershipState.ELIGIBLE)

        val message = buildMessageWithBenefits(INSIDER_FREE_SHIPPING)

        assertThat(message.text).isEqualTo("cart.insider_upsell_banner.free_shipping.nux.months[1]")
    }

    @Test
    fun `eligible upsell text uses the palette swap copy key in insider palette swap treatment`() {
        givenMembershipState(InsiderMembershipState.ELIGIBLE)
        every { settings.get(any<RetailerSessionData>(), INSIDER_PALETTE_SWAP_XP_261202) } returns true

        val message = buildMessageWithBenefits(INSIDER_FREE_SHIPPING)

        assertThat(message.text).isEqualTo("cart.insider_upsell_banner.free_shipping.nux.months.palette_swap[1]")
    }

    @Test
    fun `eligible free shipping and duties treatment uses long-form duties label`() {
        givenMembershipState(InsiderMembershipState.ELIGIBLE)

        val message = buildMessageWithBenefits(INSIDER_FREE_SHIPPING, INSIDER_FREE_DUTIES)

        assertThat(message.label).isEqualTo("insider_messaging.insider_free_shipping_and_duties.nux")
    }

    @Test
    fun `eligible waived threshold upsell retains free duties and Insider wording in the banner`() {
        givenMembershipState(InsiderMembershipState.ELIGIBLE)
        givenBrandMinimumBelow(thresholdAmountCents = 300_00L)
        every { sessionDataProvider.get() } returns null
        every {
            stringTranslator.get("cart.insider_label.free_shipping_and_duties_waived_threshold_with_insider", "\$300")
        } returns "Free shipping & duties <s>over \$300</s> with Insider"

        val message = buildSideCartMessage(
            benefits = ApplicableMembershipBenefitsFixture.create(
                benefits = listOf(
                    INSIDER_FREE_SHIPPING_WITH_THRESHOLD,
                    INSIDER_FREE_DUTIES_WITH_THRESHOLD,
                    INSIDER_FIRST_ORDER_WAIVED_THRESHOLD,
                ),
                minimumOrderAmount = moneyOf(300_00L, USD),
                waivedMinimumOrderAmount = moneyOf(300_00L, USD),
            ),
            brandOrderTotalCents = 20_00L,
            showStaticThreshold = false,
            hasInsiderWaivedThresholdOffer = true,
        )

        with(message) {
            assertThat(hasWaivedThreshold).isTrue()
            assertThat(label).isEqualTo("Free shipping & duties <s>over \$300</s> with Insider")
            assertThat(banner!!.label).isEqualTo("Free shipping & duties with Insider")
        }
    }

    @Test
    fun `eligible waived offer uses a plain banner label when the HTML title is enabled`() {
        givenMembershipState(InsiderMembershipState.ELIGIBLE)
        every {
            settings.get(
                any<RetailerSessionData>(),
                InsiderCoreSetting.INSIDER_WAIVED_THRESHOLD_OFFER_HTML_TITLE_FEATURE_TOGGLE_260129,
            )
        } returns true
        every {
            stringTranslator.get("cart.insider_upsell_banner.free_shipping.waived_threshold_offer.title.html", "\$300")
        } returns "Free shipping <s>over \$300</s>"

        val message = buildSideCartMessage(
            benefits = ApplicableMembershipBenefitsFixture.create(
                benefits = listOf(INSIDER_FREE_SHIPPING, INSIDER_FIRST_ORDER_WAIVED_THRESHOLD),
                waivedMinimumOrderAmount = moneyOf(300_00L, USD),
            ),
            brandOrderTotalCents = 20_00L,
            showStaticThreshold = false,
            hasInsiderWaivedThresholdOffer = true,
        )

        with(message) {
            assertThat(hasWaivedThreshold).isTrue()
            assertThat(title).isEqualTo("Free shipping <s>over \$300</s>")
            assertThat(banner!!.label).isEqualTo("Free shipping")
        }
    }

    @Test
    fun `eligible free shipping with threshold treatment uses long-form threshold label`() {
        givenMembershipState(InsiderMembershipState.ELIGIBLE)
        givenBrandMinimumBelow(thresholdAmountCents = 300_00L)

        val message = buildMessageWithThresholdBenefits(INSIDER_FREE_SHIPPING_WITH_THRESHOLD)

        assertThat(message.label).isEqualTo("insider_messaging.insider_free_shipping_threshold.nux[\$300]")
    }

    @Test
    fun `eligible free shipping and duties with threshold treatment uses long-form duties+threshold label`() {
        givenMembershipState(InsiderMembershipState.ELIGIBLE)
        givenBrandMinimumBelow(thresholdAmountCents = 300_00L)

        val message = buildMessageWithThresholdBenefits(
            INSIDER_FREE_SHIPPING_WITH_THRESHOLD,
            INSIDER_FREE_DUTIES_WITH_THRESHOLD,
        )

        assertThat(message.label).isEqualTo("brand_page.insider.nux.free_duties.threshold.eligible.title[\$300]")
    }

    @Test
    fun `eligible hides threshold copy when threshold equals brand minimum`() {
        givenMembershipState(InsiderMembershipState.ELIGIBLE)
        givenBrandMinimumEqual(thresholdAmountCents = 200_00L)

        val message = buildMessageWithThresholdBenefits(
            INSIDER_FREE_SHIPPING_WITH_THRESHOLD,
            thresholdCents = 200_00L,
        )

        assertThat(message.label).isEqualTo("insider_messaging.insider_free_shipping.nux")
    }

    @Test
    fun `eligible hides threshold copy when brand minimum is above threshold`() {
        givenMembershipState(InsiderMembershipState.ELIGIBLE)
        givenBrandMinimumAbove(thresholdAmountCents = 100_00L)

        val message = buildMessageWithThresholdBenefits(
            INSIDER_FREE_SHIPPING_WITH_THRESHOLD,
            thresholdCents = 100_00L,
        )

        assertThat(message.label).isEqualTo("insider_messaging.insider_free_shipping.nux")
    }

    @Test
    fun `eligible MAOO no threshold treatment uses long-form opening-order label`() {
        givenMembershipState(InsiderMembershipState.ELIGIBLE)

        val message = buildMessageWithBenefits(
            INSIDER_FREE_SHIPPING,
            openingOrderDiscountBps = 5_00,
        )

        assertThat(message.label).isEqualTo("insider_messaging.insider_free_shipping.opening_order.tile.nux[5]")
    }

    @Test
    fun `eligible MAOO with threshold treatment uses long-form threshold opening-order label`() {
        givenMembershipState(InsiderMembershipState.ELIGIBLE)
        givenBrandMinimumBelow(thresholdAmountCents = 300_00L)

        val message = buildMessageWithThresholdBenefits(
            INSIDER_FREE_SHIPPING_WITH_THRESHOLD,
            openingOrderDiscountBps = 5_00,
        )

        assertThat(message.label)
            .isEqualTo("insider_messaging.insider_free_shipping_threshold.opening_order.nux[\$300,5]")
    }

    @Test
    fun `eligible MAOO on mobile drops the with-Insider suffix`() {
        givenMembershipState(InsiderMembershipState.ELIGIBLE)
        givenMobileApp()

        val message = buildMessageWithBenefits(
            INSIDER_FREE_SHIPPING,
            openingOrderDiscountBps = 5_00,
        )

        assertThat(message.label).isEqualTo("cart.insider_label.free_shipping_maoo[5]")
    }

    // CHURNED retailer

    @Test
    fun `churned free shipping no threshold treatment uses long-form Insider label`() {
        givenMembershipState(InsiderMembershipState.CHURNED)

        val message = buildMessageWithBenefits(INSIDER_FREE_SHIPPING)

        assertThat(message.label).isEqualTo("insider_messaging.insider_free_shipping.nux")
        assertThat(message.ctaText).isEqualTo("cart.insider_upsell_banner.cta_text_churned_v2")
    }

    @Test
    fun `churned free shipping and duties no threshold treatment uses long-form duties label`() {
        givenMembershipState(InsiderMembershipState.CHURNED)

        val message = buildMessageWithBenefits(INSIDER_FREE_SHIPPING, INSIDER_FREE_DUTIES)

        assertThat(message.label).isEqualTo("insider_messaging.insider_free_shipping_and_duties.nux")
    }

    @Test
    fun `churned free shipping with threshold treatment uses long-form threshold label`() {
        givenMembershipState(InsiderMembershipState.CHURNED)
        givenBrandMinimumBelow(thresholdAmountCents = 300_00L)

        val message = buildMessageWithThresholdBenefits(INSIDER_FREE_SHIPPING_WITH_THRESHOLD)

        assertThat(message.label).isEqualTo("insider_messaging.insider_free_shipping_threshold.nux[\$300]")
    }

    @Test
    fun `churned MAOO with threshold treatment uses long-form threshold opening-order label`() {
        givenMembershipState(InsiderMembershipState.CHURNED)
        givenBrandMinimumBelow(thresholdAmountCents = 300_00L)

        val message = buildMessageWithThresholdBenefits(
            INSIDER_FREE_SHIPPING_WITH_THRESHOLD,
            openingOrderDiscountBps = 5_00,
        )

        assertThat(message.label)
            .isEqualTo("insider_messaging.insider_free_shipping_threshold.opening_order.nux[\$300,5]")
    }

    // PAUSED retailer

    @Test
    fun `paused free shipping no threshold treatment uses long-form Insider label`() {
        givenMembershipState(InsiderMembershipState.PAUSED)

        val message = buildMessageWithBenefits(INSIDER_FREE_SHIPPING)

        assertThat(message.label).isEqualTo("insider_messaging.insider_free_shipping.nux")
        assertThat(message.ctaText).isEqualTo("cart.insider_upsell_banner.cta_text_paused")
    }

    @Test
    fun `paused free shipping with threshold treatment uses long-form threshold label`() {
        givenMembershipState(InsiderMembershipState.PAUSED)
        givenBrandMinimumBelow(thresholdAmountCents = 300_00L)

        val message = buildMessageWithThresholdBenefits(INSIDER_FREE_SHIPPING_WITH_THRESHOLD)

        assertThat(message.label).isEqualTo("insider_messaging.insider_free_shipping_threshold.nux[\$300]")
    }

    @Test
    fun `paused free shipping and duties no threshold treatment uses long-form duties label`() {
        givenMembershipState(InsiderMembershipState.PAUSED)

        val message = buildMessageWithBenefits(INSIDER_FREE_SHIPPING, INSIDER_FREE_DUTIES)

        assertThat(message.label).isEqualTo("insider_messaging.insider_free_shipping_and_duties.nux")
    }

    @Test
    fun `paused MAOO with duties and threshold treatment uses long-form duties+threshold opening-order label`() {
        givenMembershipState(InsiderMembershipState.PAUSED)
        givenBrandMinimumBelow(thresholdAmountCents = 300_00L)

        val message = buildMessageWithThresholdBenefits(
            INSIDER_FREE_SHIPPING_WITH_THRESHOLD,
            INSIDER_FREE_DUTIES_WITH_THRESHOLD,
            openingOrderDiscountBps = 5_00,
        )

        assertThat(message.label)
            .isEqualTo("insider_messaging.insider_free_shipping_and_duties_threshold.opening_order.nux[\$300,5]")
    }

    @Test
    fun `active redesign shows static threshold when no shipment is above minimum`() {
        givenMembershipState(InsiderMembershipState.ACTIVE)
        givenBrandMinimumBelow(thresholdAmountCents = 300_00L)

        val message = buildRedesignMessage(
            benefits = ApplicableMembershipBenefitsFixture.create(
                benefits = listOf(INSIDER_FREE_SHIPPING_WITH_THRESHOLD),
                minimumOrderAmount = moneyOf(300_00L, USD),
            ),
            brandOrderTotalCents = 150_00L,
            showStaticThreshold = true,
        )

        assertThat(message.label).isEqualTo("cart.insider_label.free_shipping_threshold[\$300]")
        assertThat(message.text).isEqualTo("cart.insider_label.free_shipping_threshold[\$300]")
        assertThat(message.type).isEqualTo(InformationMessage.Type.INSIDER_UNDER_THRESHOLD)
        with(message.banner!!) {
            assertThat(label).isEqualTo(message.label)
            assertThat(descriptionRichText).isNull()
            assertThat(actionOnClick).isEmpty()
        }
    }

    @Test
    fun `active redesign threshold text keeps the legacy colour in insider palette swap control`() {
        assertThat(buildActiveStaticThresholdRedesignMessage().textColor).isEqualTo("#36676A")
    }

    @Test
    fun `active redesign threshold text uses the primary text colour in insider palette swap treatment`() {
        every { settings.get(any<RetailerSessionData>(), INSIDER_PALETTE_SWAP_XP_261202) } returns true

        assertThat(buildActiveStaticThresholdRedesignMessage().textColor).isEqualTo("#161616")
    }

    @Test
    fun `active redesign keeps static threshold when cart total clears Insider threshold but no shipment is above minimum`() {
        givenMembershipState(InsiderMembershipState.ACTIVE)
        givenBrandMinimum(100_00L)

        val message = buildRedesignMessage(
            benefits = ApplicableMembershipBenefitsFixture.create(
                benefits = listOf(INSIDER_FREE_SHIPPING_WITH_THRESHOLD),
                minimumOrderAmount = moneyOf(110_00L, USD),
            ),
            brandOrderTotalCents = 120_00L,
            showStaticThreshold = true,
        )

        assertThat(message.label).isEqualTo("cart.insider_label.free_shipping_threshold[\$110]")
        assertThat(message.type).isEqualTo(InformationMessage.Type.INSIDER_UNDER_THRESHOLD)
    }

    @Test
    fun `active redesign shows duties static threshold when no shipment is above minimum`() {
        givenMembershipState(InsiderMembershipState.ACTIVE)
        givenBrandMinimumBelow(thresholdAmountCents = 300_00L)

        val message = buildRedesignMessage(
            benefits = ApplicableMembershipBenefitsFixture.create(
                benefits = listOf(INSIDER_FREE_SHIPPING_WITH_THRESHOLD, INSIDER_FREE_DUTIES_WITH_THRESHOLD),
                minimumOrderAmount = moneyOf(300_00L, USD),
            ),
            brandOrderTotalCents = 150_00L,
            showStaticThreshold = true,
        )

        assertThat(message.label)
            .isEqualTo("cart.insider_label.free_shipping_and_duties_threshold[\$300]")
    }

    @Test
    fun `active redesign counts above-minimum total toward the threshold`() {
        givenMembershipState(InsiderMembershipState.ACTIVE)
        givenBrandMinimumBelow(thresholdAmountCents = 300_00L)

        val message = buildRedesignMessage(
            benefits = ApplicableMembershipBenefitsFixture.create(
                benefits = listOf(INSIDER_FREE_SHIPPING_WITH_THRESHOLD),
                minimumOrderAmount = moneyOf(300_00L, USD),
            ),
            brandOrderTotalCents = 225_00L,
            showStaticThreshold = false,
        )

        assertThat(message.label)
            .isEqualTo("insider.cart_page.cart_redesign.free_shipping.countdown[\$75]")
        assertThat(message.type).isEqualTo(InformationMessage.Type.INSIDER_UNDER_THRESHOLD)
    }

    @Test
    fun `active redesign unlocks free shipping when the above-minimum total clears the threshold`() {
        givenMembershipState(InsiderMembershipState.ACTIVE)
        givenBrandMinimumBelow(thresholdAmountCents = 300_00L)

        val message = buildRedesignMessage(
            benefits = ApplicableMembershipBenefitsFixture.create(
                benefits = listOf(INSIDER_FREE_SHIPPING_WITH_THRESHOLD),
                minimumOrderAmount = moneyOf(300_00L, USD),
            ),
            brandOrderTotalCents = 300_00L,
            showStaticThreshold = false,
        )

        assertThat(message.label).isEqualTo("insider.cart_page.cart_redesign.free_shipping.unlocked")
        assertThat(message.type).isEqualTo(INSIDER_UPSELL)
        with(message.banner!!) {
            assertThat(label).isEqualTo(message.label)
            assertThat(actionOnClick).isEmpty()
        }
    }

    @Test
    fun `mobile threshold banner uses the legacy support link instead of the enrollment fallback`() {
        givenMembershipState(InsiderMembershipState.ACTIVE)
        givenMobileApp()
        givenBrandMinimumBelow(thresholdAmountCents = 300_00L)
        every { coreInsiderUiUtils.getInsiderHelpArticleUrl(any()) } returns "https://example.com/insider-help"

        val message = buildMessageWithThresholdBenefits(INSIDER_FREE_SHIPPING_WITH_THRESHOLD)

        assertThat(message.type).isEqualTo(InformationMessage.Type.INSIDER_UNDER_THRESHOLD)
        assertThat(message.helpLink).isEqualTo(message.helpLinkUri)
        assertBannerCopyAndAction(message)
    }

    @Test
    fun `waived threshold banner uses the plain title and preserves the legacy HTML title`() {
        givenMembershipState(InsiderMembershipState.ACTIVE)
        givenBrandMinimumBelow(thresholdAmountCents = 300_00L)
        every {
            settings.get(
                any<RetailerSessionData>(),
                InsiderCoreSetting.INSIDER_WAIVED_THRESHOLD_OFFER_HTML_TITLE_FEATURE_TOGGLE_260129,
            )
        } returns true
        every {
            stringTranslator.get("cart.insider_upsell_banner.free_shipping.waived_threshold_offer.title.html", any<String>())
        } returns "Free shipping <s>over \$300</s>"
        every { stringTranslator.get("cart.insider_upsell_banner.free_shipping.waived_threshold_offer.title") } returns "Free shipping"

        val message = buildRedesignMessage(
            benefits = ApplicableMembershipBenefitsFixture.create(
                benefits = listOf(INSIDER_FREE_SHIPPING_WITH_THRESHOLD, INSIDER_FIRST_ORDER_WAIVED_THRESHOLD),
                minimumOrderAmount = moneyOf(300_00L, USD),
                waivedMinimumOrderAmount = moneyOf(300_00L, USD),
            ),
            brandOrderTotalCents = 225_00L,
            showStaticThreshold = false,
            hasInsiderWaivedThresholdOffer = true,
        )

        assertThat(message.title).isEqualTo("Free shipping <s>over \$300</s>")
        with(message.banner!!) {
            assertThat(label).isEqualTo("Free shipping")
            assertThat(descriptionRichText!!.segments.single().content).isEqualTo(message.text)
            assertThat(actionOnClick).isEmpty()
        }
    }

    @Test
    fun `active waived threshold banner includes the decorated suffix when the HTML title is disabled`() {
        givenMembershipState(InsiderMembershipState.ACTIVE)
        givenBrandMinimumBelow(thresholdAmountCents = 300_00L)
        every { stringTranslator.get("cart.insider_upsell_banner.free_shipping.waived_threshold_offer.title") } returns "Free shipping"
        every {
            stringTranslator.get("cart.insider_upsell_banner.free_shipping.waived_threshold_offer.title.suffix", "\$300")
        } returns "over \$300"

        val message = buildRedesignMessage(
            benefits = ApplicableMembershipBenefitsFixture.create(
                benefits = listOf(INSIDER_FREE_SHIPPING, INSIDER_FIRST_ORDER_WAIVED_THRESHOLD),
                waivedMinimumOrderAmount = moneyOf(300_00L, USD),
            ),
            brandOrderTotalCents = 225_00L,
            showStaticThreshold = false,
            hasInsiderWaivedThresholdOffer = true,
        )

        with(message) {
            assertThat(label).isNull()
            assertThat(title).isEqualTo("Free shipping")
            assertThat(titleColor).isEqualTo("#154548")
            assertThat(decoratedTitleSuffix).isEqualTo("over \$300")
            assertThat(decoratedTitleSuffixColor).isEqualTo("#154548")
            assertThat(text).isEqualTo("cart.insider_upsell_banner.free_shipping.waived_threshold_offer.active.text")
            assertThat(type).isEqualTo(INSIDER_UPSELL)
            assertThat(backgroundColor).isEqualTo("F2F5F5")
            assertThat(iconUrl).isEqualTo("icon-url")
            assertThat(position).isEqualTo(InformationMessage.Position.DEFAULT)
            assertThat(banner!!.label).isEqualTo("Free shipping over \$300")
        }
    }

    @Test
    fun `active side cart shows static threshold when no shipment is above minimum`() {
        givenMembershipState(InsiderMembershipState.ACTIVE)
        givenBrandMinimumBelow(thresholdAmountCents = 300_00L)

        val message = buildSideCartMessage(
            benefits = ApplicableMembershipBenefitsFixture.create(
                benefits = listOf(INSIDER_FREE_SHIPPING_WITH_THRESHOLD),
                minimumOrderAmount = moneyOf(300_00L, USD),
            ),
            brandOrderTotalCents = 250_00L,
            showStaticThreshold = true,
        )

        with(message) {
            assertThat(text).isEqualTo("cart.insider_label.free_shipping_threshold[\$300]")
            assertThat(messagePrefix).isEqualTo("insider.cart_page.verbose_labels.insider_badge.free_shipping_title")
            assertThat(type).isEqualTo(InformationMessage.Type.INSIDER_UNDER_THRESHOLD)
        }
    }

    @Test
    fun `eligible Faire Source cart with a trial over 30 days uses Faire Source months copy`() {
        givenMembershipState(InsiderMembershipState.ELIGIBLE)
        every { settings.getAndRecordAssignment(retailer.token, ENABLE_INSIDER_UPSELL_UPDATES_261124) } returns true

        val message = generator.buildAggregatedCartInformationMessage(
            retailer = retailer,
            applicableBenefitsByBrand = mapOf(
                brandToken to ApplicableMembershipBenefitsFixture.create(
                    benefits = listOf(INSIDER_FREE_SHIPPING),
                    minimumOrderAmount = null,
                    openingOrderDiscountBps = null,
                ),
            ),
            brandDirectFreeShipping = mapOf(brandToken to false),
            aggregateTotal = moneyOf(20_00L, USD),
            faireSourceMinimumOrderAmount = moneyOf(100_00L, USD),
            currencyUnit = USD,
            hasInsiderWaivedThresholdOffer = false,
        )!!

        assertThat(message.text).isEqualTo("cart.insider_upsell_banner.faire_source.nux.months[1]")
        assertBannerCopyAndAction(message)
    }

    @Test
    fun `eligible individual brand cart for a Faire Source brand uses Faire Source months copy`() {
        givenMembershipState(InsiderMembershipState.ELIGIBLE)
        every { settings.getAndRecordAssignment(retailer.token, ENABLE_INSIDER_UPSELL_UPDATES_261124) } returns true

        val messages = generator.buildCartInformationMessages(
            retailer = retailer,
            brandToCartTotal = mapOf(brandToken to moneyOf(20_00L, USD)),
            applicableInsiderBenefits = mapOf(
                brandToken to ApplicableMembershipBenefitsFixture.create(
                    benefits = listOf(INSIDER_FREE_SHIPPING),
                    minimumOrderAmount = null,
                    openingOrderDiscountBps = null,
                ),
            ),
            freeShippingStatusesByBrand = mapOf(),
            hasInsiderWaivedThresholdOffer = false,
            brandsWithStaticInsiderThreshold = setOf(),
            faireSourceBrandTokens = setOf(brandToken),
        )

        assertThat(messages.getValue(brandToken).single().text)
            .isEqualTo("cart.insider_upsell_banner.faire_source.nux.months[1]")
    }

    private fun assertBannerCopyAndAction(message: InformationMessage) {
        with(message.banner!!) {
            assertThat(label).isEqualTo(message.messagePrefix ?: message.label)
            assertThat(descriptionRichText!!.segments.single().content).isEqualTo(message.text)
            assertThat(actionLabel).isEqualTo(message.ctaText)
            assertThat(actionOnClick.single().navigate!!.link).isEqualTo(message.helpLink)
        }
    }

    private fun givenMembershipState(state: InsiderMembershipState) {
        every {
            coreInsiderMembershipStateService.getInsiderMembershipStateForRetailer(retailer.token, any())
        } returns state
    }

    private fun buildActiveStaticThresholdRedesignMessage(): InformationMessage {
        givenMembershipState(InsiderMembershipState.ACTIVE)
        givenBrandMinimumBelow(thresholdAmountCents = 300_00L)
        return buildRedesignMessage(
            benefits = ApplicableMembershipBenefitsFixture.create(
                benefits = listOf(INSIDER_FREE_SHIPPING_WITH_THRESHOLD),
                minimumOrderAmount = moneyOf(300_00L, USD),
            ),
            brandOrderTotalCents = 150_00L,
            showStaticThreshold = true,
        )
    }

    private fun buildRedesignMessage(
        benefits: ApplicableMembershipBenefits,
        brandOrderTotalCents: Long,
        showStaticThreshold: Boolean,
        hasInsiderWaivedThresholdOffer: Boolean = false,
    ): InformationMessage {
        val messages = generator.buildCartRedesignMessages(
            retailer = retailer,
            applicableInsiderBenefits = mapOf(brandToken to benefits),
            brandToItemTotal = mapOf(brandToken to moneyOf(brandOrderTotalCents, USD)),
            currencyUnit = USD,
            hasInsiderWaivedThresholdOffer = hasInsiderWaivedThresholdOffer,
            brandsWithStaticInsiderThreshold = if (showStaticThreshold) setOf(brandToken) else setOf(),
        )
        return messages.getValue(brandToken)
    }

    private fun givenBrandMinimum(brandMinimumAmountCents: Long) {
        every { cartBrandLoader.loadCartBrands(any(), any()) } returns mapOf(brandToken to cartBrand)
        every { brandMinimums.getEffectiveBrandMinimum(any(), any(), any()) } returns
            moneyOf(brandMinimumAmountCents, USD)
    }

    private fun givenBrandMinimumBelow(thresholdAmountCents: Long) {
        givenBrandMinimum(thresholdAmountCents - 100_00L)
    }

    private fun givenBrandMinimumEqual(thresholdAmountCents: Long) {
        givenBrandMinimum(thresholdAmountCents)
    }

    private fun givenBrandMinimumAbove(thresholdAmountCents: Long) {
        givenBrandMinimum(thresholdAmountCents + 100_00L)
    }

    private fun givenMobileApp() {
        val requestInformation = mockk<RequestInformation>()
        every { requestInformation.isMobileApp } returns true
        every { requestInformation.userAgent } returns null
        every { actionScopedRequestInformation.getIfInScope() } returns requestInformation
    }

    private fun buildMessageWithBenefits(
        vararg benefits: ApplicableMembershipBenefitType,
        openingOrderDiscountBps: Int? = null,
    ): InformationMessage {
        val applicableBenefits = ApplicableMembershipBenefitsFixture.create(
            benefits = benefits.toList(),
            minimumOrderAmount = null,
            openingOrderDiscountBps = openingOrderDiscountBps,
        )
        return buildMessage(applicableBenefits)
    }

    private fun buildMessageWithThresholdBenefits(
        vararg benefits: ApplicableMembershipBenefitType,
        thresholdCents: Long = 300_00L,
        openingOrderDiscountBps: Int? = null,
    ): InformationMessage {
        val applicableBenefits = ApplicableMembershipBenefitsFixture.create(
            benefits = benefits.toList(),
            minimumOrderAmount = moneyOf(thresholdCents, USD),
            openingOrderDiscountBps = openingOrderDiscountBps,
        )
        return buildMessage(applicableBenefits)
    }

    private fun buildMessage(applicableBenefits: ApplicableMembershipBenefits): InformationMessage {
        return buildSideCartMessage(
            benefits = applicableBenefits,
            brandOrderTotalCents = 20_00L,
            showStaticThreshold = false,
        )
    }

    private fun buildSideCartMessage(
        benefits: ApplicableMembershipBenefits,
        brandOrderTotalCents: Long,
        showStaticThreshold: Boolean,
        hasInsiderWaivedThresholdOffer: Boolean = false,
    ): InformationMessage {
        val messages = generator.buildCartInformationMessages(
            retailer = retailer,
            brandToCartTotal = mapOf(brandToken to moneyOf(brandOrderTotalCents, USD)),
            applicableInsiderBenefits = mapOf(brandToken to benefits),
            freeShippingStatusesByBrand = mapOf(),
            hasInsiderWaivedThresholdOffer = hasInsiderWaivedThresholdOffer,
            brandsWithStaticInsiderThreshold = if (showStaticThreshold) setOf(brandToken) else setOf(),
            faireSourceBrandTokens = setOf(),
        )
        return messages.getValue(brandToken).single()
    }
}
