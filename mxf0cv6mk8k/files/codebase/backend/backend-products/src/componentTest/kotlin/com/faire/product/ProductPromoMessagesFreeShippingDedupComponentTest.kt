package com.faire.product

import com.faire.brand.ImportShipmentInfoGenerator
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
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionDataProvider
import com.faire.direct.FaireDirectBenefitsFetcher
import com.faire.fbf.faire_source.FaireSourceMinimumOrderAmountResolver
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.Brand
import com.faire.proto.data.FaireFundedPromo.PromoType.NEW_ARRIVALS_FREE_SHIPPING
import com.faire.proto.data.FreeShippingInformation.FreeShippingReason
import com.faire.proto.data.FulfilledByFaireStatusType
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.InformationMessage.Type.BRAND_PROMO
import com.faire.proto.data.InformationMessage.Type.FAIRE_SOURCE_BANNER
import com.faire.proto.data.InsiderLabel
import com.faire.proto.data.Membership
import com.faire.proto.data.Product
import com.faire.proto.data.Retailer
import com.faire.retailers.free_shipping.FreeShippingRule
import com.faire.retailers.insider.CoreInsiderBenefitService
import com.faire.retailers.insider.CoreInsiderBrandLabelBuilder
import com.faire.retailers.insider.CoreInsiderBrandLabelBuilder.Companion.InsiderBenefitsWithLabel
import com.faire.settings.BackendTestSettingsModule
import com.faire.settings.ExclusivitySetting.ENABLE_EXCLUSIVITY_AGREEMENTS_FOR_RETAILERS_230915
import com.faire.settings.Settings
import com.faire.settings.SettingsMutator
import com.faire.shipments.FreeShippingReasonAndInfo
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
internal class ProductPromoMessagesFreeShippingDedupComponentTest {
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
    @Inject private lateinit var settingsMutator: SettingsMutator
    @Inject private lateinit var insiderBrandLabelBuilder: CoreInsiderBrandLabelBuilder
    @Inject private lateinit var insiderBenefitService: CoreInsiderBenefitService
    @Inject private lateinit var faireDirectBenefitsFetcher: FaireDirectBenefitsFetcher

    private val actionScopedRequestInformation = mockk<ActionScopedOptional<RequestInformation>>()
    private val freeShippingService = mockk<FreeShippingService>()
    private val wireCache = mockk<WireCache>()
    private val faireFundedPromoService = mockk<FaireFundedPromoService>()
    private val brandPromoCollectionFetcher = mockk<BrandPromoCollectionFetcher>()
    private val brandPromoDescriptions = mockk<BrandPromoDescriptions>()
    private val importShipmentInfoGenerator = mockk<ImportShipmentInfoGenerator>()
    private val insiderBrandLabelBuilderForPromoMessages = mockk<CoreInsiderBrandLabelBuilder>()
    private val sessionDataProvider = mockk<SessionDataProvider>()

    private val retailerToken = Token.generate<RETAILER>()
    private val brandToken = Token.generate<BRAND>()
    private val productToken = Token.generate<PRODUCT>()
    private val brand = Brand(
        token = brandToken.id,
        name = "Test Brand",
        fulfilledByFaireStatus = FulfilledByFaireStatusType.NOT_ENROLLED,
    )
    private val activeInsiderRetailer = Retailer(
        token = retailerToken.id,
        memberships = listOf(Membership(type = Membership.Type.SELECT, active = true)),
        createdAt = 1L,
        country = "USA",
    )
    private val insiderLabel = InsiderLabel(text = "Free shipping with Insider")
    private val newArrivalsFreeShippingPromo = FaireFundedPromo(
        freeShipping = true,
        promoType = NEW_ARRIVALS_FREE_SHIPPING,
    )
    private val faireSourceBanner = InformationMessage(
        type = FAIRE_SOURCE_BANNER,
        text = "Free shipping for Insiders.",
        title = "Bundle with any Faire Source brand and share the \$100 minimum.",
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
            brandFundedPromoStringCalculator = mockk(relaxed = true),
            freeShippingRules = listOf<FreeShippingRule>(),
            freeShippingManager = mockk(relaxed = true),
            insiderBrandLabelBuilder = insiderBrandLabelBuilderForPromoMessages,
            shippingRateCardFetcher = mockk(relaxed = true),
            shippingAddressResolver = mockk(relaxed = true),
            brandLowestTierFreeShippingPromoFetcher = mockk(relaxed = true),
            moneyChanger = mockk(relaxed = true),
            moneyFormatter = mockk(relaxed = true),
            volumeBasedDiscountService = mockk(relaxed = true),
            faireFulfillmentEligibilityChecker = mockk(relaxed = true),
            faireSourceMinimumOrderAmountResolver = mockk<FaireSourceMinimumOrderAmountResolver>(relaxed = true),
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

    private val pdpShippingAndReturnPoliciesSectionService by lazy {
        RealPdpShippingAndReturnPoliciesSectionService(
            productPromoMessagesService = mockk(relaxed = true),
            actionScopedRequestInformation = actionScopedRequestInformation,
            insiderBenefitService = insiderBenefitService,
            insiderBrandLabelBuilder = insiderBrandLabelBuilder,
            faireDirectBenefitsFetcher = faireDirectBenefitsFetcher,
            freeShippingService = freeShippingService,
        )
    }

    @Before
    fun setUp() {
        settingsMutator.writeSingleValue(ENABLE_EXCLUSIVITY_AGREEMENTS_FOR_RETAILERS_230915, false)
        every { sessionDataProvider.get() } returns null
        every { actionScopedRequestInformation.getIfInScope() } returns null
        every { insiderBenefitService.getBenefitsByBrands(any(), any()) } returns
            mapOf(brandToken to ApplicableMembershipBenefits())
        every { faireDirectBenefitsFetcher.hasFaireDirectFreeShippingWithBrand(any(), any()) } returns false
        every { insiderBrandLabelBuilder.getProductPageLabels(any(), any(), any(), any(), any()) } returns
            mapOf(brandToken to InsiderBenefitsWithLabel(ApplicableMembershipBenefits(), insiderLabel))
        every { insiderBrandLabelBuilder.buildProductPageTrialNuxBanner(any(), any(), any()) } returns null
        every {
            insiderBrandLabelBuilderForPromoMessages.buildPdpInsiderBanner(
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
            )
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
            val faireFundedPromo = thirdArg<FaireFundedPromo?>()
            if (faireFundedPromo?.freeShipping == true) "Free shipping" else null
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
    fun `active Insider with New Arrivals hides duplicate BRAND_PROMO Free shipping`() {
        every { freeShippingService.getFreeShippingReason(activeInsiderRetailer, setOf(brand)) } returns
            mapOf(brandToken to FreeShippingReasonAndInfo(FreeShippingReason.INSIDER_MEMBERSHIP_XB_SHIPPING))

        val promoMessages = productPromoMessagesService.getProductPromoMessages(
            retailer = activeInsiderRetailer,
            productToken = productToken,
            brand = brand,
            brandMinimum = null,
            suppressBannersUnderAboveTheFoldRedesign = false,
            hasExclusivityPromoMessage = false,
        ).messages

        assertThat(promoMessages).noneMatch { it.type == BRAND_PROMO && it.text == "Free shipping" }

        val response = pdpShippingAndReturnPoliciesSectionService.generateProductPromoMessagesResponse(
            retailer = activeInsiderRetailer,
            brand = brand,
            promoMessages = promoMessages + faireSourceBanner,
            importShipmentInfo = "Ships from United States",
            brandMinimum = null,
        )

        assertThat(response.insiderLabel?.text).isEqualTo("Free shipping with Insider")
        assertThat(response.promoMessages).anyMatch { it.type == FAIRE_SOURCE_BANNER }
        assertThat(response.promoMessages).noneMatch { it.type == BRAND_PROMO && it.text == "Free shipping" }
    }
}
