package com.faire.shipping.persistence.crdb

import com.faire.persistence.AbstractCrdbDefaultCustomEntitiesModule
import com.faire.persistence.DbEntity
import com.faire.persistence.PersistenceInternal
import com.faire.shipments.DbShipmentIssue
import com.faire.shipments.DbShipmentPhysicalMeasurements
import com.faire.shipments.backend_views.DbShippingShipmentView
import com.faire.shipping.persistence.entities.DbShippingPhysicalMeasurements
import com.faire.shipping.persistence.entities.DbShippingShipment
import kotlin.reflect.KClass

/**
 * Registers the core shipment entities on the `@CrdbDefaultCustom` transactor.
 *
 * Every entity here also stays registered on the default transactor through `ShippingEntitiesModule`, because code
 * that still routes (and the CerGer consumer) reaches them there.
 */
@OptIn(PersistenceInternal::class)
internal object CoreShippingEntitiesModule : AbstractCrdbDefaultCustomEntitiesModule() {
    override val entities: Set<KClass<out DbEntity>> = setOf(
        DbShipmentIssue::class,
        DbShipmentPhysicalMeasurements::class,
        DbShippingPhysicalMeasurements::class,
        DbShippingShipment::class,
        DbShippingShipmentView::class,
    )
}
