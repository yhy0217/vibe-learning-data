package com.faire.shipments.event_consumers

import com.faire.common.TokenType.SHIP_WITH_FAIRE_AVAILABILITY_SERVICES_OVERRIDE
import com.faire.core.event.CrdbBatchReplicatedExposedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shipments.ShipWithFaireAvailabilityServicesOverrideEvent
import com.faire.shipping.persistence.entities.DbShippingShipWithFaireAvailabilityServicesOverride
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.SHIPPING)
internal class ShippingShipWithFaireAvailabilityServicesOverrideBatchReplicatedEntityEventConsumer
@Inject constructor() :
    CrdbBatchReplicatedExposedEntityEventConsumer<
        DbShippingShipWithFaireAvailabilityServicesOverride,
        ShipWithFaireAvailabilityServicesOverrideEvent,
        SHIP_WITH_FAIRE_AVAILABILITY_SERVICES_OVERRIDE,
        >()
