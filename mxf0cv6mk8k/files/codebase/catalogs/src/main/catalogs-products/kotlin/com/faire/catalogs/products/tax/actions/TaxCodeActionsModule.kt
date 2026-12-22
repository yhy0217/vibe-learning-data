package com.faire.catalogs.products.tax.actions

import com.faire.catalogs.products.tax.endpoint.AdminProductOptionAvalaraTaxCodeAction
import com.faire.catalogs.products.tax.endpoint.AdminTaxonomyTypeAvalaraTaxCodeAction
import com.faire.core.misk.inject.KAbstractModule
import misk.web.WebActionModule

internal object TaxCodeActionsModule : KAbstractModule() {
    override fun configure() {
        install(WebActionModule.create<AdminProductOptionAvalaraTaxCodeAction>())
        install(WebActionModule.create<AdminTaxonomyTypeAvalaraTaxCodeAction>())
    }
}
