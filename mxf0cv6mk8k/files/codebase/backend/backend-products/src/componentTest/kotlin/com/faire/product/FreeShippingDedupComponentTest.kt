package com.faire.product

import com.faire.brand.ImportShipmentInfoGenerator
import com.faire.brand.promos.BrandPromoCollectionFetcher
import com.faire.brand.promos.BrandPromoDescriptions
import com.faire.brand.promos.FaireFundedPromoService
import com.faire.brand.promos.NextOrActivePromotionalEventFetcher
import com.faire.brand.promos.NullablePromotionalEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.UrlFactory
import com.faire.core.cache.WireCache
import com.faire.core.cache.getProduct
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSessionCurrencyProvider
import com.faire.direct.FaireDirectBenefitsFetcher
import com.faire.exclusivity_promo.ExclusivityPromoLabelBuilder
import com.faire.fbf.FaireFulfillmentEligibilityChecker
import com.faire.fbf.faire_source.FaireSourceMinimumOrderAmountResolver
import com.faire.localization.MoneyFormatter
import com.faire.money.MoneyChanger
import com.faire.persistence.Transactor
import com.faire.proto.data.Address
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.Brand
import com.faire.proto.data.FreeShippingInformation.FreeShippingReason
import com.faire.proto.data.FulfilledByFaireStatusType
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.InformationMessage.Style
import com.faire.proto.data.InformationMessage.Type.INSIDER_UNDER_THRESHOLD
import com.faire.proto.data.InsiderLabel
import com.faire.proto.data.Membership
import com.faire.proto.data.Product
import com.faire.proto.data.Retailer
import com.faire.relationship_statistics.CoreVolumeBasedDiscountService
import com.faire.retailers.free_shipping.FreeShippingManager
import com.faire.retailers.free_shipping.FreeShippingRule
import com.faire.retailers.insider.CoreInsiderBenefitService
import com.faire.retailers.insider.CoreInsiderBrandLabelBuilder
import com.faire.retailers.insider.CoreInsiderBrandLabelBuilder.Companion.InsiderBenefitsWithLabel
import com.faire.retailers.restrictions.RetailerRestrictionDisclaimerGenerator
import com.faire.settings.BackendTestSettingsModule
import com.faire.settings.Settings
import com.faire.shipments.FreeShippingReasonAndInfo
import com.faire.shipments.FreeShippingReasonByCategory
import com.faire.shipments.FreeShippingService
import com.faire.shipments.ShippingAddressResolver
import com.faire.shipments.cost_prediction.BrandLowestTierFreeShippingPromoFetcher
import com.faire.shipments.cost_prediction.BrandShippingZoneFetcher
import com.faire.shipments.profile.ShipFromAddressResolver
import com.faire.test.FaireTestRule
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class FreeShippingDedupComponentTest {
    @get:Rule
    val rule: FaireTestRule = FaireTestRule.Builder()
        .extraModules(
            BackendTestSettingsModule(),
            object : KAbstractModule() {
                override fun configure() {
                    bind<CoreInsiderBrandLabelBuilder>().toInstance(mockk(relaxed = true))
                    bind<CoreInsiderBenefitService>().toInstance(mockk(relaxed = true))
                    bind<FaireDirectBenefitsFetcher>().toInstance(mockk(relaxed = true))
                }
            },
        )
        .build()

    @Inject private lateinit var settings: Settings
    @Inject private lateinit var insiderBrandLabelBuilder: CoreInsiderBrandLabelBuilder
    @Inject private lateinit var insiderBenefitService: CoreInsiderBenefitService
    @Inject private lateinit var faireDirectBenefitsFetcher: FaireDirectBenefitsFetcher

    private val actionScopedRequestInformation = mockk<ActionScopedOptional<RequestInformation>>()
    private val freeShippingService = mockk<FreeShippingService>()

    private val retailerToken = Token.generate<RETAILER>()
    private val brandToken = Token.generate<BRAND>()
    private val productToken = Token.generate<PRODUCT>()
    private val brand = Brand(
        token = brandToken.id,
        name = "Test Brand",
        fulfilledByFaireStatus = FulfilledByFaireStatusType.NOT_ENROLLED,
    )
    private val product = Product(token = productToken.id, brandToken = brandToken.id)
    private val activeInsiderRetailer = baseRetailer(
        memberships = listOf(Membership(type = Membership.Type.SELECT, active = true)),
    )
    private val eligibleNonEnrolledRetailer = baseRetailer()
    private val insiderLabel = InsiderLabel(text = "Free shipping with Insider")
    private val insiderBanner = InformationMessage(
        type = INSIDER_UNDER_THRESHOLD,
        text = "Free shipping with Insider",
        style = Style.REGULAR,
    )

    private val productPromoMessagesService by lazy { buildProductPromoMessagesService() }

    private val sectionService by lazy {
        RealPdpShippingAndReturnPoliciesSectionService(
            productPromoMessagesService = productPromoMessagesService,
            actionScopedRequestInformation = actionScopedRequestInformation,
            insiderBenefitService = insiderBenefitService,
            insiderBrandLabelBuilder = insiderBrandLabelBuilder,
            faireDirectBenefitsFetcher = faireDirectBenefitsFetcher,
            freeShippingService = freeShippingService,
        )
    }

    @Before
    fun setUp() {
        every { actionScopedRequestInformation.getIfInScope() } returns null
        every { insiderBenefitService.getBenefitsByBrands(any(), any()) } returns
            mapOf(brandToken to ApplicableMembershipBenefits())
        every { faireDirectBenefitsFetcher.hasFaireDirectFreeShippingWithBrand(any(), any()) } returns false
        every { insiderBrandLabelBuilder.getProductPageLabels(any(), any(), any(), any(), any()) } returns
            mapOf(brandToken to InsiderBenefitsWithLabel(ApplicableMembershipBenefits(), insiderLabel))
        every { insiderBrandLabelBuilder.buildProductPageTrialNuxBanner(any(), any(), any()) } returns null
        every { freeShippingService.getFreeShippingReasonPerCategory(any(), any()) } returns
            FreeShippingReasonByCategory(brandFundedFreeShipping = null, faireFundedFreeShipping = null)
        every { freeShippingService.wouldApplyFreeShippingDedup(any(), any<Brand>()) } returns false
        every { freeShippingService.getFreeShippingReason(any(), any()) } returns mapOf()
        every { freeShippingService.getFreeShippingReasonPreferringBrandPromosForNonInsiders(any(), any()) } returns mapOf()
        every { insiderBrandLabelBuilder.buildPdpInsiderBanner(any(), any(), any(), any(), any(), any(), any()) } returns null
    }

    @Test
    fun `eligible non-enrolled retailer suppresses insider banner when brand wins`() {
        stubBothOffers(eligibleNonEnrolledRetailer)
        every { insiderBrandLabelBuilder.buildPdpInsiderBanner(any(), any(), any(), any(), any(), any(), any()) } returns
            insiderBanner
        every { freeShippingService.getFreeShippingReason(eligibleNonEnrolledRetailer, setOf(brand)) } returns
            mapOf(brandToken to FreeShippingReasonAndInfo(FreeShippingReason.BRAND_DISCOUNT))

        val result = produceProductPromoMessagesResponse(eligibleNonEnrolledRetailer)

        assertThat(result.promoMessages.map { it.type }).doesNotContain(INSIDER_UNDER_THRESHOLD)
        assertThat(result.insiderLabel).isNull()
    }

    @Test
    fun `eligible non-enrolled retailer keeps insider banner when Insider wins`() {
        stubBothOffers(eligibleNonEnrolledRetailer)
        every { insiderBrandLabelBuilder.buildPdpInsiderBanner(any(), any(), any(), any(), any(), any(), any()) } returns
            insiderBanner
        every { freeShippingService.getFreeShippingReason(eligibleNonEnrolledRetailer, setOf(brand)) } returns
            mapOf(brandToken to FreeShippingReasonAndInfo(FreeShippingReason.INSIDER_MEMBERSHIP_XB_SHIPPING))
        every {
            freeShippingService.getFreeShippingReasonPreferringBrandPromosForNonInsiders(
                eligibleNonEnrolledRetailer,
                setOf(brand),
            )
        } returns mapOf(brandToken to FreeShippingReasonAndInfo(FreeShippingReason.INSIDER_MEMBERSHIP_XB_SHIPPING))

        val result = produceProductPromoMessagesResponse(eligibleNonEnrolledRetailer)

        assertThat(result.promoMessages.map { it.type }).contains(INSIDER_UNDER_THRESHOLD)
        assertThat(result.insiderLabel).isNull()
    }

    @Test
    fun `eligible non-enrolled retailer keeps insider banner when guaranteed free shipping wins`() {
        stubBothOffers(eligibleNonEnrolledRetailer)
        every { insiderBrandLabelBuilder.buildPdpInsiderBanner(any(), any(), any(), any(), any(), any(), any()) } returns
            insiderBanner
        val gfsWins = mapOf(
            brandToken to FreeShippingReasonAndInfo(FreeShippingReason.GUARANTEED_BRAND_FREE_SHIPPING_THRESHOLD),
        )
        every { freeShippingService.getFreeShippingReason(eligibleNonEnrolledRetailer, setOf(brand)) } returns gfsWins
        every {
            freeShippingService.getFreeShippingReasonPreferringBrandPromosForNonInsiders(
                eligibleNonEnrolledRetailer,
                setOf(brand),
            )
        } returns gfsWins

        val result = produceProductPromoMessagesResponse(eligibleNonEnrolledRetailer)

        assertThat(result.promoMessages.map { it.type }).contains(INSIDER_UNDER_THRESHOLD)
        assertThat(result.insiderLabel).isNull()
    }

    @Test
    fun `enrolled Insider never returns insider banner in promoMessages`() {
        stubBothOffers(activeInsiderRetailer)
        every { insiderBrandLabelBuilder.buildPdpInsiderBanner(any(), any(), any(), any(), any(), any(), any()) } returns
            insiderBanner
        every { freeShippingService.getFreeShippingReason(activeInsiderRetailer, setOf(brand)) } returns
            mapOf(brandToken to FreeShippingReasonAndInfo(FreeShippingReason.INSIDER_MEMBERSHIP_XB_SHIPPING))

        val result = produceProductPromoMessagesResponse(activeInsiderRetailer)

        assertThat(result.promoMessages.map { it.type }).doesNotContain(INSIDER_UNDER_THRESHOLD)
        assertThat(result.insiderLabel).isEqualTo(insiderLabel)
    }

    @Test
    fun `enrolled Insider suppresses insiderLabel when brand wins`() {
        stubBothOffers(activeInsiderRetailer)
        every { freeShippingService.getFreeShippingReason(activeInsiderRetailer, setOf(brand)) } returns
            mapOf(brandToken to FreeShippingReasonAndInfo(FreeShippingReason.BRAND_DISCOUNT))

        val result = sectionService.generateProductPromoMessagesResponse(
            retailer = activeInsiderRetailer,
            brand = brand,
            promoMessages = listOf(),
            importShipmentInfo = null,
            brandMinimum = null,
        )

        assertThat(result.insiderLabel).isNull()
    }

    @Test
    fun `enrolled Insider keeps insiderLabel when Insider wins`() {
        stubBothOffers(activeInsiderRetailer)
        every { freeShippingService.getFreeShippingReason(activeInsiderRetailer, setOf(brand)) } returns
            mapOf(brandToken to FreeShippingReasonAndInfo(FreeShippingReason.INSIDER_MEMBERSHIP_XB_SHIPPING))

        val result = sectionService.generateProductPromoMessagesResponse(
            retailer = activeInsiderRetailer,
            brand = brand,
            promoMessages = listOf(),
            importShipmentInfo = null,
            brandMinimum = null,
        )

        assertThat(result.insiderLabel).isEqualTo(insiderLabel)
    }

    @Test
    fun `enrolled Insider with only Insider offer keeps insiderLabel without triggering dedup`() {
        every { freeShippingService.getFreeShippingReasonPerCategory(any(), any()) } returns
            FreeShippingReasonByCategory(
                brandFundedFreeShipping = null,
                faireFundedFreeShipping = FreeShippingReasonAndInfo(FreeShippingReason.INSIDER_MEMBERSHIP_XB_SHIPPING),
            )
        every { freeShippingService.wouldApplyFreeShippingDedup(activeInsiderRetailer, brand) } returns false

        val result = sectionService.generateProductPromoMessagesResponse(
            retailer = activeInsiderRetailer,
            brand = brand,
            promoMessages = listOf(),
            importShipmentInfo = null,
            brandMinimum = null,
        )

        assertThat(result.insiderLabel).isEqualTo(insiderLabel)
    }

    private fun produceProductPromoMessagesResponse(retailer: Retailer) =
        sectionService.generateProductPromoMessagesResponse(
            retailer = retailer,
            brand = brand,
            promoMessages = productPromoMessagesService.getProductPromoMessages(
                retailer = retailer,
                productToken = productToken,
                brand = brand,
                brandMinimum = null,
                suppressBannersUnderAboveTheFoldRedesign = false,
                hasExclusivityPromoMessage = false,
            ).messages,
            importShipmentInfo = null,
            brandMinimum = null,
        )

    private fun buildProductPromoMessagesService(): RealProductPromoMessagesService {
        val wireCache = mockk<WireCache>()
        every { wireCache.getProduct(productToken.id) } returns product

        val requestInformationProvider = mockk<ActionScopedOptional<RequestInformation>>()
        every { requestInformationProvider.getIfInScope() } returns null

        val sessionDataProvider = mockk<SessionDataProvider>()
        every { sessionDataProvider.get() } returns null

        val faireFundedPromoService = mockk<FaireFundedPromoService>()
        every {
            faireFundedPromoService.getFaireFundedPromos(any<Set<Token<BRAND>>>(), any())
        } returns mapOf()

        val importShipmentInfoGenerator = mockk<ImportShipmentInfoGenerator>()
        every {
            importShipmentInfoGenerator.getShippingAndDutiesMessages(
                retailer = any(),
                brand = any(),
                isProductPage = any(),
                isGeneratingInfoText = any(),
            )
        } returns listOf()

        val freeShippingManager = mockk<FreeShippingManager>()
        every { freeShippingManager.hasFaireDirectFreeShippingForBrand(any(), any()) } returns false

        val brandPromoCollectionFetcher = mockk<BrandPromoCollectionFetcher>()
        every { brandPromoCollectionFetcher.getExposedEligiblePromotionsForBrandAndRetailer(any(), any()) } returns listOf()

        val nextOrActivePromotionalEventFetcher = mockk<NextOrActivePromotionalEventFetcher>()
        every { nextOrActivePromotionalEventFetcher.getNextOrActive(any()) } returns
            NullablePromotionalEvent(promotionalEvent = null)

        val volumeBasedDiscountService = mockk<CoreVolumeBasedDiscountService>()
        every { volumeBasedDiscountService.volumeBasedDiscountEnabled() } returns false

        val faireFulfillmentEligibilityChecker = mockk<FaireFulfillmentEligibilityChecker>()
        every { faireFulfillmentEligibilityChecker.isFbfBenefitsBrandStatusType(any()) } returns false
        every { faireFulfillmentEligibilityChecker.isFaireSourceBrandForRetailer(any(), any()) } returns false

        val shippingAddressResolver = mockk<ShippingAddressResolver>()
        every { shippingAddressResolver.resolveAddress(any()) } returns Address(country = "US")
        val shippingRateCardFetcher = mockk<BrandShippingZoneFetcher>()
        every { shippingRateCardFetcher.getGuaranteedFreeShippingZoneMinAmount(any(), any()) } returns null

        return RealProductPromoMessagesService(
            brandPromoCollectionFetcher = brandPromoCollectionFetcher,
            brandPromoDiscountMatcher = mockk(relaxed = true),
            cartClient = mockk(relaxed = true),
            wireCache = wireCache,
            stringTranslator = mockk(relaxed = true),
            sessionDataProvider = sessionDataProvider,
            userSessionCurrencyProvider = mockk<UserSessionCurrencyProvider>(relaxed = true),
            appliedBrandPromoCalculator = mockk(relaxed = true),
            nextOrActivePromotionalEventFetcher = nextOrActivePromotionalEventFetcher,
            brandPromoCollectionService = mockk(relaxed = true),
            settings = settings,
            faireFundedPromoService = faireFundedPromoService,
            importShipmentInfoGenerator = importShipmentInfoGenerator,
            exclusivityPromoLabelBuilder = mockk<ExclusivityPromoLabelBuilder>(relaxed = true),
            requestInformationProvider = requestInformationProvider,
            retailerRestrictionDisclaimerGenerator = mockk<RetailerRestrictionDisclaimerGenerator>(relaxed = true),
            brandPromoDescriptions = mockk<BrandPromoDescriptions>(relaxed = true),
            brandFundedPromoStringCalculator = mockk(relaxed = true),
            freeShippingRules = listOf<FreeShippingRule>(),
            freeShippingManager = freeShippingManager,
            insiderBrandLabelBuilder = insiderBrandLabelBuilder,
            shippingRateCardFetcher = shippingRateCardFetcher,
            shippingAddressResolver = shippingAddressResolver,
            brandLowestTierFreeShippingPromoFetcher = mockk<BrandLowestTierFreeShippingPromoFetcher>(relaxed = true),
            moneyChanger = mockk<MoneyChanger>(relaxed = true),
            moneyFormatter = mockk<MoneyFormatter>(relaxed = true),
            volumeBasedDiscountService = volumeBasedDiscountService,
            faireFulfillmentEligibilityChecker = faireFulfillmentEligibilityChecker,
            faireSourceMinimumOrderAmountResolver = mockk<FaireSourceMinimumOrderAmountResolver>(relaxed = true),
            urlFactoryBuilderProvider = mockk<UrlFactory.Builder.Provider>(relaxed = true),
            transactor = mockk<Transactor>(relaxed = true),
            shipFromAddressResolver = mockk<ShipFromAddressResolver>(relaxed = true),
            freeShippingService = freeShippingService,
            universalTermsPromoMessageResolver = ProductPromoMessagesServiceFixture.universalTermsPromoMessageResolver(
                isEligible = false,
            ),
            pdpBrandPromoDescriptionFormatter = ProductPromoMessagesServiceFixture.passthroughFormatter(),
        )
    }

    private fun stubBothOffers(retailer: Retailer) {
        every { freeShippingService.getFreeShippingReasonPerCategory(retailer, brand) } returns
            FreeShippingReasonByCategory(
                brandFundedFreeShipping = FreeShippingReasonAndInfo(FreeShippingReason.BRAND_DISCOUNT),
                faireFundedFreeShipping = FreeShippingReasonAndInfo(FreeShippingReason.INSIDER_MEMBERSHIP_XB_SHIPPING),
            )
        every { freeShippingService.wouldApplyFreeShippingDedup(retailer, brand) } returns true
        val brandWins = mapOf(brandToken to FreeShippingReasonAndInfo(FreeShippingReason.BRAND_DISCOUNT))
        every { freeShippingService.getFreeShippingReason(retailer, setOf(brand)) } returns brandWins
        every { freeShippingService.getFreeShippingReasonPreferringBrandPromosForNonInsiders(retailer, setOf(brand)) } returns
            brandWins
    }

    private fun baseRetailer(memberships: List<Membership> = listOf()): Retailer = Retailer(
        token = retailerToken.id,
        createdAt = 1_000_000L,
        country = "US",
        currency = "USD",
        memberships = memberships,
    )
}
