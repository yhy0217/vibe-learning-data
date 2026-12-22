// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product.taxonomy_predictor

import com.faire.core.misk.inject.KAbstractModule
import com.faire.products.taxonomy_predictor.CoreProductTaxonomyPredictorModule
import com.faire.products.taxonomy_predictor.ProductTaxonomyTypePredictor

object BackendProductTaxonomyPredictorModule : KAbstractModule() {
    override fun configure() {
        install(CoreProductTaxonomyPredictorModule)
        bind<ProductTaxonomyTypePredictor.DataLoader>().to<BackendProductTaxonomyTypePredictorDataLoader>()
    }
}
