package com.faire.shipping.persistence.crdb

import com.faire.persistence.AbstractCrdbDefaultCustomEntitiesModule
import com.faire.persistence.DbEntity
import com.faire.persistence.PersistenceInternal
import com.faire.shipments.DbShipmentDocument
import com.faire.shipments.DbShipmentDocumentBatch
import com.faire.shipments.DbShipmentDocumentUpload
import kotlin.reflect.KClass

/**
 * Registers the shipment document entities on the `@CrdbDefaultCustom` transactor.
 *
 * Every entity here also stays registered on the default transactor through `ShippingEntitiesModule` or
 * `ShippingMigratingEntitiesModule`, because code that still routes (and the CerGer consumer) reaches them there.
 */
@OptIn(PersistenceInternal::class)
internal object ShipmentDocumentEntitiesModule : AbstractCrdbDefaultCustomEntitiesModule() {
    override val entities: Set<KClass<out DbEntity>> = setOf(
        DbShipmentDocument::class,
        DbShipmentDocumentBatch::class,
        DbShipmentDocumentUpload::class,
    )
}
