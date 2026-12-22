package com.faire.shipments.insurance.persistence

import com.faire.persistence.AbstractCrdbDefaultCustomEntitiesModule
import com.faire.persistence.DbEntity
import com.faire.persistence.PersistenceInternal
import com.faire.shipments.DbShipmentInsurance
import com.faire.shipments.DbShipmentInsurancePurchaseAttempt
import kotlin.reflect.KClass

/**
 * Registers the shipment insurance entities on the `@CrdbDefaultCustom` transactor.
 *
 * Every entity here also stays registered on the default transactor through `ShippingEntitiesModule`, because the
 * CerGer consumer still reaches them there. The shipments they reference, and the shipment's associations, are
 * registered by `CoreShippingEntitiesModule`, `EasyPostEntitiesModule` and `ShipmentTrackingEntitiesModule`.
 */
@OptIn(PersistenceInternal::class)
internal object ShipmentInsuranceEntitiesModule : AbstractCrdbDefaultCustomEntitiesModule() {
    override val entities: Set<KClass<out DbEntity>> = setOf(
        DbShipmentInsurance::class,
        DbShipmentInsurancePurchaseAttempt::class,
    )
}
