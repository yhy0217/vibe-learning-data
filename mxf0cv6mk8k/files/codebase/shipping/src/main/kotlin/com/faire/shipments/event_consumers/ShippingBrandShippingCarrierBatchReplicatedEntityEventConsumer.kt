package com.faire.shipments.event_consumers

import com.faire.common.TokenType.BRAND_SHIPPING_CARRIER
import com.faire.core.event.CrdbBatchReplicatedExposedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shipments.BrandShippingCarrierEvent
import com.faire.shipping.persistence.entities.DbShippingBrandShippingCarrier
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.SHIPPING)
internal class ShippingBrandShippingCarrierBatchReplicatedEntityEventConsumer @Inject constructor() :
    CrdbBatchReplicatedExposedEntityEventConsumer<
        DbShippingBrandShippingCarrier,
        BrandShippingCarrierEvent,
        BRAND_SHIPPING_CARRIER,
        >()
