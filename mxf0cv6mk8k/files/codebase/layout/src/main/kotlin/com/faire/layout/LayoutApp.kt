package com.faire.layout

import com.faire.core.logging.proto.ProductArea
import com.faire.layout.migrating.LayoutServiceConstants.LAYOUT_APP_NAME
import com.faire.misk.FaireMiskApplication
import com.faire.misk.createAppModule

internal fun main(args: Array<String>) {
    FaireMiskApplication(
        ProductArea.LAYOUT_SERVICE,
        createAppModule(
            ::LayoutAppModule,
            LAYOUT_APP_NAME,
        ),
    ).run(args)
}
