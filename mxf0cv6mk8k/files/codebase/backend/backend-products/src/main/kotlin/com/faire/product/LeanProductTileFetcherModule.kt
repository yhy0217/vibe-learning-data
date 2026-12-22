package com.faire.product

import com.faire.core.misk.inject.KAbstractModule

object LeanProductTileFetcherModule : KAbstractModule() {
    override fun configure() {
        bind<LeanProductTileFetcher>().to<RealLeanProductTileFetcher>()
    }
}
