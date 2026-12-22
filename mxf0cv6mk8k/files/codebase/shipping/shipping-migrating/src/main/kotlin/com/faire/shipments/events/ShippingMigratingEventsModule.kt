package com.faire.shipments.events

import com.faire.core.event.EventPublisherModule
import com.faire.core.misk.inject.KAbstractModule
import com.faire.shipments.FetchShipmentDataEvent
import com.faire.shipments.RefreshShipmentFromTrackingEvent
import com.faire.shipments.ShipmentDutiesDetectedEvent
import com.faire.shipments.ShipmentEvent
import com.faire.shipments.ShipmentTrackerEvent
import com.faire.shipments.ShipmentTrackingUpdateEvent
import com.faire.shipments.ShipmentsPurchasedWithDocumentBatchEvent
import com.faire.shipments.ShippingSapientTrackerUpdateEvent
import com.faire.shipments.UpsLeadTnMultiParcelEvent

object ShippingMigratingEventsModule : KAbstractModule() {
    override fun configure() {
        install(EventPublisherModule.create<ShipmentEvent>())
        install(EventPublisherModule.create<ShipmentTrackerEvent>())
        install(EventPublisherModule.create<ShipmentTrackingUpdateEvent>())
        install(EventPublisherModule.create<FetchShipmentDataEvent>())
        install(EventPublisherModule.create<ShipmentsPurchasedWithDocumentBatchEvent>())
        install(EventPublisherModule.create<RefreshShipmentFromTrackingEvent>())

        install(EventPublisherModule.create<ShipmentDutiesDetectedEvent>())
        install(EventPublisherModule.create<ShippingSapientTrackerUpdateEvent>())
        install(EventPublisherModule.create<UpsLeadTnMultiParcelEvent>())
    }
}
