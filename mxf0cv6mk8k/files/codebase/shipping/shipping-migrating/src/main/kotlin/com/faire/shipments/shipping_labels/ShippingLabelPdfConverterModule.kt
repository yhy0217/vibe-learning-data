package com.faire.shipments.shipping_labels

import com.faire.core.misk.inject.KAbstractModule

object ShippingLabelPdfConverterModule : KAbstractModule() {
    override fun configure() {
        bind<ShippingLabelPdfConverter>().to<RealShippingLabelPdfConverter>()
    }
}
