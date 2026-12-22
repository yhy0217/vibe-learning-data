package com.faire.catalogs

import com.faire.core.logging.proto.ProductArea
import com.faire.misk.FaireMiskApplication
import com.faire.misk.createAppModule

fun main(args: Array<String>) {
    FaireMiskApplication(
        ProductArea.PRODUCTS,
        createAppModule(
            ::CatalogsModule,
            CatalogsModule.CATALOGS_APP_NAME,
        ),
    ).run(args)
}
