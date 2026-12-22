package com.faire.catalogs.pricing_parity.email

import com.faire.catalogs.pricing_parity.email.endpoint.SendCatalogsBrazeEventAction
import com.faire.core.misk.inject.KAbstractModule
import misk.web.WebActionModule

internal object CatalogsBrazeActionsModule : KAbstractModule() {
    override fun configure() {
        install(WebActionModule.create<SendCatalogsBrazeEventAction>())
    }
}
