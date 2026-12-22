// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.core.misk.inject.KAbstractModule
import com.faire.product.localization.ProductLocalizationModule
import com.faire.taxonomy.localization.TaxonomyLocalizationModule

/**
 * Enables Dynamo-localized product reads in [BackendProductsCacheModule]. Requires a localization data layer, so
 * injectors without one leave the loader unbound and read every product from the wire cache.
 */
object BackendDynamoLocalizedProductLoaderModule : KAbstractModule() {
    override fun configure() {
        install(ProductLocalizationModule)
        install(TaxonomyLocalizationModule)
        bind<BackendDynamoLocalizedProductLoader>()
    }
}
