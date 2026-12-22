package com.faire.shipping.persistence.crdb

import com.faire.persistence.AbstractCrdbDefaultCustomEntitiesModule
import com.faire.persistence.DbEntity
import com.faire.persistence.PersistenceInternal
import com.faire.shipments.DbShipWithFaireMarginDiscount
import com.faire.shipments.backend_views.DbShippingBrandShippingCarrierView
import kotlin.reflect.KClass

/**
 * Registers the ship-with-Faire entities on the `@CrdbDefaultCustom` transactor. [DbShippingBrandShippingCarrierView] is
 * the CRDB replica of `brand_shipping_carriers`, which ship-with-Faire rates read for a brand's carriers.
 *
 * Every entity here also stays registered on the default transactor through `ShippingEntitiesModule` or
 * `ShippingMigratingEntitiesModule`, because code that still routes (and the CerGer consumer) reaches them there.
 */
@OptIn(PersistenceInternal::class)
internal object ShipWithFaireEntitiesModule : AbstractCrdbDefaultCustomEntitiesModule() {
    override val entities: Set<KClass<out DbEntity>> = setOf(
        DbShipWithFaireMarginDiscount::class,
        DbShippingBrandShippingCarrierView::class,
    )
}
