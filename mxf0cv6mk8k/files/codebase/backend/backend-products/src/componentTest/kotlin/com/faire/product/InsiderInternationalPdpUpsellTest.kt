package com.faire.product

import com.faire.BaseUrlProvider
import com.faire.DefaultBaseUrlProvider
import com.faire.address.Country
import com.faire.brand.BrandDbSeeder
import com.faire.brand.BrandMinimums
import com.faire.brand.DbBrand
import com.faire.brand.FakeBrandMinimums
import com.faire.brand.ImportShipmentInfoGenerator
import com.faire.brand.RealImportShipmentInfoGenerator
import com.faire.brand.promos.BrandPromoCollectionFetcher
import com.faire.brand.promos.BrandPromoCollectionService
import com.faire.brand.promos.BrandPromoDiscountMatcher
import com.faire.brand.promos.FaireFundedPromoService
import com.faire.brand.promos.FakeBrandPromoCollectionService
import com.faire.brand.promos.FakeBrandPromoDiscountMatcherRetailerLoader
import com.faire.brand.promos.NextOrActivePromotionalEventFetcher
import com.faire.brand.promos.NoOpBrandPromoCollectionFetcher
import com.faire.brand.promos.NoOpFaireFundedPromoService
import com.faire.brand.promos.NoopNextOrActivePromotionalEventFetcher
import com.faire.brand.promos.NoopPromotionalEventFilterCriteriaProvider
import com.faire.brand.promos.PromotionalEventFilterCriteriaProvider
import com.faire.brand.promos.RealBrandPromoDiscountMatcher
import com.faire.brand.promos.TestDiscountMatchingCapsCalculatorModule
import com.faire.carts.CartClient
import com.faire.carts.FakeCartClient
import com.faire.catalogs.client.FakeCatalogsRPCServiceClientDependenciesModule
import com.faire.catalogs.client.FakeCatalogsServiceClientModule
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.UrlFactory
import com.faire.core.cache.DatabaseBackedTestWireCache
import com.faire.core.cache.WireCache
import com.faire.core.localization.ActionScopedLocaleKeyModule
import com.faire.core.localization.TestActionScopedCurrencyLocaleKeyModule
import com.faire.core.localization.TestStringTranslatorModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.FakeRetailerSessionData
import com.faire.core.session.FakeUserSessionCurrencyProvider
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.session.TestSessionDataProvider
import com.faire.core.session.UserSessionCurrencyProvider
import com.faire.core.time.TestClock
import com.faire.direct.FakeFaireDirectBenefitsModule
import com.faire.exclusivity_agreement.ExclusivityAgreementUtils
import com.faire.exclusivity_agreement.ExclusivityInfoService
import com.faire.exclusivity_agreement.FakeExclusivityInfoService
import com.faire.exclusivity_agreement.RealExclusivityAgreementUtils
import com.faire.exclusivity_promo.BackendExclusivityPromoModule
import com.faire.idv.DbRetailerVerification
import com.faire.insider.membership.FakeInsiderEligibilityService
import com.faire.insider.membership.InsiderEligibilityService
import com.faire.localization.LocaleKey
import com.faire.localization.MoneyFormatter
import com.faire.localization.StringTranslator
import com.faire.memberships.DbMembership
import com.faire.memberships.MembershipDbSeeder
import com.faire.money.ConversionRateRetriever
import com.faire.money.FakeConversionRateRetriever
import com.faire.money.MoneyModule
import com.faire.orders.FakeRetailerOrderedBrandsCacheDataLoader
import com.faire.orders.RetailerOrderedBrandsCache
import com.faire.orders.RetailerOrderedBrandsCacheModule
import com.faire.orders.currency_conversion.BrandOrderMoneyChanger
import com.faire.orders.currency_conversion.NoOpBrandOrderCurrencyConversionRateDataLoader
import com.faire.pdp.ProductPageSetting.PDP_INFO_HIERARCHY_REDESIGN_ATF_260810
import com.faire.pdp.StubBackendProductPageModule
import com.faire.persistence.Transactor
import com.faire.promotional_events.PromotionalDiscountMatchingCapsProvider
import com.faire.proto.common.PromotionalEventType
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_FREE_DUTIES
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_FREE_SHIPPING
import com.faire.proto.data.Brand
import com.faire.proto.data.FulfilledByFaireStatusType
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.Membership
import com.faire.proto.data.ProductPromoMessagesResponse
import com.faire.proto.data.Retailer
import com.faire.proto.settings.PromotionalDiscountMatchingCap
import com.faire.relationship_statistics.CoreVolumeBasedDiscountService
import com.faire.relationship_statistics.FakeCoreVolumeBasedDiscountServiceDataLoader
import com.faire.relationship_statistics.RealCoreVolumeBasedDiscountService
import com.faire.retailers.DbRetailer
import com.faire.retailers.DbRetailerMarketingSetting
import com.faire.retailers.DbRetailerStore
import com.faire.retailers.free_duties.FreeDutiesValidator
import com.faire.retailers.free_duties.RealFreeDutiesValidator
import com.faire.retailers.free_shipping.FreeShippingCheckerDataLoaderModule
import com.faire.retailers.free_shipping.FreeShippingRule
import com.faire.retailers.insider.CoreInsiderBenefitService
import com.faire.retailers.insider.CoreInsiderEligibilityService
import com.faire.retailers.insider.CoreInsiderMembershipStateService
import com.faire.retailers.insider.CoreInsiderNuxService
import com.faire.retailers.insider.CoreInsiderQuarterlyRefreshTimeService
import com.faire.retailers.insider.FakeCoreInsiderBenefitService
import com.faire.retailers.insider.FakeCoreInsiderEligibilityService
import com.faire.retailers.insider.FakeCoreInsiderQuarterlyRefreshTimeService
import com.faire.retailers.insider.InsiderCoreContentModule
import com.faire.retailers.insider.InsiderCoreSetting
import com.faire.retailers.insider.RealCoreInsiderMembershipStateService
import com.faire.retailers.terms.DbRetailerTerms
import com.faire.search.ranking.features.FakeOfflineFeatureStore
import com.faire.search.ranking.features.OfflineFeatureStore
import com.faire.settings.ExclusivitySetting
import com.faire.settings.FakeAudienceProfileLookupModule
import com.faire.settings.InternationalSetting
import com.faire.settings.SettingsMutator
import com.faire.settings.audience.AudienceProfileLookupCache
import com.faire.settings.audience.NoOpAudienceProfileLookupCache
import com.faire.shipments.FreeShippingInputsLoader
import com.faire.shipments.FreeShippingService
import com.faire.shipments.NoOpShippingAddressResolver
import com.faire.shipments.RealFreeShippingInputsLoader
import com.faire.shipments.ShippingAddressResolver
import com.faire.shipments.cost_prediction.StubBackendShippingZoneFetcherModule
import com.faire.shipments.ddp.DdpBrandEligibilityChecker
import com.faire.shipments.ddp.NoOpDdpBrandEligibilityChecker
import com.faire.shipments.profile.RealShipFromAddressResolver
import com.faire.shipments.profile.ShipFromAddressResolver
import com.faire.taxes.BackendProductCertificationMapFetcher
import com.faire.taxes.BackendTaxInformationGenerator
import com.faire.taxes.ProductCertificationMapFetcher
import com.faire.test.BackendComponentTestRule
import com.faire.test.BackendDbInfraTestModule
import com.faire.test.FaireTestRule
import com.faire.users.DbAccountUser
import com.faire.users.DbUser
import com.faire.users.RetailerDbSeeder
import com.faire.users.RetailerSeed
import com.faire.users.retailerToken
import com.google.inject.TypeLiteral
import com.google.inject.util.Modules
import io.mockk.mockk
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.INSIDER)
internal class InsiderInternationalPdpUpsellTest {
    @get:Rule
    val rule: FaireTestRule = BackendComponentTestRule.Builder()
        .addModules(
            MoneyModule,
            FakeFaireDirectBenefitsModule,
            InsiderCoreContentModule,
            object : KAbstractModule() {
                override fun configure() {
                    install(Modules.override(BackendDbInfraTestModule).with(TestStringTranslatorModule))
                    install(ActionScopedLocaleKeyModule(LocaleKey.ENGLISH))
                    install(TestActionScopedCurrencyLocaleKeyModule())
                    install(StubBackendShippingZoneFetcherModule)
                    install(FreeShippingCheckerDataLoaderModule)
                    install(BackendExclusivityPromoModule)
                    install(StubBackendProductPageModule)
                    install(FakeCatalogsServiceClientModule)
                    install(FakeCatalogsRPCServiceClientDependenciesModule)
                    bind<ConversionRateRetriever>().to<FakeConversionRateRetriever>()
                    bind<CoreInsiderBenefitService>().to<FakeCoreInsiderBenefitService>()
                    bind<CoreInsiderEligibilityService>().to<FakeCoreInsiderEligibilityService>()
                    bind<CoreInsiderMembershipStateService>().to<RealCoreInsiderMembershipStateService>()
                    bind<CoreInsiderQuarterlyRefreshTimeService>().to<FakeCoreInsiderQuarterlyRefreshTimeService>()
                    bind<FreeShippingInputsLoader>().to<RealFreeShippingInputsLoader>()
                    bind<ShippingAddressResolver>().to<NoOpShippingAddressResolver>()
                    bind<FaireFundedPromoService>().to<NoOpFaireFundedPromoService>()
                    bind<BrandPromoCollectionFetcher>().to<NoOpBrandPromoCollectionFetcher>()
                    bind<BrandMinimums>().to<FakeBrandMinimums>()
                    bind<WireCache>().to<DatabaseBackedTestWireCache>()
                    bind<UserSessionCurrencyProvider>().toInstance(FakeUserSessionCurrencyProvider())
                    bind<ExclusivityInfoService>().to<FakeExclusivityInfoService>()
                    bind<OfflineFeatureStore>().to<FakeOfflineFeatureStore>()
                    bind<ExclusivityAgreementUtils>().to<RealExclusivityAgreementUtils>()
                    bind<MoneyFormatter>().asEagerSingleton()
                    bind<AudienceProfileLookupCache>().to<NoOpAudienceProfileLookupCache>()
                    bind<DefaultBaseUrlProvider>().asEagerSingleton()
                    bind<BaseUrlProvider>().asEagerSingleton()
                    bind<UrlFactory.Builder.Provider>().asEagerSingleton()
                    bind<CartClient>().to<FakeCartClient>()
                    bind<BrandPromoCollectionService>().to<FakeBrandPromoCollectionService>()
                    bind<NextOrActivePromotionalEventFetcher>().toInstance(NoopNextOrActivePromotionalEventFetcher)
                    bind<BrandPromoDiscountMatcher>().to<RealBrandPromoDiscountMatcher>()
                    bind<BrandPromoDiscountMatcher.RetailerLoader>().to<FakeBrandPromoDiscountMatcherRetailerLoader>()
                    install(TestDiscountMatchingCapsCalculatorModule)
                    install(FakeAudienceProfileLookupModule)
                    bind<PromotionalDiscountMatchingCapsProvider.DataLoader>().toInstance(
                        object : PromotionalDiscountMatchingCapsProvider.DataLoader {
                            override fun loadPromotionalDiscountMatchingCapsByPromotionalEventType(
                                promotionalEventType: PromotionalEventType,
                            ): List<PromotionalDiscountMatchingCap> = listOf()
                        },
                    )
                    bind<AppliedBrandPromoCalculator>().toInstance(mockk(relaxed = true))
                    bind<CoreVolumeBasedDiscountService>().to<RealCoreVolumeBasedDiscountService>()
                    bind<CoreVolumeBasedDiscountService.DataLoader>().toInstance(FakeCoreVolumeBasedDiscountServiceDataLoader)
                    install(RetailerOrderedBrandsCacheModule)
                    bind<RetailerOrderedBrandsCache.DataLoader>().to<FakeRetailerOrderedBrandsCacheDataLoader>()
                    bind<PromotionalEventFilterCriteriaProvider>().to<NoopPromotionalEventFilterCriteriaProvider>()
                    bind<BrandOrderMoneyChanger.CurrencyConversionRateDataLoader>()
                        .toInstance(NoOpBrandOrderCurrencyConversionRateDataLoader)
                    bind<ImportShipmentInfoGenerator>().to<RealImportShipmentInfoGenerator>()
                    bind<FreeDutiesValidator>().to<RealFreeDutiesValidator>()
                    bind<InsiderEligibilityService>().to<FakeInsiderEligibilityService>()
                    bind<ShipFromAddressResolver>().to<RealShipFromAddressResolver>()
                    bind<DdpBrandEligibilityChecker>().to<NoOpDdpBrandEligibilityChecker>()
                    bind<ProductCertificationMapFetcher>().to<BackendProductCertificationMapFetcher>()
                    bind<BackendTaxInformationGenerator>().toInstance(mockk(relaxed = true))
                    bind<BackendProductReplicationEventConsumer>().toInstance(mockk(relaxed = true))
                    bind<BackendProductOptionReplicationEventConsumer>().toInstance(mockk(relaxed = true))
                    bind(object : TypeLiteral<List<FreeShippingRule>>() {}).toInstance(listOf())
                }
            },
        )
        .withEntities(
            DbAccountUser::class,
            DbBackendProduct::class,
            DbBrand::class,
            DbMembership::class,
            DbRetailer::class,
            DbRetailerMarketingSetting::class,
            DbRetailerStore::class,
            DbRetailerTerms::class,
            DbRetailerVerification::class,
            DbUser::class,
        )
        .withClassUnderTest(RealProductPromoMessagesResponseGenerator::class)
        .withAdditionalDependencies(
            CoreInsiderNuxService::class,
            RealImportShipmentInfoGenerator::class,
            FreeShippingService.DataLoader::class,
            MembershipDbSeeder::class,
            RetailerDbSeeder::class,
        )
        .build()

    @Inject private lateinit var clock: TestClock
    @Inject private lateinit var settingsMutator: SettingsMutator
    @Inject private lateinit var sessionDataProvider: TestSessionDataProvider
    @Inject private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider
    @Inject private lateinit var coreInsiderBenefitService: FakeCoreInsiderBenefitService
    @Inject private lateinit var coreInsiderEligibilityService: FakeCoreInsiderEligibilityService
    @Inject private lateinit var membershipDbSeeder: MembershipDbSeeder
    @Inject private lateinit var retailerDbSeeder: RetailerDbSeeder
    @Inject private lateinit var stringTranslator: StringTranslator
    @Inject private lateinit var brandDbSeeder: BrandDbSeeder
    @Inject private lateinit var transactor: Transactor
    @Inject private lateinit var exclusivityInfoService: FakeExclusivityInfoService
    @Inject private lateinit var responseGenerator: RealProductPromoMessagesResponseGenerator

    private lateinit var usBrandToken: Token<BRAND>
    private lateinit var usBrand2Token: Token<BRAND>
    private lateinit var localBrandToken: Token<BRAND>
    private val usProductToken = Token.generate<PRODUCT>()
    private val usProduct2Token = Token.generate<PRODUCT>()
    private val localProductToken = Token.generate<PRODUCT>()

    private lateinit var usBrand: Brand
    private lateinit var usBrand2: Brand
    private lateinit var localBrand: Brand

    @Before
    fun setUp() {
        settingsMutator.writeSingleValue(PDP_INFO_HIERARCHY_REDESIGN_ATF_260810, false)
        settingsMutator.writeSingleValue(InsiderCoreSetting.INSIDER_PALETTE_SWAP_XP_261202, false)

        usBrandToken = brandDbSeeder.seed(name = "US Brand", basedIn = Country.USA, shipsFrom = Country.USA)
        usBrand2Token = brandDbSeeder.seed(name = "US Brand 2", basedIn = Country.USA, shipsFrom = Country.USA)
        localBrandToken = brandDbSeeder.seed(name = "Local Brand", basedIn = Country.GBR, shipsFrom = Country.GBR)

        usBrand = Brand(
            token = usBrandToken.id,
            name = "US Brand",
            basedIn = Country.USA.iso3166alpha3.name,
            shipsFrom = Country.USA.iso3166alpha3.name,
            fulfilledByFaireStatus = FulfilledByFaireStatusType.NOT_ENROLLED,
        )
        usBrand2 = Brand(
            token = usBrand2Token.id,
            name = "US Brand 2",
            basedIn = Country.USA.iso3166alpha3.name,
            shipsFrom = Country.USA.iso3166alpha3.name,
            fulfilledByFaireStatus = FulfilledByFaireStatusType.NOT_ENROLLED,
        )
        localBrand = Brand(
            token = localBrandToken.id,
            name = "Local Brand",
            basedIn = Country.GBR.iso3166alpha3.name,
            shipsFrom = Country.GBR.iso3166alpha3.name,
            fulfilledByFaireStatus = FulfilledByFaireStatusType.NOT_ENROLLED,
        )

        transactor.callPrimary { session ->
            ProductComponentTestFixture.create(session = session, brandToken = usBrandToken, token = usProductToken)
            ProductComponentTestFixture.create(session = session, brandToken = usBrand2Token, token = usProduct2Token)
            ProductComponentTestFixture.create(session = session, brandToken = localBrandToken, token = localProductToken)
        }
    }

    @Test
    fun `insider eligible retailer pdp page banner is position DEFAULT when exclusivity banner is shown`() {
        settingsMutator.writeSingleValue(InternationalSetting.INTERNATIONAL_BUYING_NUDGES_V2, true)
        settingsMutator.writeSingleValue(ExclusivitySetting.ENABLE_EXCLUSIVITY_AGREEMENTS_FOR_RETAILERS_230915, true)
        // Removes first order benefit so that only exclusivity effects the insider banner position
        val retailer = retailerDbSeeder.seed(
            RetailerSeed(country = Country.GBR, firstOrderAt = clock.currentDateTime()),
        ).copy(
            insiderMembershipState = Retailer.InsiderMembershipState.ELIGIBLE,
        )
        coreInsiderEligibilityService.setEligibleMembership(
            retailerToken = retailer.retailerToken(),
            membership = Membership(trialingPeriodDays = 90),
        )
        coreInsiderBenefitService.setBrandBenefits(
            localBrandToken,
            ApplicableMembershipBenefits(benefits = listOf(INSIDER_FREE_SHIPPING)),
        )

        // Enable exclusivity to check banner position is DEFAULT
        exclusivityInfoService.setAvailable(localBrandToken)
        val productPromoResponse = generatePromoMessages(retailer, localProductToken, localBrandToken, localBrand)
        assertInsiderPDPBanner(productPromoResponse.promoMessages, isInEligibleState = true, isFreeDutyEligible = false)

        // Disable exclusivity to ensure banner position goes to BOTTOM
        exclusivityInfoService.reset()
        val productPromoResponse1 = generatePromoMessages(retailer, localProductToken, localBrandToken, localBrand)
        assertInsiderPDPBanner(
            infoTexts = productPromoResponse1.promoMessages,
            bannerPosition = InformationMessage.Position.BOTTOM,
            isInEligibleState = true,
            isFreeDutyEligible = false,
        )
    }

    @Test
    fun `insider eligible retailer pdp banner happy path`() {
        settingsMutator.writeSingleValue(InternationalSetting.INTERNATIONAL_BUYING_NUDGES_V2, true)
        val retailer = retailerDbSeeder.seed(RetailerSeed(country = Country.GBR)).copy(
            insiderMembershipState = Retailer.InsiderMembershipState.ELIGIBLE,
        )
        coreInsiderEligibilityService.setEligibleMembership(
            retailerToken = retailer.retailerToken(),
            membership = Membership(trialingPeriodDays = 90),
        )
        coreInsiderBenefitService.setBrandBenefits(
            usBrandToken,
            ApplicableMembershipBenefits(benefits = listOf(INSIDER_FREE_SHIPPING, INSIDER_FREE_DUTIES)),
        )
        coreInsiderBenefitService.setBrandBenefits(
            localBrandToken,
            ApplicableMembershipBenefits(benefits = listOf(INSIDER_FREE_SHIPPING)),
        )

        // Cross border
        var productPromoResponse = generatePromoMessages(retailer, usProductToken, usBrandToken, usBrand)
        assertInsiderPDPBanner(productPromoResponse.promoMessages, isInEligibleState = true)

        // Local
        productPromoResponse = generatePromoMessages(retailer, localProductToken, localBrandToken, localBrand)
        assertInsiderPDPBanner(productPromoResponse.promoMessages, isInEligibleState = true, isFreeDutyEligible = false)

        // Place an order to check banner position
        val retailerAfterOrder = retailerDbSeeder.seed(
            RetailerSeed(country = Country.GBR, firstOrderAt = clock.currentDateTime()),
        ).copy(
            insiderMembershipState = Retailer.InsiderMembershipState.ELIGIBLE,
        )
        coreInsiderEligibilityService.setEligibleMembership(
            retailerToken = retailerAfterOrder.retailerToken(),
            membership = Membership(trialingPeriodDays = 90),
        )

        // Cross border
        productPromoResponse = generatePromoMessages(retailerAfterOrder, usProductToken, usBrandToken, usBrand)
        assertInsiderPDPBanner(
            productPromoResponse.promoMessages,
            isInEligibleState = true,
            bannerPosition = InformationMessage.Position.BOTTOM,
        )

        // Local
        productPromoResponse = generatePromoMessages(retailerAfterOrder, localProductToken, localBrandToken, localBrand)
        assertInsiderPDPBanner(
            productPromoResponse.promoMessages,
            isInEligibleState = true,
            isFreeDutyEligible = false,
            bannerPosition = InformationMessage.Position.BOTTOM,
        )
    }

    @Test
    fun `usa insider eligible retailer pdp banner only free shipping available`() {
        settingsMutator.writeSingleValue(InternationalSetting.INTERNATIONAL_BUYING_NUDGES_V2, true)
        val retailer = retailerDbSeeder.seed(RetailerSeed(country = Country.USA)).copy(
            insiderMembershipState = Retailer.InsiderMembershipState.ELIGIBLE,
        )
        coreInsiderEligibilityService.setEligibleMembership(
            retailerToken = retailer.retailerToken(),
            membership = Membership(trialingPeriodDays = 25),
        )
        coreInsiderBenefitService.setBrandBenefits(
            usBrandToken,
            ApplicableMembershipBenefits(benefits = listOf(INSIDER_FREE_SHIPPING)),
        )

        val productPromoResponse = generatePromoMessages(retailer, usProductToken, usBrandToken, usBrand)
        assertThat(productPromoResponse.promoMessages).anyMatch { it.type == InformationMessage.Type.INSIDER_UPSELL }
    }

    @Test
    fun `insider retailers with available memberships does not contain m4a pdp banner`() {
        settingsMutator.writeSingleValue(InternationalSetting.INTERNATIONAL_BUYING_NUDGES_V2, true)
        val retailer = retailerDbSeeder.seed(RetailerSeed(country = Country.GBR)).copy(
            insiderMembershipState = Retailer.InsiderMembershipState.ELIGIBLE,
        )
        coreInsiderEligibilityService.setEligibleMembership(
            retailerToken = retailer.retailerToken(),
            membership = Membership(trialingPeriodDays = 90),
        )
        coreInsiderBenefitService.setBrandBenefits(
            usBrandToken,
            ApplicableMembershipBenefits(benefits = listOf(INSIDER_FREE_SHIPPING, INSIDER_FREE_DUTIES)),
        )

        var productPromoResponse = generatePromoMessages(retailer, usProductToken, usBrandToken, usBrand)
        assertThat(productPromoResponse.promoMessages.firstOrNull { it.type == InformationMessage.Type.INSIDER_UPSELL }!!.text)
            .isNotEqualTo(stringTranslator.get("free_duties_promo.promotional_string_limited_time_offer"))

        val membershipToken = membershipDbSeeder.seed(
            retailerToken = retailer.retailerToken(),
            state = Membership.State.ACTIVE,
        )
        val enrolledRetailer = retailerDbSeeder.attachMembership(retailer.retailerToken(), membershipToken)

        // Already enrolled in Insider, so, no longer eligible for enrollment
        productPromoResponse = generatePromoMessages(enrolledRetailer, usProductToken, usBrandToken, usBrand)
        assertThat(productPromoResponse.promoMessages).noneMatch {
            it.type == InformationMessage.Type.INTERNATIONAL_SHIPPING_PROMO
        }
    }

    @Test
    fun `new UK insider sees profitability pdp insider label`() {
        settingsMutator.writeSingleValue(InsiderCoreSetting.INSIDER_NUX_XP_260508, false)
        val retailer = retailerDbSeeder.seed(RetailerSeed(country = Country.GBR))
        val membershipToken = membershipDbSeeder.seed(
            retailerToken = retailer.retailerToken(),
            state = Membership.State.ACTIVE,
        )
        val profitabilityInsiderRetailer = retailerDbSeeder.attachMembership(retailer.retailerToken(), membershipToken)

        coreInsiderBenefitService.setBrandBenefits(
            localBrandToken,
            ApplicableMembershipBenefits(benefits = listOf(INSIDER_FREE_SHIPPING)),
        )
        coreInsiderBenefitService.setBrandBenefits(
            usBrandToken,
            ApplicableMembershipBenefits(benefits = listOf(INSIDER_FREE_SHIPPING, INSIDER_FREE_DUTIES)),
        )

        val localResponse = generatePromoMessages(profitabilityInsiderRetailer, localProductToken, localBrandToken, localBrand)
        assertThat(localResponse.insiderLabel!!.text).isEqualTo("Free shipping with Insider")

        val usResponse = generatePromoMessages(profitabilityInsiderRetailer, usProductToken, usBrandToken, usBrand)
        assertThat(usResponse.insiderLabel!!.text).isEqualTo("Free shipping & duties with Insider")

        // Not selected brand for profitability benefits
        val nonSelectedResponse = generatePromoMessages(profitabilityInsiderRetailer, usProduct2Token, usBrand2Token, usBrand2)
        assertThat(nonSelectedResponse.insiderLabel).isNull()
        assertThat(nonSelectedResponse.promoMessages).noneMatch { it.type == InformationMessage.Type.INSIDER_UPSELL }
    }

    @Test
    fun `only active insider sees pdp insider label`() {
        settingsMutator.writeSingleValue(InsiderCoreSetting.INSIDER_NUX_XP_260508, false)

        val euTrialingBase = retailerDbSeeder.seed(RetailerSeed(country = Country.GBR))
        val euTrialingMembership = membershipDbSeeder.seed(
            retailerToken = euTrialingBase.retailerToken(),
            state = Membership.State.TRIALING,
        )
        val euTrialingRetailer = retailerDbSeeder.attachMembership(euTrialingBase.retailerToken(), euTrialingMembership)

        val euActiveBase = retailerDbSeeder.seed(RetailerSeed(country = Country.GBR))
        val euActiveMembership = membershipDbSeeder.seed(
            retailerToken = euActiveBase.retailerToken(),
            state = Membership.State.ACTIVE,
        )
        val euActiveRetailer = retailerDbSeeder.attachMembership(euActiveBase.retailerToken(), euActiveMembership)

        val usActiveBase = retailerDbSeeder.seed(RetailerSeed(country = Country.USA))
        val usActiveMembership = membershipDbSeeder.seed(
            retailerToken = usActiveBase.retailerToken(),
            state = Membership.State.ACTIVE,
        )
        val usActiveRetailer = retailerDbSeeder.attachMembership(usActiveBase.retailerToken(), usActiveMembership)

        coreInsiderBenefitService.setBrandBenefits(
            localBrandToken,
            ApplicableMembershipBenefits(benefits = listOf(INSIDER_FREE_SHIPPING)),
        )
        coreInsiderBenefitService.setBrandBenefits(
            usBrandToken,
            ApplicableMembershipBenefits(benefits = listOf(INSIDER_FREE_SHIPPING, INSIDER_FREE_DUTIES)),
        )

        assertThat(
            generatePromoMessages(euTrialingRetailer, localProductToken, localBrandToken, localBrand).insiderLabel!!.text,
        ).isEqualTo("Free shipping with Insider")
        assertThat(
            generatePromoMessages(euTrialingRetailer, usProductToken, usBrandToken, usBrand).insiderLabel!!.text,
        ).isEqualTo("Free shipping & duties with Insider")
        assertThat(
            generatePromoMessages(euActiveRetailer, localProductToken, localBrandToken, localBrand).insiderLabel!!.text,
        ).isEqualTo("Free shipping with Insider")
        assertThat(
            generatePromoMessages(euActiveRetailer, usProductToken, usBrandToken, usBrand).insiderLabel!!.text,
        ).isEqualTo("Free shipping & duties with Insider")

        // US active insider without brand benefits does not see pdp insider label
        coreInsiderBenefitService.setBrandBenefits(localBrandToken, ApplicableMembershipBenefits())
        coreInsiderBenefitService.setBrandBenefits(usBrandToken, ApplicableMembershipBenefits())
        assertNoPdpInsiderLabel(usActiveRetailer, localProductToken, localBrandToken, localBrand)
        assertNoPdpInsiderLabel(usActiveRetailer, usProductToken, usBrandToken, usBrand)
    }

    @Test
    fun `eligible insider does not see pdp label`() {
        val euEligibleRetailer = retailerDbSeeder.seed(RetailerSeed(country = Country.GBR))

        assertNoPdpInsiderLabel(euEligibleRetailer, localProductToken, localBrandToken, localBrand)
        assertNoPdpInsiderLabel(euEligibleRetailer, usProductToken, usBrandToken, usBrand)
    }

    @Test
    fun `us active insider does not see pdp label`() {
        val usActiveBase = retailerDbSeeder.seed(RetailerSeed(country = Country.USA))
        val usActiveMembership = membershipDbSeeder.seed(
            retailerToken = usActiveBase.retailerToken(),
            state = Membership.State.ACTIVE,
        )
        val usActiveRetailer = retailerDbSeeder.attachMembership(usActiveBase.retailerToken(), usActiveMembership)

        assertNoPdpInsiderLabel(usActiveRetailer, localProductToken, localBrandToken, localBrand)
        assertNoPdpInsiderLabel(usActiveRetailer, usProductToken, usBrandToken, usBrand)
    }

    private fun assertNoPdpInsiderLabel(
        retailer: Retailer,
        productToken: Token<PRODUCT>,
        brandToken: Token<BRAND>,
        brand: Brand,
    ) {
        val response = generatePromoMessages(retailer, productToken, brandToken, brand)
        assertThat(response.insiderLabel).isNull()
        assertThat(response.promoMessages).noneMatch { it.type == InformationMessage.Type.INSIDER_UPSELL }
    }

    private fun generatePromoMessages(
        retailer: Retailer,
        productToken: Token<PRODUCT>,
        brandToken: Token<BRAND>,
        brand: Brand,
    ): ProductPromoMessagesResponse {
        val retailerToken = retailer.retailerToken()
        sessionDataProvider.setRetailerUser(retailerToken)
        return actionScopedRequestInformationProvider.enteringActionScope {
            responseGenerator.generate(
                productToken = productToken,
                optionToken = null,
                sessionData = FakeRetailerSessionData(retailerToken = retailerToken),
                retailer = retailer,
                brandToken = brandToken,
                brand = brand,
            )
        }
    }
}

private fun assertInsiderPDPBanner(
    infoTexts: List<InformationMessage>,
    isInEligibleState: Boolean = false,
    isFreeDutyEligible: Boolean = true,
    bannerPosition: InformationMessage.Position = InformationMessage.Position.DEFAULT,
) {
    val infoMessage = infoTexts.firstOrNull { it.type == InformationMessage.Type.INSIDER_UPSELL }
    val textToCheck = if (isFreeDutyEligible) {
        "<b><span style=\"color:#36676A\">Free shipping and import duties</span></b> with an Insider membership. Free for 3 months."
    } else {
        "<b><span style=\"color:#36676A\">Free shipping</span></b> with an Insider membership. Free for 3 months."
    }

    with(infoMessage!!) {
        assertThat(style).isEqualTo(InformationMessage.Style.REGULAR)
        assertThat(text).isEqualTo(textToCheck)
        assertThat(compactText).isNull()
        assertThat(textColor).isEqualTo("333333")
        assertThat(backgroundColor).isEqualTo("F2F5F5")
        assertThat(iconUrl).isEqualTo(
            "https://cdn.faire.com/fastly" +
                "/f71aef145f83ff280fc4721e9891669db01be9c0f63634e442ac84b77a05f630.png",
        )
        assertThat(tooltipTitle).isNull()
        assertThat(tooltip).isNull()
        assertThat(type).isEqualTo(InformationMessage.Type.INSIDER_UPSELL)
        assertThat(helpLink).isEqualTo("https://www.faire.com/user/insider/info?modalContext=PDP")
        if (isInEligibleState) {
            assertThat(title).isNull()
            assertThat(titleColor).isNull()
        } else {
            assertThat(title).isEqualTo("Insider")
            assertThat(titleColor).isEqualTo("36676A")
        }

        assertThat(position).isEqualTo(bannerPosition)
        assertThat(helpLinkUri).isEqualTo("/user/insider/info/enrol")
    }
}
