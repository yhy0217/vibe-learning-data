package com.faire.shipping

import com.faire.core.event.CerGerPublishableEntityModule
import com.faire.core.misk.inject.KAbstractModule
import com.faire.shipments.DbScheduledPickup
import com.faire.shipments.DbShipmentInsurance
import com.faire.shipments.DbShipmentInsurancePurchaseAttempt
import com.faire.shipments.DbShipmentIssue
import com.faire.shipments.DbShipmentTrackingValidity
import com.faire.shipping.persistence.entities.DbShippingShipment

/**
 * CerGer publisher binds for shipping-owned tables. Installed only by [ShippingCommonModule], which
 * [ShippingModule] and [TestShippingAppModule] install — not by backend-shipments.
 *
 * Kept out of [com.faire.shipments.events.ShippingMigratingEventsModule] because that module is
 * installed via [com.faire.shipments.modules.ShippingMigratingCommonModule] in both shipping and
 * backend-shipments. Kept out of [com.faire.shipping.persistence.ShippingEntitiesModule] so Hibernate
 * entity registration stays separate from the CerGer publisher.
 */
internal object ShippingCerGerPublishableEntitiesModule : KAbstractModule() {
    override fun configure() {
        install(CerGerPublishableEntityModule<DbShipmentInsurance>())
        install(CerGerPublishableEntityModule<DbShipmentIssue>())
        install(CerGerPublishableEntityModule<DbShipmentTrackingValidity>())
        install(CerGerPublishableEntityModule<DbShipmentInsurancePurchaseAttempt>())
        install(CerGerPublishableEntityModule<DbShippingShipment>())
        install(CerGerPublishableEntityModule<DbScheduledPickup>())
    }
}
