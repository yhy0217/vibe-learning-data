package com.faire.shipping.persistence.crdb

import com.faire.persistence.AbstractCrdbDefaultCustomEntitiesModule
import com.faire.persistence.DbEntity
import com.faire.persistence.PersistenceInternal
import com.faire.shipments.DbBrandShippingAddressUpsDapCarrierAccount
import com.faire.shipments.DbUpsDapCarrierAccountBlackListAddress
import kotlin.reflect.KClass

/**
 * Registers the UPS DAP carrier account entities on the `@CrdbDefaultCustom` transactor.
 *
 * Every entity here also stays registered on the default transactor through `ShippingEntitiesModule` or
 * `ShippingMigratingEntitiesModule`, because code that still routes (and the CerGer consumer) reaches them there.
 */
@OptIn(PersistenceInternal::class)
internal object UpsDapEntitiesModule : AbstractCrdbDefaultCustomEntitiesModule() {
    override val entities: Set<KClass<out DbEntity>> = setOf(
        DbBrandShippingAddressUpsDapCarrierAccount::class,
        DbUpsDapCarrierAccountBlackListAddress::class,
    )
}
