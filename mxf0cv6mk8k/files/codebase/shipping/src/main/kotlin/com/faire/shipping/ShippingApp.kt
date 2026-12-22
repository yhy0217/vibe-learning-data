package com.faire.shipping

import com.faire.core.logging.proto.ProductArea
import com.faire.misk.FaireMiskApplication
import com.faire.misk.createAppModule
import com.faire.shipping.ShippingModule.Companion.SHIPPING_APP_NAME

fun main(args: Array<String>) {
    FaireMiskApplication(
        ProductArea.SHIPPING,
        createAppModule(
            ::ShippingModule,
            SHIPPING_APP_NAME,
        ),
    ).run(args)
}
