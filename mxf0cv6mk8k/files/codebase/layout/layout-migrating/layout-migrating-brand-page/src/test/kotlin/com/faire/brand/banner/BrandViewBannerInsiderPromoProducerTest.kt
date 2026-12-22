package com.faire.brand.banner

import com.faire.brand.BrandMinimums
import com.faire.brand.BrandPageCondensedPromoBundle
import com.faire.brand.BrandPageInsiderModalContextSelector
import com.faire.brand.promos.BrandPromoStringCalculator.BrandPromoDisplayResults
import com.faire.brand.promos.CondensedLinkNavigationDisplayInfo
import com.faire.brand.promos.PromoDisplayInfo
import com.faire.brand.seams.BrandPageRetailerMilestonesFetcher
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.hasAnyFreeDuties
import com.faire.core.session.FakeRetailerSessionData
import com.faire.core.session.UserSessionCurrencyProvider
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_DISCOUNT_BPS
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_FIRST_ORDER_WAIVED_THRESHOLD
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_FREE_DUTIES
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_FREE_SHIPPING
import com.faire.proto.data.Brand
import com.faire.proto.data.ColorTokenKey.CORE_ICON_PRIMARY
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.FaireIcon.Type.INSIDER_KEY
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.InsiderLabel
import com.faire.proto.data.PromoDisplayText.DeferredToClientAction.InsiderEligibleMetaData
import com.faire.proto.data.PromoDisplayText.PromoType.INSIDER_ELIGIBLE
import com.faire.proto.data.PromoDisplayText.PromoType.INSIDER_UPSELL_LABEL
import com.faire.proto.data.Retailer
import com.faire.proto.data.Retailer.InsiderMembershipState
import com.faire.proto.data.UserMilestone.RetailerMilestone
import com.faire.proto.insider.InsiderModalRequest.InsiderModalContext.BRAND_PAGE
import com.faire.proto.insider.InsiderModalRequest.InsiderModalContext.FAIRE_SOURCE_BRAND_PAGE
import com.faire.retailers.insider.CoreInsiderBrandLabelBuilder
import com.faire.retailers.insider.CoreInsiderBrandLabelBuilder.Companion.InsiderBenefitsWithLabel
import com.faire.retailers.insider.CoreInsiderMembershipStateService
import com.faire.retailers.insider.InsiderCoreSetting.INSIDER_PALETTE_SWAP_XP_261202
import com.faire.retailers.insider.InsiderCoreSetting.INSIDER_UNPAID_EXPERIENCE_REVAMP_XP_260310
import com.faire.settings.BrandViewSetting.BRAND_PAGE_HEADER_OPTIMIZATION_XP_260310
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import com.faire.proto.data.ColorTokenKey.DECORATIVE_ICON_60 as INSIDER_ICON_COLOR
import com.faire.proto.data.ColorTokenKey.DECORATIVE_TINT_60 as INSIDER_BACKGROUND_COLOR

private const val BRAND_NAME = "Test Brand"
private const val LABEL_TITLE = "Free shipping with Insider"
private const val LABEL_CTA_TEXT = "Learn more"
private const val LABEL_CTA_LINK = "faire://insider"
private const val LABEL_TEXT = "Free shipping fallback text"
private const val LABEL_TOOLTIP_CTA_TEXT = "View details"

@TagProductArea(ProductArea.BRAND_PAGE_HEADER)
internal class BrandViewBannerInsiderPromoProducerTest {
    private val settings: Settings = mockk()
    private val insiderMembershipStateService: CoreInsiderMembershipStateService = mockk()
    private val milestonesFetcher: BrandPageRetailerMilestonesFetcher = mockk()
    private val brandMinimums: BrandMinimums = mockk()
    private val userSessionCurrencyProvider: UserSessionCurrencyProvider = mockk()
    private val insiderBrandLabelBuilder: CoreInsiderBrandLabelBuilder = mockk()
    private val brandPageInsiderModalContextSelector: BrandPageInsiderModalContextSelector = mockk()

    private val producer = BrandViewBannerInsiderPromoProducer(
        settings = settings,
        insiderMembershipStateService = insiderMembershipStateService,
        milestonesFetcher = milestonesFetcher,
        brandMinimums = brandMinimums,
        userSessionCurrencyProvider = userSessionCurrencyProvider,
        insiderBrandLabelBuilder = insiderBrandLabelBuilder,
        brandPageInsiderModalContextSelector = brandPageInsiderModalContextSelector,
    )

    private val brandToken = Token.generate<BRAND>()
    private val brand = Brand(token = brandToken.id, name = BRAND_NAME)
    private val retailer = Retailer(token = Token.generate<RETAILER>().id, country = "USA")
    private val retailerSessionData = FakeRetailerSessionData(Token.generate<RETAILER>())
    private val promoBundle = BrandPageCondensedPromoBundle(
        condensedResults = BrandPromoDisplayResults(promoDisplayInfos = listOf(), evergreenFreeShippingDisplayInfo = null),
        guaranteedFreeShippingBanner = null,
    )

    @BeforeEach
    fun setUp() {
        // Default: both experiment gates off. Individual tests override as needed.
        every { settings.get(retailerSessionData, INSIDER_UNPAID_EXPERIENCE_REVAMP_XP_260310) } returns false
        every { settings.get(retailerSessionData, BRAND_PAGE_HEADER_OPTIMIZATION_XP_260310) } returns false
        every { settings.get(retailerSessionData, INSIDER_PALETTE_SWAP_XP_261202) } returns false

        every {
            milestonesFetcher.getRetailerMilestones(any<Token<USER>>(), any<List<RetailerMilestone>>())
        } returns listOf()
        every { userSessionCurrencyProvider.get() } returns CurrencyUnit.USD
        every { brandPageInsiderModalContextSelector.getBrandPageInsiderModalContext(brand, false) } returns BRAND_PAGE
        every {
            brandMinimums.getEffectiveBrandMinimum(any(), any(), any())
        } returns FaireMoney(amountCents = 0, currency = "USD")
    }

    @Test
    fun `returns null when brandPromos already contains an insider upsell label`() {
        val existingInsiderPromo: PromoDisplayInfo = CondensedLinkNavigationDisplayInfo(
            title = "existing",
            type = INSIDER_UPSELL_LABEL,
            ctaText = "cta",
            icon = FaireIcon(),
            ctaLink = "link",
        )

        val result = producer.produce(
            sessionData = retailerSessionData,
            retailer = retailer,
            brand = brand,
            promoBundle = promoBundle,
            applicableMembershipBenefits = benefits(INSIDER_FREE_SHIPPING),
            brandPromos = listOf(existingInsiderPromo),
            shouldShowDdpWhitelistedInfo = false,
            isFbfBenefitsRetailer = false,
        )

        assertThat(result).isNull()
    }

    @Test
    fun `returns null when retailer is null`() {
        val result = producer.produce(
            sessionData = retailerSessionData,
            retailer = null,
            brand = brand,
            promoBundle = promoBundle,
            applicableMembershipBenefits = benefits(INSIDER_FREE_SHIPPING),
            brandPromos = listOf(),
            shouldShowDdpWhitelistedInfo = false,
            isFbfBenefitsRetailer = false,
        )

        assertThat(result).isNull()
    }

    @Test
    fun `returns null when the free-shipping dedup suppresses the insider card`() {
        stubLabel(InsiderLabel(title = LABEL_TITLE))

        val result = producer.produce(
            sessionData = retailerSessionData,
            retailer = retailer,
            brand = brand,
            promoBundle = promoBundle.copy(suppressInsiderCard = true),
            applicableMembershipBenefits = benefits(INSIDER_DISCOUNT_BPS),
            brandPromos = listOf(),
            shouldShowDdpWhitelistedInfo = false,
            isFbfBenefitsRetailer = false,
        )

        assertThat(result).isNull()
    }

    @Test
    fun `returns null when insider promos are filtered out for the updated banner`() {
        // retailer session + no allowed benefit type + BRAND_PAGE_HEADER_OPTIMIZATION_XP_260310 on -> filtered.
        every { settings.get(retailerSessionData, BRAND_PAGE_HEADER_OPTIMIZATION_XP_260310) } returns true

        val result = producer.produce(
            sessionData = retailerSessionData,
            retailer = retailer,
            // INSIDER_FREE_SHIPPING is NOT in the allowed-for-updated-banner set.
            brand = brand,
            promoBundle = promoBundle,
            applicableMembershipBenefits = benefits(INSIDER_FREE_SHIPPING),
            brandPromos = listOf(),
            shouldShowDdpWhitelistedInfo = false,
            isFbfBenefitsRetailer = false,
        )

        assertThat(result).isNull()
    }

    @Test
    fun `produces insider promo when updated banner xp is on and benefit type is allowed`() {
        // retailer session + BRAND_PAGE_HEADER_OPTIMIZATION_XP_260310 on, but an allowed benefit type -> NOT filtered.
        every { settings.get(retailerSessionData, BRAND_PAGE_HEADER_OPTIMIZATION_XP_260310) } returns true
        stubLabel(InsiderLabel(title = LABEL_TITLE))

        val result = producer.produce(
            sessionData = retailerSessionData,
            retailer = retailer,
            brand = brand,
            // INSIDER_DISCOUNT_BPS is in the allowed-for-updated-banner set.
            promoBundle = promoBundle,
            applicableMembershipBenefits = benefits(INSIDER_DISCOUNT_BPS),
            brandPromos = listOf(),
            shouldShowDdpWhitelistedInfo = false,
            isFbfBenefitsRetailer = false,
        )

        assertThat(result).isNotNull()
        assertThat(result!!.type).isEqualTo(INSIDER_ELIGIBLE)
        assertThat(result.title).isEqualTo(LABEL_TITLE)
    }

    @Test
    fun `produces insider promo when updated banner xp is on and the first order threshold is waived`() {
        every { settings.get(retailerSessionData, BRAND_PAGE_HEADER_OPTIMIZATION_XP_260310) } returns true
        stubLabel(InsiderLabel(title = LABEL_TITLE))

        val result = producer.produce(
            sessionData = retailerSessionData,
            retailer = retailer,
            brand = brand,
            promoBundle = promoBundle,
            applicableMembershipBenefits = benefits(INSIDER_FREE_SHIPPING, INSIDER_FIRST_ORDER_WAIVED_THRESHOLD),
            brandPromos = listOf(),
            shouldShowDdpWhitelistedInfo = false,
            isFbfBenefitsRetailer = false,
        )

        assertThat(result).isNotNull()
        assertThat(result!!.title).isEqualTo(LABEL_TITLE)
    }

    @Test
    fun `returns insider upsell label when label has cta and retailer is unpaid with revamp`() {
        every { settings.get(retailerSessionData, INSIDER_UNPAID_EXPERIENCE_REVAMP_XP_260310) } returns true
        every {
            insiderMembershipStateService.getInsiderMembershipStateForRetailer(retailer)
        } returns InsiderMembershipState.UNPAID
        stubLabel(InsiderLabel(title = LABEL_TITLE, ctaText = LABEL_CTA_TEXT, ctaLink = LABEL_CTA_LINK))

        val result = producer.produce(
            sessionData = retailerSessionData,
            retailer = retailer,
            brand = brand,
            promoBundle = promoBundle,
            applicableMembershipBenefits = benefits(INSIDER_DISCOUNT_BPS),
            brandPromos = listOf(),
            shouldShowDdpWhitelistedInfo = false,
            isFbfBenefitsRetailer = false,
        )!!

        assertThat(result.type).isEqualTo(INSIDER_UPSELL_LABEL)
        assertThat(result.title).isEqualTo(LABEL_TITLE)
    }

    @Test
    fun `sets insider icon colors and cta on the produced upsell label`() {
        every { settings.get(retailerSessionData, INSIDER_UNPAID_EXPERIENCE_REVAMP_XP_260310) } returns true
        every {
            insiderMembershipStateService.getInsiderMembershipStateForRetailer(retailer)
        } returns InsiderMembershipState.UNPAID
        stubLabel(InsiderLabel(title = LABEL_TITLE, ctaText = LABEL_CTA_TEXT, ctaLink = LABEL_CTA_LINK))

        val displayText = producer.produce(
            sessionData = retailerSessionData,
            retailer = retailer,
            brand = brand,
            promoBundle = promoBundle,
            applicableMembershipBenefits = benefits(INSIDER_DISCOUNT_BPS),
            brandPromos = listOf(),
            shouldShowDdpWhitelistedInfo = false,
            isFbfBenefitsRetailer = false,
        )!!.toPromoDisplayText()

        assertThat(displayText.icon).isEqualTo(
            FaireIcon(
                type = INSIDER_KEY,
                colorToken = INSIDER_ICON_COLOR,
                backgroundColorToken = INSIDER_BACKGROUND_COLOR,
            ),
        )
        assertThat(displayText.ctaText).isEqualTo(LABEL_CTA_TEXT)
        assertThat(displayText.ctaLink).isEqualTo(LABEL_CTA_LINK)
    }

    @Test
    fun `uses the primary icon colour on the insider card in the palette swap treatment`() {
        every { settings.get(retailerSessionData, INSIDER_PALETTE_SWAP_XP_261202) } returns true
        stubLabel(InsiderLabel(title = LABEL_TITLE))

        val displayText = producer.produce(
            sessionData = retailerSessionData,
            retailer = retailer,
            brand = brand,
            promoBundle = promoBundle,
            applicableMembershipBenefits = benefits(INSIDER_DISCOUNT_BPS),
            brandPromos = listOf(),
            shouldShowDdpWhitelistedInfo = false,
            isFbfBenefitsRetailer = false,
        )!!.toPromoDisplayText()

        assertThat(displayText.icon).isEqualTo(
            FaireIcon(
                type = INSIDER_KEY,
                colorToken = CORE_ICON_PRIMARY,
                backgroundColorToken = INSIDER_BACKGROUND_COLOR,
            ),
        )
    }

    @Test
    fun `returns insider eligible card when label has cta but retailer is not unpaid with revamp`() {
        // Revamp experiment off, so isUnpaidWithRevamp is false even though a cta is present.
        stubLabel(InsiderLabel(title = LABEL_TITLE, ctaText = LABEL_CTA_TEXT, ctaLink = LABEL_CTA_LINK))

        val result = producer.produce(
            sessionData = retailerSessionData,
            retailer = retailer,
            brand = brand,
            promoBundle = promoBundle,
            applicableMembershipBenefits = benefits(INSIDER_DISCOUNT_BPS),
            brandPromos = listOf(),
            shouldShowDdpWhitelistedInfo = false,
            isFbfBenefitsRetailer = false,
        )!!

        assertThat(result.type).isEqualTo(INSIDER_ELIGIBLE)
        assertThat(result.title).isEqualTo(LABEL_TITLE)
        assertThat(result.toPromoDisplayText().ctaNavigationAction!!.deferredToClientAction!!.insiderEligibleMetaData)
            .isEqualTo(InsiderEligibleMetaData(insiderModalContext = BRAND_PAGE))
    }

    @Test
    fun `insider eligible card for a faire source brand opens the modal with the faire source brand page context`() {
        stubLabel(InsiderLabel(title = LABEL_TITLE, ctaText = LABEL_CTA_TEXT, ctaLink = LABEL_CTA_LINK))
        every {
            brandPageInsiderModalContextSelector.getBrandPageInsiderModalContext(brand, true)
        } returns FAIRE_SOURCE_BRAND_PAGE

        val result = producer.produce(
            sessionData = retailerSessionData,
            retailer = retailer,
            brand = brand,
            promoBundle = promoBundle,
            applicableMembershipBenefits = benefits(INSIDER_DISCOUNT_BPS),
            brandPromos = listOf(),
            shouldShowDdpWhitelistedInfo = false,
            isFbfBenefitsRetailer = true,
        )!!

        assertThat(result.toPromoDisplayText().ctaNavigationAction!!.deferredToClientAction!!.insiderEligibleMetaData)
            .isEqualTo(InsiderEligibleMetaData(insiderModalContext = FAIRE_SOURCE_BRAND_PAGE))
    }

    @Test
    fun `returns insider eligible no-action card when label has no cta`() {
        stubLabel(InsiderLabel(title = LABEL_TITLE))

        val result = producer.produce(
            sessionData = retailerSessionData,
            retailer = retailer,
            brand = brand,
            promoBundle = promoBundle,
            applicableMembershipBenefits = benefits(INSIDER_DISCOUNT_BPS),
            brandPromos = listOf(),
            shouldShowDdpWhitelistedInfo = false,
            isFbfBenefitsRetailer = false,
        )!!

        assertThat(result.type).isEqualTo(INSIDER_ELIGIBLE)
        assertThat(result.title).isEqualTo(LABEL_TITLE)
    }

    @Test
    fun `falls back to label text for the title when title is null`() {
        // Label has no title, only text -> title resolves to the text via title ?: text.
        stubLabel(InsiderLabel(text = LABEL_TEXT))

        val result = producer.produce(
            sessionData = retailerSessionData,
            retailer = retailer,
            brand = brand,
            promoBundle = promoBundle,
            applicableMembershipBenefits = benefits(INSIDER_DISCOUNT_BPS),
            brandPromos = listOf(),
            shouldShowDdpWhitelistedInfo = false,
            isFbfBenefitsRetailer = false,
        )!!

        assertThat(result.title).isEqualTo(LABEL_TEXT)
    }

    @Test
    fun `falls back to tooltip cta text for the cta when cta text is null`() {
        // Label has no ctaText, only tooltipCtaText -> ctaText resolves via ctaText ?: tooltipCtaText.
        stubLabel(InsiderLabel(title = LABEL_TITLE, tooltipCtaText = LABEL_TOOLTIP_CTA_TEXT))

        val displayText = producer.produce(
            sessionData = retailerSessionData,
            retailer = retailer,
            brand = brand,
            promoBundle = promoBundle,
            applicableMembershipBenefits = benefits(INSIDER_DISCOUNT_BPS),
            brandPromos = listOf(),
            shouldShowDdpWhitelistedInfo = false,
            isFbfBenefitsRetailer = false,
        )!!.toPromoDisplayText()

        assertThat(displayText.ctaText).isEqualTo(LABEL_TOOLTIP_CTA_TEXT)
    }

    @Test
    fun `returns null when label builder returns no label for the brand`() {
        every {
            insiderBrandLabelBuilder.getBrandPageHeaderLabels(any(), any(), any(), any())
        } returns mapOf()

        val result = producer.produce(
            sessionData = retailerSessionData,
            retailer = retailer,
            brand = brand,
            promoBundle = promoBundle,
            applicableMembershipBenefits = benefits(INSIDER_DISCOUNT_BPS),
            brandPromos = listOf(),
            shouldShowDdpWhitelistedInfo = false,
            isFbfBenefitsRetailer = false,
        )

        assertThat(result).isNull()
    }

    @Test
    fun `returns null when label has no title or text`() {
        // A label with neither title nor text is non-convertible; the producer logs a warning and returns null.
        stubLabel(InsiderLabel())

        val result = producer.produce(
            sessionData = retailerSessionData,
            retailer = retailer,
            brand = brand,
            promoBundle = promoBundle,
            applicableMembershipBenefits = benefits(INSIDER_DISCOUNT_BPS),
            brandPromos = listOf(),
            shouldShowDdpWhitelistedInfo = false,
            isFbfBenefitsRetailer = false,
        )

        assertThat(result).isNull()
    }

    @Test
    fun `strips insider duties benefits from label builder input when brand is DDP whitelisted`() {
        every {
            insiderBrandLabelBuilder.getBrandPageHeaderLabels(any(), any(), any(), any())
        } answers {
            val passedBenefits = secondArg<Map<Token<BRAND>, ApplicableMembershipBenefits>>()[brandToken]!!
            val title = if (passedBenefits.hasAnyFreeDuties()) "Free shipping & duties with Insider" else LABEL_TITLE
            mapOf(brandToken to InsiderBenefitsWithLabel(insiderBenefits = passedBenefits, insiderLabel = InsiderLabel(title = title)))
        }

        val result = producer.produce(
            sessionData = retailerSessionData,
            retailer = retailer,
            brand = brand,
            promoBundle = promoBundle,
            applicableMembershipBenefits = benefits(INSIDER_FREE_SHIPPING, INSIDER_FREE_DUTIES),
            brandPromos = listOf(),
            shouldShowDdpWhitelistedInfo = true,
            isFbfBenefitsRetailer = false,
        )!!

        assertThat(result.title).isEqualTo(LABEL_TITLE)
    }

    private fun stubLabel(label: InsiderLabel?) {
        every {
            insiderBrandLabelBuilder.getBrandPageHeaderLabels(any(), any(), any(), any())
        } returns mapOf(
            brandToken to InsiderBenefitsWithLabel(
                insiderBenefits = benefits(INSIDER_DISCOUNT_BPS),
                insiderLabel = label,
            ),
        )
    }

    private fun benefits(
        vararg types: ApplicableMembershipBenefits.ApplicableMembershipBenefitType,
    ): ApplicableMembershipBenefits {
        return ApplicableMembershipBenefits(
            benefits = types.toList(),
            discountPercentage = 0,
        )
    }
}
