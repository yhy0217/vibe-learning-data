package com.faire.catalogs.pricing_parity.mispricing.outreach
import com.faire.catalogs.pricing_parity.email.CatalogsBrazeEventSenderRegistryModule
import com.faire.catalogs.pricing_parity.mispricing.outreach.service.MispricingOutreachEligibilityQuery
import com.faire.catalogs.pricing_parity.mispricing.outreach.service.RealMispricingOutreachEligibilityQuery
import com.faire.catalogs.pricing_parity.mispricing.outreach.service.RealUnderpricedMispricingOutreachEligibilityQuery
import com.faire.catalogs.pricing_parity.mispricing.outreach.service.UnderpricedMispricingOutreachEligibilityQuery
import com.faire.core.misk.inject.KAbstractModule

/**
 * Binds mispricing outreach collaborators. [com.faire.vendor.braze.BrazeModule] must be installed by the service
 * (e.g. [com.faire.catalogs.CatalogsModule]) so [com.faire.vendor.braze.BrazeClient] is available.
 */
internal object MispricingOutreachProductsModule : KAbstractModule() {
    override fun configure() {
        install(CatalogsBrazeEventSenderRegistryModule)
        bind<MispricingOutreachEligibilityQuery>().to<RealMispricingOutreachEligibilityQuery>()
        bind<UnderpricedMispricingOutreachEligibilityQuery>().to<RealUnderpricedMispricingOutreachEligibilityQuery>()
    }
}
