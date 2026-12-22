package com.faire.shipping.persistence

import com.faire.persistence.DbEntity
import com.faire.persistence.inject.AbstractEntitiesModule
import kotlin.reflect.KClass

/**
 * CRDB-only entities replicating FBF brands' catalog products, options, and fulfillment preferences
 * into shipping's CockroachDB store. Kept outside [ShippingReplicatedTable] because shipping never
 * reads these tables from the monolith MySQL database and has no MySQL schema twins for them.
 */
object ShippingProductReplicationEntitiesModule : AbstractEntitiesModule() {
    override val entities: Set<KClass<out DbEntity>> = setOf(
        DbShippingProduct::class,
        DbShippingProductOption::class,
        DbShippingProductOptionFulfillmentBarcode::class,
        DbShippingProductOptionFulfillmentPreferences::class,
        DbShippingProductOptionPrice::class,
        DbShippingProductOptionVariation::class,
    )
}
