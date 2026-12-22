package com.faire.product

import com.faire.core.misk.inject.KAbstractModule
import com.faire.pdp.margin_flag.GoodMarginFlagModule
import com.faire.pricing_parity.CorePricingParityModule

object BackendProductPromoMessagesModule : KAbstractModule() {
    override fun configure() {
        bind<PdpShippingAndReturnPoliciesSectionService>().to<RealPdpShippingAndReturnPoliciesSectionService>()
        bind<ProductPromoMessagesResponseGenerator>().to<RealProductPromoMessagesResponseGenerator>()
        bind<ProductPromoMessagesService>().to<RealProductPromoMessagesService>()
        install(CorePricingParityModule)
        install(GoodMarginFlagModule)
    }
}
