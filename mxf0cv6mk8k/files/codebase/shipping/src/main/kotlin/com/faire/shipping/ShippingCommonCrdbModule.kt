package com.faire.shipping

import com.faire.core.misk.inject.KAbstractModule
import com.faire.fulfillment.staging_simulation.admin.FulfillmentStagingSimulationAdminModule
import com.faire.shipments.insurance.ShipmentInsuranceModule
import com.faire.shipments.insurance.persistence.ShipmentInsuranceEntitiesModule
import com.faire.shipping.fulfillment.endpoint.FulfillmentActionsModule
import com.faire.shipping.fulfillment.persistence.entities.FulfillmentEntitiesModule
import com.faire.shipping.persistence.crdb.CoreShippingEntitiesModule
import com.faire.shipping.persistence.crdb.EasyPostEntitiesModule
import com.faire.shipping.persistence.crdb.ShipWithFaireEntitiesModule
import com.faire.shipping.persistence.crdb.ShipmentDocumentEntitiesModule
import com.faire.shipping.persistence.crdb.ShipmentTrackingEntitiesModule
import com.faire.shipping.persistence.crdb.ShippingCatalogsEntitiesModule
import com.faire.shipping.persistence.crdb.ShippingOrdersEntitiesModule
import com.faire.shipping.persistence.crdb.UpsDapEntitiesModule
import com.faire.vendor.shipbob.jobs.ShipbobJobsModule

internal object ShippingCommonCrdbModule : KAbstractModule() {
    override fun configure() {
        install(ShippingOrdersEntitiesModule)
        install(ShippingCatalogsEntitiesModule)
        install(FulfillmentEntitiesModule)
        install(FulfillmentActionsModule)
        install(FulfillmentStagingSimulationAdminModule)
        install(ShipbobJobsModule)
        install(CoreShippingEntitiesModule)
        install(EasyPostEntitiesModule)
        install(ShipmentTrackingEntitiesModule)
        install(ShipmentDocumentEntitiesModule)
        install(ShipWithFaireEntitiesModule)
        install(UpsDapEntitiesModule)
        install(ShipmentInsuranceEntitiesModule)
        install(ShipmentInsuranceModule)
    }
}
