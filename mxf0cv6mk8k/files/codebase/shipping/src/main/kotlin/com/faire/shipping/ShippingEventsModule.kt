package com.faire.shipping

import com.faire.core.event.BatchEventConsumerModule
import com.faire.core.event.MultiRegionStrategy
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.financial_event_facts.CoreFinancialEventFactModule
import com.faire.shipments.event_consumers.RefreshShipmentFromTrackingEventConsumer
import com.faire.shipments.event_consumers.ShipmentDutiesDetectedEventConsumer
import com.faire.shipments.event_consumers.ShipmentTrackerEventConsumer
import com.faire.shipments.event_consumers.ShipmentTrackingUpdateEventConsumer
import com.faire.shipments.event_consumers.ShippingSapientTrackerUpdateEventConsumer
import com.faire.shipping.documents.events.ShipmentsPurchasedWithDocumentBatchEventConsumer
import com.faire.shipping.financial_events.ShipmentDetailsFactPublisher

object ShippingEventsModule : KAbstractModule() {
    override fun configure() {
        install(CoreFinancialEventFactModule)

        install(
            BatchEventConsumerModule.Companion.create<ShippingSapientTrackerUpdateEventConsumer>(
                batchSize = 100,
                multiRegionStrategy = MultiRegionStrategy.CONSUME_IN_PRIMARY_REGION,
                productArea = ProductArea.SHIPPING,
            ),
        )
        install(
            BatchEventConsumerModule.Companion.create<ShipmentsPurchasedWithDocumentBatchEventConsumer>(
                batchSize = 100,
                multiRegionStrategy = MultiRegionStrategy.CONSUME_IN_PRIMARY_REGION,
                productArea = ProductArea.SHIPPING,
            ),
        )
        install(
            BatchEventConsumerModule.Companion.create<ShipmentDutiesDetectedEventConsumer>(
                batchSize = 100,
                multiRegionStrategy = MultiRegionStrategy.CONSUME_IN_PRIMARY_REGION,
                productArea = ProductArea.SHIPPING,
            ),
        )
        install(
            BatchEventConsumerModule.Companion.create<RefreshShipmentFromTrackingEventConsumer>(
                batchSize = 100,
                multiRegionStrategy = MultiRegionStrategy.CONSUME_IN_PRIMARY_REGION,
                productArea = ProductArea.SHIPPING,
            ),
        )
        install(
            BatchEventConsumerModule.Companion.create<ShipmentTrackingUpdateEventConsumer>(
                batchSize = 100,
                multiRegionStrategy = MultiRegionStrategy.CONSUME_IN_PRIMARY_REGION,
                productArea = ProductArea.SHIPPING,
            ),
        )
        install(
            BatchEventConsumerModule.Companion.create<ShipmentTrackerEventConsumer>(
                batchSize = 100,
                multiRegionStrategy = MultiRegionStrategy.CONSUME_IN_PRIMARY_REGION,
                productArea = ProductArea.SHIPPING,
            ),
        )
        install(
            BatchEventConsumerModule.Companion.create<ShipmentDetailsFactPublisher>(
                batchSize = 100,
                multiRegionStrategy = MultiRegionStrategy.CONSUME_IN_PRIMARY_REGION,
                productArea = ProductArea.SHIPPING,
            ),
        )
    }
}
