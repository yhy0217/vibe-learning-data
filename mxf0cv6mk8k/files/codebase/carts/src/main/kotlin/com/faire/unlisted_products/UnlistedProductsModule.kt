package com.faire.unlisted_products

import com.faire.core.misk.inject.KAbstractModule

object UnlistedProductsModule : KAbstractModule() {
    override fun configure() {
        install(UnlistedProductsActionsModule)
        bind<UnlistedProductsService>().to<RealUnlistedProductsService>()
        install(CatalogsServiceClientModule)
    }
}
