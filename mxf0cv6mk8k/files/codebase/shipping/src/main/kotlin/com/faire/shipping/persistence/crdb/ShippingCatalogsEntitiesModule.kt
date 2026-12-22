package com.faire.shipping.persistence.crdb

import com.faire.persistence.AbstractCrdbDefaultCustomEntitiesModule
import com.faire.persistence.DbEntity
import com.faire.persistence.PersistenceInternal
import com.faire.shipping.persistence.DbShippingProduct
import com.faire.shipping.persistence.DbShippingProductOption
import com.faire.shipping.persistence.DbShippingProductOptionFulfillmentBarcode
import com.faire.shipping.persistence.DbShippingProductOptionFulfillmentPreferences
import com.faire.shipping.persistence.DbShippingProductOptionPrice
import com.faire.shipping.persistence.DbShippingProductOptionVariation
import com.faire.shipping.persistence.entities.DbShippingInventoryLocation
import kotlin.reflect.KClass

@OptIn(PersistenceInternal::class)
internal object ShippingCatalogsEntitiesModule : AbstractCrdbDefaultCustomEntitiesModule() {
    override val entities: Set<KClass<out DbEntity>> = setOf(
        DbShippingInventoryLocation::class,
        DbShippingProduct::class,
        DbShippingProductOption::class,
        DbShippingProductOptionFulfillmentBarcode::class,
        DbShippingProductOptionFulfillmentPreferences::class,
        DbShippingProductOptionPrice::class,
        DbShippingProductOptionVariation::class,
    )
}
