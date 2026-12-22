package com.faire.shipping.backend_views

import com.faire.common.TokenType.TRACKED_DATA_SHIPPING_RATE
import com.faire.core.event.BatchReplicatedExposedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shipments.TrackedDataShippingRateEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.SHIPPING)
internal class ShippingTrackedDataShippingRateMysqlTestReplicationEventConsumer @Inject constructor() :
    BatchReplicatedExposedEntityEventConsumer<
        DbTestShippingTrackedDataShippingRate,
        TrackedDataShippingRateEvent,
        TRACKED_DATA_SHIPPING_RATE,
        >()
