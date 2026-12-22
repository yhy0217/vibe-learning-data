package com.faire.product

import com.faire.brand.ImportShipmentInfoGenerator
import com.faire.brand.promos.BrandPromoCollectionFetcher
import com.faire.brand.promos.BrandPromoCollectionService
import com.faire.brand.promos.BrandPromoDescriptions
import com.faire.brand.promos.BrandPromoDiscountMatcher
import com.faire.brand.promos.FaireFundedPromoService
import com.faire.brand.promos.NextOrActivePromotionalEventFetcher
import com.faire.brand.promos.PdpBrandPromoDescriptionFormatter
import com.faire.carts.CartClient
import com.faire.common.UrlFactory
import com.faire.core.cache.WireCache
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSessionCurrencyProvider
import com.faire.direct.FaireDirectBenefitsFetcher
import com.faire.discovery_terms.DiscoveryTermsCalculator
import com.faire.exclusivity_promo.ExclusivityPromoLabelBuilder
import com.faire.fbf.FaireFulfillmentEligibilityChecker
import com.faire.fbf.faire_source.FaireSourceMinimumOrderAmountResolver
import com.faire.localization.MoneyFormatter
import com.faire.localization.StringTranslator
import com.faire.money.MoneyChanger
import com.faire.persistence.KReadOnlySessionCall
import com.faire.persistence.Transactor
import com.faire.relationship_statistics.CoreVolumeBasedDiscountService
import com.faire.retailers.free_shipping.FreeShippingManager
import com.faire.retailers.free_shipping.FreeShippingRule
import com.faire.retailers.insider.CoreInsiderBenefitService
import com.faire.retailers.insider.CoreInsiderBrandLabelBuilder
import com.faire.retailers.restrictions.RetailerRestrictionDisclaimerGenerator
import com.faire.settings.Settings
import com.faire.shipments.FreeShippingService
import com.faire.shipments.ShippingAddressResolver
import com.faire.shipments.cost_prediction.BrandLowestTierFreeShippingPromoFetcher
import com.faire.shipments.cost_prediction.BrandShippingZoneFetcher
import com.faire.shipments.profile.ShipFromAddressResolver
import io.mockk.every
import io.mockk.mockk

internal object ProductPromoMessagesServiceFixture {
    fun buildService(
        settings: Settings,
        appliedBrandPromoCalculator: AppliedBrandPromoCalculator = mockk(relaxed = true),
        brandLowestTierFreeShippingPromoFetcher: BrandLowestTierFreeShippingPromoFetcher = mockk(relaxed = true),
        brandPromoCollectionFetcher: BrandPromoCollectionFetcher = mockk(relaxed = true),
        brandPromoCollectionService: BrandPromoCollectionService = mockk(relaxed = true),
        brandPromoDescriptions: BrandPromoDescriptions = noPromoDescriptions(),
        brandPromoDiscountMatcher: BrandPromoDiscountMatcher = mockk(relaxed = true),
        cartClient: CartClient = mockk(relaxed = true),
        exclusivityPromoLabelBuilder: ExclusivityPromoLabelBuilder = mockk(relaxed = true),
        faireFulfillmentEligibilityChecker: FaireFulfillmentEligibilityChecker = mockk(relaxed = true),
        faireFundedPromoService: FaireFundedPromoService = mockk(relaxed = true),
        faireSourceMinimumOrderAmountResolver: FaireSourceMinimumOrderAmountResolver = mockk(relaxed = true),
        freeShippingManager: FreeShippingManager = mockk(relaxed = true),
        freeShippingRules: List<FreeShippingRule> = listOf(),
        freeShippingService: FreeShippingService = mockk(relaxed = true),
        importShipmentInfoGenerator: ImportShipmentInfoGenerator = mockk(relaxed = true),
        insiderBrandLabelBuilder: CoreInsiderBrandLabelBuilder = noInsiderBanner(),
        moneyChanger: MoneyChanger = mockk(relaxed = true),
        moneyFormatter: MoneyFormatter = mockk(relaxed = true),
        nextOrActivePromotionalEventFetcher: NextOrActivePromotionalEventFetcher = mockk(relaxed = true),
        requestInformationProvider: ActionScopedOptional<RequestInformation> = webRequestInformation(),
        retailerRestrictionDisclaimerGenerator: RetailerRestrictionDisclaimerGenerator = mockk(relaxed = true),
        sessionDataProvider: SessionDataProvider = noSessionData(),
        shipFromAddressResolver: ShipFromAddressResolver = mockk(relaxed = true),
        shippingAddressResolver: ShippingAddressResolver = mockk(relaxed = true),
        shippingRateCardFetcher: BrandShippingZoneFetcher = noGuaranteedFreeShippingZone(),
        stringTranslator: StringTranslator = mockk(relaxed = true),
        transactor: Transactor = passThroughTransactor(),
        urlFactoryBuilderProvider: UrlFactory.Builder.Provider = mockk(relaxed = true),
        userSessionCurrencyProvider: UserSessionCurrencyProvider = mockk(relaxed = true),
        volumeBasedDiscountService: CoreVolumeBasedDiscountService = mockk(relaxed = true),
        wireCache: WireCache = mockk(relaxed = true),
        universalTermsPromoMessageResolver: UniversalTermsPromoMessageResolver =
            universalTermsPromoMessageResolver(isEligible = false),
        pdpBrandPromoDescriptionFormatter: PdpBrandPromoDescriptionFormatter =
            passthroughFormatter(),
    ): RealProductPromoMessagesService = RealProductPromoMessagesService(
        brandPromoCollectionFetcher = brandPromoCollectionFetcher,
        brandPromoDiscountMatcher = brandPromoDiscountMatcher,
        cartClient = cartClient,
        wireCache = wireCache,
        stringTranslator = stringTranslator,
        sessionDataProvider = sessionDataProvider,
        userSessionCurrencyProvider = userSessionCurrencyProvider,
        appliedBrandPromoCalculator = appliedBrandPromoCalculator,
        nextOrActivePromotionalEventFetcher = nextOrActivePromotionalEventFetcher,
        brandPromoCollectionService = brandPromoCollectionService,
        settings = settings,
        faireFundedPromoService = faireFundedPromoService,
        importShipmentInfoGenerator = importShipmentInfoGenerator,
        exclusivityPromoLabelBuilder = exclusivityPromoLabelBuilder,
        requestInformationProvider = requestInformationProvider,
        retailerRestrictionDisclaimerGenerator = retailerRestrictionDisclaimerGenerator,
        brandPromoDescriptions = brandPromoDescriptions,
        brandFundedPromoStringCalculator = mockk(relaxed = true),
        freeShippingRules = freeShippingRules,
        freeShippingManager = freeShippingManager,
        insiderBrandLabelBuilder = insiderBrandLabelBuilder,
        shippingRateCardFetcher = shippingRateCardFetcher,
        shippingAddressResolver = shippingAddressResolver,
        brandLowestTierFreeShippingPromoFetcher = brandLowestTierFreeShippingPromoFetcher,
        moneyChanger = moneyChanger,
        moneyFormatter = moneyFormatter,
        volumeBasedDiscountService = volumeBasedDiscountService,
        faireFulfillmentEligibilityChecker = faireFulfillmentEligibilityChecker,
        faireSourceMinimumOrderAmountResolver = faireSourceMinimumOrderAmountResolver,
        urlFactoryBuilderProvider = urlFactoryBuilderProvider,
        transactor = transactor,
        shipFromAddressResolver = shipFromAddressResolver,
        freeShippingService = freeShippingService,
        universalTermsPromoMessageResolver = universalTermsPromoMessageResolver,
        pdpBrandPromoDescriptionFormatter = pdpBrandPromoDescriptionFormatter,
    )

    fun passthroughFormatter(): PdpBrandPromoDescriptionFormatter = mockk {
        every { format(any(), any()) } answers { secondArg() }
    }

    fun universalTermsPromoMessageResolver(
        isEligible: Boolean,
        stringTranslator: StringTranslator = mockk(relaxed = true),
    ): UniversalTermsPromoMessageResolver {
        val discoveryTermsCalculator = mockk<DiscoveryTermsCalculator>()
        every { discoveryTermsCalculator.isUniversalTermsFirstOrderEligible(any(), any()) } returns isEligible
        return UniversalTermsPromoMessageResolver(discoveryTermsCalculator, stringTranslator)
    }

    fun buildSectionService(
        actionScopedRequestInformation: ActionScopedOptional<RequestInformation> = webRequestInformation(),
        faireDirectBenefitsFetcher: FaireDirectBenefitsFetcher = mockk(relaxed = true),
        freeShippingService: FreeShippingService = mockk(relaxed = true),
        insiderBenefitService: CoreInsiderBenefitService = mockk(relaxed = true),
        insiderBrandLabelBuilder: CoreInsiderBrandLabelBuilder = mockk(relaxed = true),
        productPromoMessagesService: ProductPromoMessagesService = mockk(relaxed = true),
    ): RealPdpShippingAndReturnPoliciesSectionService = RealPdpShippingAndReturnPoliciesSectionService(
        productPromoMessagesService = productPromoMessagesService,
        actionScopedRequestInformation = actionScopedRequestInformation,
        insiderBenefitService = insiderBenefitService,
        insiderBrandLabelBuilder = insiderBrandLabelBuilder,
        faireDirectBenefitsFetcher = faireDirectBenefitsFetcher,
        freeShippingService = freeShippingService,
    )

    fun requestInformationProvider(isMobileApp: Boolean): ActionScopedOptional<RequestInformation> {
        val requestInformation = mockk<RequestInformation>()
        every { requestInformation.isMobileApp } returns isMobileApp
        val provider = mockk<ActionScopedOptional<RequestInformation>>()
        every { provider.getIfInScope() } returns requestInformation
        return provider
    }

    private fun webRequestInformation(): ActionScopedOptional<RequestInformation> =
        requestInformationProvider(isMobileApp = false)

    private fun noInsiderBanner(): CoreInsiderBrandLabelBuilder {
        val insiderBrandLabelBuilder = mockk<CoreInsiderBrandLabelBuilder>(relaxed = true)
        every {
            insiderBrandLabelBuilder.buildPdpInsiderBanner(any(), any(), any(), any(), any(), any(), any())
        } returns null
        return insiderBrandLabelBuilder
    }

    private fun noSessionData(): SessionDataProvider {
        val sessionDataProvider = mockk<SessionDataProvider>(relaxed = true)
        every { sessionDataProvider.get() } returns null
        return sessionDataProvider
    }

    private fun noGuaranteedFreeShippingZone(): BrandShippingZoneFetcher {
        val shippingRateCardFetcher = mockk<BrandShippingZoneFetcher>(relaxed = true)
        every {
            shippingRateCardFetcher.getGuaranteedFreeShippingZoneMinAmount(
                brandToken = any(),
                shippingAddress = any(),
            )
        } returns null
        return shippingRateCardFetcher
    }

    private fun noPromoDescriptions(): BrandPromoDescriptions {
        val brandPromoDescriptions = mockk<BrandPromoDescriptions>(relaxed = true)
        every {
            brandPromoDescriptions.getDescriptionWithAppliedPromo(
                retailer = any(),
                brandPromoDetails = any(),
                faireFundedPromo = any(),
                hasInsiderFreeShipping = any(),
                showFreeShippingOrderMinimum = any(),
            )
        } returns null
        return brandPromoDescriptions
    }

    private fun passThroughTransactor(): Transactor {
        val transactor = mockk<Transactor>()
        every { transactor.callReplicaReadOnly(any<KReadOnlySessionCall<Any?>>()) } answers {
            firstArg<KReadOnlySessionCall<Any?>>().invoke(mockk(relaxed = true))
        }
        return transactor
    }
}
