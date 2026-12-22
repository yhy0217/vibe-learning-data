// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.brand_product_tags.BrandProductTagPersistenceModule
import com.faire.core.localization.LocalizableStringReadModule
import com.faire.model.DbPhysicalMeasurements
import com.faire.persistence.DbEntity
import com.faire.persistence.inject.AbstractEntitiesModule
import com.faire.product.inventory.ProductOptionInventoryEntitiesModule
import com.faire.taxonomy.ProductTaxonomyEntitiesModule
import kotlin.reflect.KClass

object BackendProductsEntitiesModule : AbstractEntitiesModule() {
    override val entities: Set<KClass<out DbEntity>> = setOf(
        DbPhysicalMeasurements::class,
    )

    override val childPackageModules: Set<AbstractEntitiesModule> = setOf(
        ProductOptionInventoryEntitiesModule,
        ProductTaxonomyEntitiesModule,
        ProductEntitiesModule,
        BrandProductTagPersistenceModule,
    )

    override fun configureOther() {
        install(LocalizableStringReadModule)
    }
}
