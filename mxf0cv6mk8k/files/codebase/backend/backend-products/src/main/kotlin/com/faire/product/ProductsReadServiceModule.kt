package com.faire.product

import com.faire.core.misk.inject.KAbstractModule

object ProductsReadServiceModule : KAbstractModule() {
    override fun configure() {
        install(LeanProductTileFetcherModule)
        bind<ProductsReadService>().to<RealProductsReadService>()
    }
}
