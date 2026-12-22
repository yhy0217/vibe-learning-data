package com.faire.catalogs.products

import com.faire.catalogs.products.service.RealProductTaxonomyEditor
import com.faire.catalogs.products.service.RealProductTaxonomyTypeUpdater
import com.faire.catalogs.products.taxonomy.api.ProductTaxonomyEditor
import com.faire.catalogs.products.taxonomy.api.ProductTaxonomyTypeUpdater
import com.faire.catalogs.products.taxonomy_predictor.ProductTaxonomyPredictorModule
import com.faire.core.misk.inject.KAbstractModule

internal object TaxonomyUpdateModule : KAbstractModule() {
    override fun configure() {
        install(ProductTaxonomyPredictorModule)

        bind<ProductTaxonomyEditor>().to<RealProductTaxonomyEditor>()
        bind<ProductTaxonomyTypeUpdater>().to<RealProductTaxonomyTypeUpdater>()
    }
}
