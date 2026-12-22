package com.faire.prepack

import com.faire.core.misk.inject.KAbstractModule

object PrePackUtilsDataLoaderModule : KAbstractModule() {
    override fun configure() {
        bind<PrePackUtils.DataLoader>().to<BackendPrePackUtilsDataLoader>()
    }
}
