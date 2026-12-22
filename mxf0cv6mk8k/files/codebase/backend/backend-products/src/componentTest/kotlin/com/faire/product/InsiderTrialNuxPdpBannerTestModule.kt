package com.faire.product

import com.faire.BaseUrlProvider
import com.faire.DefaultBaseUrlProvider
import com.faire.brand.promos.BrandPromoCollectionFetcher
import com.faire.brand.promos.FaireFundedPromoService
import com.faire.brand.promos.NoOpBrandPromoCollectionFetcher
import com.faire.brand.promos.NoOpFaireFundedPromoService
import com.faire.common.UrlFactory
import com.faire.core.localization.ActionScopedLocaleKeyModule
import com.faire.core.localization.TestActionScopedCurrencyLocaleKeyModule
import com.faire.core.localization.TestStringTranslatorModule
import com.faire.core.misk.inject.KAbstractModule
import com.faire.localization.LocaleKey
import com.faire.localization.MoneyFormatter
import com.faire.money.ConversionRateRetriever
import com.faire.money.FakeConversionRateRetriever
import com.faire.retailers.insider.CoreInsiderBenefitService
import com.faire.retailers.insider.CoreInsiderEligibilityService
import com.faire.retailers.insider.CoreInsiderMembershipStateService
import com.faire.retailers.insider.CoreInsiderQuarterlyRefreshTimeService
import com.faire.retailers.insider.FakeCoreInsiderBenefitService
import com.faire.retailers.insider.FakeCoreInsiderEligibilityService
import com.faire.retailers.insider.FakeCoreInsiderQuarterlyRefreshTimeService
import com.faire.retailers.insider.RealCoreInsiderMembershipStateService
import com.faire.settings.audience.AudienceProfileLookupCache
import com.faire.settings.audience.NoOpAudienceProfileLookupCache
import com.faire.shipments.FreeShippingInputsLoader
import com.faire.shipments.NoOpShippingAddressResolver
import com.faire.shipments.RealFreeShippingInputsLoader
import com.faire.shipments.ShippingAddressResolver
import com.faire.shipments.cost_prediction.StubBackendShippingZoneFetcherModule
import com.faire.test.BackendDbInfraTestModule
import com.google.inject.util.Modules

internal object InsiderTrialNuxPdpBannerTestModule : KAbstractModule() {
    override fun configure() {
        install(Modules.override(BackendDbInfraTestModule).with(TestStringTranslatorModule))
        install(ActionScopedLocaleKeyModule(LocaleKey.ENGLISH))
        install(TestActionScopedCurrencyLocaleKeyModule())
        install(StubBackendShippingZoneFetcherModule)
        bind<ConversionRateRetriever>().to<FakeConversionRateRetriever>()
        bind<CoreInsiderBenefitService>().to<FakeCoreInsiderBenefitService>()
        bind<CoreInsiderEligibilityService>().to<FakeCoreInsiderEligibilityService>()
        bind<CoreInsiderMembershipStateService>().to<RealCoreInsiderMembershipStateService>()
        bind<CoreInsiderQuarterlyRefreshTimeService>().to<FakeCoreInsiderQuarterlyRefreshTimeService>()
        bind<ProductPromoMessagesService>().to<NoOpProductPromoMessagesService>()
        bind<FreeShippingInputsLoader>().to<RealFreeShippingInputsLoader>()
        bind<ShippingAddressResolver>().to<NoOpShippingAddressResolver>()
        bind<FaireFundedPromoService>().to<NoOpFaireFundedPromoService>()
        bind<BrandPromoCollectionFetcher>().to<NoOpBrandPromoCollectionFetcher>()
        bind<MoneyFormatter>().asEagerSingleton()
        bind<AudienceProfileLookupCache>().to<NoOpAudienceProfileLookupCache>()
        bind<DefaultBaseUrlProvider>().asEagerSingleton()
        bind<BaseUrlProvider>().asEagerSingleton()
        bind<UrlFactory.Builder.Provider>().asEagerSingleton()
    }
}
