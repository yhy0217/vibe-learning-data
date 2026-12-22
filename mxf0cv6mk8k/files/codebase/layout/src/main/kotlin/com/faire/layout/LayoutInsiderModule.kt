package com.faire.layout

import com.faire.core.misk.inject.KAbstractModule
import com.faire.retailers.free_shipping.ClientInsiderFreeShippingCheckerModule
import com.faire.retailers.insider.CoreInsiderBenefitService.InsiderBenefitServiceRetailer
import com.faire.retailers.insider.CoreInsiderEligibilityService
import com.faire.retailers.insider.InsiderCoreContentModule
import com.faire.retailers.insider.InsiderCoreModule
import com.faire.retailers.insider.RealCoreInsiderEligibilityService
import com.faire.retailers.insider.free_shipping.InsiderFreeShippingDataService
import com.faire.retailers.insider.free_shipping.InsiderFreeShippingRoleService
import com.faire.retailers.insider.free_shipping.NoopInsiderFreeShippingDataService
import com.faire.retailers.insider.free_shipping.NoopInsiderFreeShippingRoleDataLoader
import com.faire.retailers.insider.free_shipping.RealInsiderFreeShippingRoleService
import com.google.inject.TypeLiteral
import misk.scope.ActionScopedProviderModule
import java.util.Optional

internal class LayoutInsiderModule(
    private val config: LayoutAppConfig,
) : KAbstractModule() {
    override fun configure() {
        bind<CoreInsiderEligibilityService>().to<RealCoreInsiderEligibilityService>()
        bind<InsiderFreeShippingDataService>().to<NoopInsiderFreeShippingDataService>()
        bind<InsiderFreeShippingRoleService>().to<RealInsiderFreeShippingRoleService>()
        bind<InsiderFreeShippingRoleService.DataLoader>().to<NoopInsiderFreeShippingRoleDataLoader>()

        install(InsiderCoreModule)
        install(InsiderCoreContentModule)

        install(ClientInsiderFreeShippingCheckerModule(config.faire_api))

        install(
            object : ActionScopedProviderModule() {
                override fun configureProviders() {
                    bindProvider(
                        type = object : TypeLiteral<Optional<InsiderBenefitServiceRetailer>>() {},
                        providerType = ActionScopedLayoutInsiderFreeShippingRetailerProvider::class,
                    )
                }
            },
        )
    }
}
