package com.faire.layout.stores_like_yours

import com.faire.core.misk.inject.KAbstractModule

object StoresLikeYoursModule : KAbstractModule() {
    override fun configure() {
        bind<StoresLikeYoursProductsFetcher>().to<OffFaireMatchProductsFetcher>()
        bind<StoresLikeYoursSignalsFetcher>().to<HardcodedSignalsFetcher>()
    }
}
