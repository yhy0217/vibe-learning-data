package com.faire.search.value_prop_banner

import com.faire.core.inject.newMultibinder
import com.faire.core.misk.inject.KAbstractModule

internal object SearchValuePropBannerModule : KAbstractModule() {
    override fun configure() {
        binder().newMultibinder<ProgramSearchBannerProvider>().apply {
            addBinding().to<FaireSourceSearchBannerProvider>()
            addBinding().to<InsiderSearchBannerProvider>()
        }
    }
}
