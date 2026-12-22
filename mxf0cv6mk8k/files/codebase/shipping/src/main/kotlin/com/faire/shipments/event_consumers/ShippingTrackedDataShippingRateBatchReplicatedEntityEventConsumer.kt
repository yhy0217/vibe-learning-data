package com.faire.shipments.event_consumers

import com.faire.common.TokenType.TRACKED_DATA_SHIPPING_RATE
import com.faire.core.event.CrdbBatchReplicatedExposedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shipments.TrackedDataShippingRateEvent
import com.faire.shipping.persistence.entities.DbShippingTrackedDataShippingRate
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.SHIPPING)
internal class ShippingTrackedDataShippingRateBatchReplicatedEntityEventConsumer @Inject constructor() :
    CrdbBatchReplicatedExposedEntityEventConsumer<
        DbShippingTrackedDataShippingRate,
        TrackedDataShippingRateEvent,
        TRACKED_DATA_SHIPPING_RATE,
        >()
