package com.faire.catalogs.products.sale_state.delisting

import com.faire.catalogs.products.api.ProductDelistCriteriaChecker
import com.faire.catalogs.products.sale_state.delisting.service.CatalogsAdminDelistedProductDelistCriteriaChecker
import com.faire.core.misk.inject.KAbstractModule

internal object CatalogsDelistingModule : KAbstractModule() {
    override fun configure() {
        bindSet<ProductDelistCriteriaChecker> {
            to<CatalogsAdminDelistedProductDelistCriteriaChecker>()
        }
    }
}
