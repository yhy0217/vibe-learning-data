package com.faire.shipping.persistence.crdb

import com.faire.persistence.AbstractCrdbDefaultCustomEntitiesModule
import com.faire.persistence.DbEntity
import com.faire.persistence.PersistenceInternal
import com.faire.shipping.persistence.entities.DbEasyPostShipment
import com.faire.vendor.easypost.DbEasyPostEndShipper
import kotlin.reflect.KClass

/**
 * Registers the EasyPost shipment entities on the `@CrdbDefaultCustom` transactor.
 *
 * Every entity here also stays registered on the default transactor through `ShippingEntitiesModule`, because code
 * that still routes (and the CerGer consumer) reaches them there.
 */
@OptIn(PersistenceInternal::class)
internal object EasyPostEntitiesModule : AbstractCrdbDefaultCustomEntitiesModule() {
    override val entities: Set<KClass<out DbEntity>> = setOf(
        DbEasyPostEndShipper::class,
        DbEasyPostShipment::class,
    )
}
