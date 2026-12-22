package com.faire.layout

import com.faire.core.misk.inject.KAbstractModule
import com.faire.pdp.margin_flag.GoodMarginFlagModule
import com.faire.product_promo_messages.PdpShippingAndReturnPoliciesSectionService
import com.faire.product_promo_messages.ProductPromoMessagesService
import com.faire.product_promo_messages.RealPdpShippingAndReturnPoliciesSectionService
import com.faire.product_promo_messages.RealProductPromoMessagesService

internal object LayoutProductPromoMessagesModule : KAbstractModule() {
    override fun configure() {
        install(GoodMarginFlagModule)
        bind<PdpShippingAndReturnPoliciesSectionService>().to<RealPdpShippingAndReturnPoliciesSectionService>()
        bind<ProductPromoMessagesService>().to<RealProductPromoMessagesService>()
    }
}
