package com.faire.carts

import com.faire.carts.CartsAppModule.Companion.CARTS_APP_NAME
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.FaireMiskApplication
import com.faire.misk.createAppModule

internal fun main(args: Array<String>) {
    FaireMiskApplication(
        ProductArea.CART,
        createAppModule(
            ::CartsAppModule,
            CARTS_APP_NAME,
        ),
    ).run(args)
}
