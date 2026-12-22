package com.faire.product

import com.faire.brand.ImportShipmentInfoGenerator
import com.faire.brand.promos.BrandFundedPromoStringCalculator
import com.faire.brand.promos.BrandPromoCollectionFetcher
import com.faire.brand.promos.BrandPromoDescriptions
import com.faire.brand.promos.FaireFundedPromo
import com.faire.brand.promos.FaireFundedPromoService
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.core.cache.WireCache
import com.faire.core.cache.getProduct
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.FakeLoggedOutSessionData
import com.faire.core.session.FakeRetailerSessionData
import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionDataProvider
import com.faire.fbf.FaireFulfillmentEligibilityChecker
import com.faire.pdp.ProductPageSetting.PDP_INFO_HIERARCHY_REDESIGN_ATF_260810
import com.faire.proto.data.Brand
import com.faire.proto.data.BrandPromo
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.data.FaireFundedPromo.PromoType.NEW_ARRIVALS_FREE_SHIPPING
import com.faire.proto.data.FulfilledByFaireStatusType
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.InformationMessage.Style.PROMO
import com.faire.proto.data.InformationMessage.Type.BRAND_PROMO
import com.faire.proto.data.InformationMessage.Type.FAIRE_SOURCE_BANNER
import com.faire.proto.data.InformationMessage.Type.INSIDER_UPSELL
import com.faire.proto.data.InformationMessage.Type.INTERNATIONAL_SHIPPING_PROMO
import com.faire.proto.data.InformationMessage.Type.VOLUME_PRICING
import com.faire.proto.data.Product
import com.faire.proto.data.PromoDisplayText
import com.faire.proto.data.Retailer
import com.faire.relationship_statistics.CoreVolumeBasedDiscountService
import com.faire.relationship_statistics.VolumeBasedDiscountTierEnum
import com.faire.retailers.free_shipping.FreeShippingRule
import com.faire.retailers.insider.CoreInsiderBrandLabelBuilder
import com.faire.settings.BackendTestSettingsModule
import com.faire.settings.ExclusivitySetting.ENABLE_EXCLUSIVITY_AGREEMENTS_FOR_RETAILERS_230915
import com.faire.settings.FulfilledByFaireSetting.FAIRE_SOURCE_PRODUCT_PAGE_BANNER_CONDUCTOR_260325
import com.faire.settings.Settings
import com.faire.settings.SettingsMutator
import com.faire.shipments.FreeShippingService
import com.faire.test.FaireTestRule
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class RealProductPromoMessagesServiceTest {
    @get:Rule
    val rule: FaireTestRule = FaireTestRule.Builder()
        .extraModules(BackendTestSettingsModule())
        .build()

    @Inject private lateinit var settings: Settings
    @Inject private lateinit var settingsMutator: SettingsMutator

    private val actionScopedRequestInformation = mockk<ActionScopedOptional<RequestInformation>>()
    private val freeShippingService = mockk<FreeShippingService>()
    private val wireCache = mockk<WireCache>()
    private val faireFundedPromoService = mockk<FaireFundedPromoService>()
    private val brandPromoCollectionFetcher = mockk<BrandPromoCollectionFetcher>()
    private val brandPromoDescriptions = mockk<BrandPromoDescriptions>()
    private val brandFundedPromoStringCalculator = mockk<BrandFundedPromoStringCalculator>()
    private val importShipmentInfoGenerator = mockk<ImportShipmentInfoGenerator>()
    private val insiderBrandLabelBuilder = mockk<CoreInsiderBrandLabelBuilder>()
    private val sessionDataProvider = mockk<SessionDataProvider>()
    private val volumeBasedDiscountService = mockk<CoreVolumeBasedDiscountService>(relaxed = true)
    private val faireFulfillmentEligibilityChecker = mockk<FaireFulfillmentEligibilityChecker>(relaxed = true)

    private val retailerToken = Token.generate<RETAILER>()
    private val brandToken = Token.generate<BRAND>()
    private val productToken = Token.generate<PRODUCT>()
    private val brand = Brand(
        token = brandToken.id,
        name = "Test Brand",
        fulfilledByFaireStatus = FulfilledByFaireStatusType.NOT_ENROLLED,
    )
    private val retailer = Retailer(token = retailerToken.id, createdAt = 1L, country = "USA")
    private val newArrivalsFreeShippingPromo = FaireFundedPromo(
        freeShipping = true,
        promoType = NEW_ARRIVALS_FREE_SHIPPING,
    )

    private val productPromoMessagesService by lazy {
        RealProductPromoMessagesService(
            brandPromoCollectionFetcher = brandPromoCollectionFetcher,
            brandPromoDiscountMatcher = mockk(relaxed = true),
            cartClient = mockk(relaxed = true),
            wireCache = wireCache,
            stringTranslator = mockk(relaxed = true),
            sessionDataProvider = sessionDataProvider,
            userSessionCurrencyProvider = mockk(relaxed = true),
            appliedBrandPromoCalculator = mockk(relaxed = true),
            nextOrActivePromotionalEventFetcher = mockk(relaxed = true),
            brandPromoCollectionService = mockk(relaxed = true),
            settings = settings,
            faireFundedPromoService = faireFundedPromoService,
            importShipmentInfoGenerator = importShipmentInfoGenerator,
            exclusivityPromoLabelBuilder = mockk(relaxed = true),
            requestInformationProvider = actionScopedRequestInformation,
            retailerRestrictionDisclaimerGenerator = mockk(relaxed = true),
            brandPromoDescriptions = brandPromoDescriptions,
            brandFundedPromoStringCalculator = brandFundedPromoStringCalculator,
            freeShippingRules = listOf<FreeShippingRule>(),
            freeShippingManager = mockk(relaxed = true),
            insiderBrandLabelBuilder = insiderBrandLabelBuilder,
            shippingRateCardFetcher = mockk(relaxed = true),
            shippingAddressResolver = mockk(relaxed = true),
            brandLowestTierFreeShippingPromoFetcher = mockk(relaxed = true),
            moneyChanger = mockk(relaxed = true),
            moneyFormatter = mockk(relaxed = true),
            volumeBasedDiscountService = volumeBasedDiscountService,
            faireFulfillmentEligibilityChecker = faireFulfillmentEligibilityChecker,
            faireSourceMinimumOrderAmountResolver = mockk(relaxed = true),
            urlFactoryBuilderProvider = mockk(relaxed = true),
            transactor = mockk(relaxed = true),
            shipFromAddressResolver = mockk(relaxed = true),
            freeShippingService = freeShippingService,
            universalTermsPromoMessageResolver = ProductPromoMessagesServiceFixture.universalTermsPromoMessageResolver(
                isEligible = false,
            ),
            pdpBrandPromoDescriptionFormatter = ProductPromoMessagesServiceFixture.passthroughFormatter(),
        )
    }

    @Before
    fun setUp() {
        settingsMutator.writeSingleValue(ENABLE_EXCLUSIVITY_AGREEMENTS_FOR_RETAILERS_230915, false)
        every { sessionDataProvider.get() } returns null
        every { actionScopedRequestInformation.getIfInScope() } returns null
        every {
            insiderBrandLabelBuilder.buildPdpInsiderBanner(any(), any(), any(), any(), any(), any(), any())
        } returns null
        every { freeShippingService.wouldApplyFreeShippingDedup(any(), any<Brand>()) } returns false
        every { freeShippingService.getFreeShippingReason(any(), any()) } returns mapOf()
        every { freeShippingService.getFreeShippingReasonPreferringBrandPromosForNonInsiders(any(), any()) } returns
            mapOf()
        every { wireCache.getProduct(productToken) } returns Product(
            token = productToken.id,
            brandToken = brandToken.id,
        )
        every { brandPromoCollectionFetcher.getExposedEligiblePromotionsForBrandAndRetailer(any(), any()) } returns
            listOf()
        every { brandFundedPromoStringCalculator.getPdpPromoModalInfo(any(), any(), any(), any(), any()) } returns null
        every {
            faireFundedPromoService.getFaireFundedPromos(
                brandTokens = setOf(brandToken),
                retailer = any(),
            )
        } returns mapOf(brandToken to newArrivalsFreeShippingPromo)
        every {
            brandPromoDescriptions.getDescriptionWithAppliedPromo(
                retailer = any(),
                brandPromoDetails = any(),
                faireFundedPromo = any(),
                hasInsiderFreeShipping = any(),
                showFreeShippingOrderMinimum = any(),
            )
        } answers {
            val brandPromoDetails = secondArg<List<BrandPromoDescriptions.BrandPromoDetails>>()
            if (brandPromoDetails.isNotEmpty()) "Brand promo" else null
        }
        every {
            importShipmentInfoGenerator.getShippingAndDutiesMessages(
                retailer = any(),
                brand = any(),
                isProductPage = any(),
                isGeneratingInfoText = any(),
            )
        } returns listOf()
    }

    @Test
    fun `hides the brand promo banner when the retailer is not eligible for the brand's promo collection`() {
        val promoMessages = productPromoMessagesService.getProductPromoMessages(
            retailer = retailer,
            productToken = productToken,
            brand = brand,
            brandMinimum = null,
            suppressBannersUnderAboveTheFoldRedesign = false,
            hasExclusivityPromoMessage = false,
        ).messages

        assertThat(promoMessages).noneMatch { it.type == BRAND_PROMO }
    }

    @Test
    fun `returns the brand promo modal built from the brand promo banner's collections`() {
        val collection = BrandPromoCollection(promos = listOf(BrandPromo(minimumCents = 10_000L, discountBps = 10_00L)))
        val modalInfo = PromoDisplayText.PromoModalInfo(title = "Brand promo details")
        every { brandPromoCollectionFetcher.getExposedEligiblePromotionsForBrandAndRetailer(any(), any()) } returns
            listOf(collection)
        every {
            brandFundedPromoStringCalculator.getPdpPromoModalInfo(
                brandName = "Test Brand",
                retailer = any(),
                brandPromoDetails = match { details -> details.single().promoCollection == collection },
                faireFundedPromo = newArrivalsFreeShippingPromo,
                hideFreeShipping = any(),
            )
        } returns modalInfo

        val assembly = productPromoMessagesService.getProductPromoMessages(
            retailer = retailer,
            productToken = productToken,
            brand = brand,
            brandMinimum = null,
            suppressBannersUnderAboveTheFoldRedesign = false,
            hasExclusivityPromoMessage = false,
            includeBrandPromoModalInfo = true,
        )

        assertThat(assembly.messages.map { it.type }).contains(BRAND_PROMO)
        assertThat(assembly.brandPromoModalInfo).isEqualTo(modalInfo)
    }

    @Test
    fun `returns every promo banner when the above the fold info hierarchy redesign is off`() {
        givenEveryPromoBannerIsEligible()
        settingsMutator.writeSingleValue(PDP_INFO_HIERARCHY_REDESIGN_ATF_260810, false)

        val promoMessages = productPromoMessagesService.getProductPromoMessages(
            retailer = retailer,
            productToken = productToken,
            brand = brand,
            brandMinimum = null,
            suppressBannersUnderAboveTheFoldRedesign = true,
            hasExclusivityPromoMessage = false,
        ).messages

        assertThat(promoMessages.map { it.type }).containsExactly(
            VOLUME_PRICING,
            INSIDER_UPSELL,
            FAIRE_SOURCE_BANNER,
            BRAND_PROMO,
            INTERNATIONAL_SHIPPING_PROMO,
        )
    }

    @Test
    fun `keeps only the insider and Faire Source banners when the above the fold info hierarchy redesign is on`() {
        givenEveryPromoBannerIsEligible()
        settingsMutator.writeSingleValue(PDP_INFO_HIERARCHY_REDESIGN_ATF_260810, true)

        val promoMessages = productPromoMessagesService.getProductPromoMessages(
            retailer = retailer,
            productToken = productToken,
            brand = brand,
            brandMinimum = null,
            suppressBannersUnderAboveTheFoldRedesign = true,
            hasExclusivityPromoMessage = false,
        ).messages

        assertThat(promoMessages.map { it.type }).containsExactly(INSIDER_UPSELL, FAIRE_SOURCE_BANNER)
    }

    @Test
    fun `keeps the promo messages the redesign parses into badges for the producer graph caller`() {
        givenEveryPromoBannerIsEligible()
        settingsMutator.writeSingleValue(PDP_INFO_HIERARCHY_REDESIGN_ATF_260810, true)

        val promoMessages = productPromoMessagesService.getProductPromoMessages(
            retailer = retailer,
            productToken = productToken,
            brand = brand,
            brandMinimum = null,
            suppressBannersUnderAboveTheFoldRedesign = false,
            hasExclusivityPromoMessage = false,
        ).messages

        assertThat(promoMessages.map { it.type }).contains(VOLUME_PRICING, BRAND_PROMO)
    }

    @Test
    fun `keeps the logged out brand promo banner when the redesign is on for a session without a retailer`() {
        givenEveryPromoBannerIsEligible()
        settingsMutator.writeSingleValue(PDP_INFO_HIERARCHY_REDESIGN_ATF_260810, true)
        every { sessionDataProvider.get() } returns FakeLoggedOutSessionData

        val promoMessages = productPromoMessagesService.getProductPromoMessages(
            retailer = null,
            productToken = productToken,
            brand = brand,
            brandMinimum = null,
            suppressBannersUnderAboveTheFoldRedesign = true,
            hasExclusivityPromoMessage = false,
        ).messages

        assertThat(promoMessages.map { it.type }).containsExactly(BRAND_PROMO, INTERNATIONAL_SHIPPING_PROMO)
    }

    private fun givenEveryPromoBannerIsEligible() {
        settingsMutator.writeSingleValue(FAIRE_SOURCE_PRODUCT_PAGE_BANNER_CONDUCTOR_260325, false)
        every { sessionDataProvider.get() } returns FakeRetailerSessionData(retailerToken)
        every {
            insiderBrandLabelBuilder.buildPdpInsiderBanner(any(), any(), any(), any(), any(), any(), any())
        } returns InformationMessage(type = INSIDER_UPSELL, style = PROMO, text = "Become an Insider")
        every { faireFulfillmentEligibilityChecker.isFbfBenefitsBrandStatusType(any()) } returns true
        every { faireFulfillmentEligibilityChecker.isFaireSourceEligibleRetailer(any<Retailer>()) } returns true
        every { volumeBasedDiscountService.volumeBasedDiscountEnabled() } returns true
        every {
            volumeBasedDiscountService.getEffectiveVolumeBasedDiscountTier(
                retailerToken = retailerToken,
                brandToken = brandToken,
                currentOrderVolume = 0,
            )
        } returns VolumeBasedDiscountTierEnum.GOLD
        every { brandPromoCollectionFetcher.getExposedEligiblePromotionsForBrandAndRetailer(any(), any()) } returns
            listOf(BrandPromoCollection(promos = listOf(BrandPromo(minimumCents = 10_000L))))
        every {
            importShipmentInfoGenerator.getShippingAndDutiesMessages(
                retailer = any(),
                brand = any(),
                isProductPage = any(),
                isGeneratingInfoText = any(),
            )
        } returns listOf(InformationMessage(type = INTERNATIONAL_SHIPPING_PROMO, text = "Duties included"))
    }
}
