package com.faire.shipping.backend_views

import com.faire.common.TokenType.SHIP_WITH_FAIRE_AVAILABILITY_SERVICES_OVERRIDE
import com.faire.core.event.BatchReplicatedExposedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shipments.ShipWithFaireAvailabilityServicesOverrideEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.SHIPPING)
internal class ShippingShipWithFaireAvailabilityServicesOverrideMysqlTestReplicationEventConsumer
@Inject constructor() :
    BatchReplicatedExposedEntityEventConsumer<
        DbTestShippingShipWithFaireAvailabilityServicesOverride,
        ShipWithFaireAvailabilityServicesOverrideEvent,
        SHIP_WITH_FAIRE_AVAILABILITY_SERVICES_OVERRIDE,
        >()
