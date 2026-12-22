package com.faire.shipping.persistence.crdb

import com.faire.persistence.AbstractCrdbDefaultCustomEntitiesModule
import com.faire.persistence.DbEntity
import com.faire.persistence.PersistenceInternal
import com.faire.shipments.backend_views.DbMigratingShippingAddressView
import com.faire.shipments.backend_views.DbMigratingShippingBrandView
import com.faire.shipments.backend_views.DbShippingBrandOrderView
import com.faire.shipping.persistence.entities.DbShippingAddress
import kotlin.reflect.KClass

/**
 * Registers the order-side entities that shipping reads on the `@CrdbDefaultCustom` transactor. [DbShippingAddress] is
 * the CRDB-only address table replicated from the monolith, read by ship-with-Faire label buying and the UPS DAP
 * address checks.
 */
@OptIn(PersistenceInternal::class)
internal object ShippingOrdersEntitiesModule : AbstractCrdbDefaultCustomEntitiesModule() {
    override val entities: Set<KClass<out DbEntity>> = setOf(
        DbMigratingShippingAddressView::class,
        DbMigratingShippingBrandView::class,
        DbShippingAddress::class,
        DbShippingBrandOrderView::class,
    )
}
