package com.faire.shipping.backend_views

import com.faire.common.TokenType.BRAND_SHIPPING_CARRIER
import com.faire.core.event.BatchReplicatedExposedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shipments.BrandShippingCarrierEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.SHIPPING)
internal class ShippingBrandShippingCarrierMysqlTestReplicationEventConsumer @Inject constructor() :
    BatchReplicatedExposedEntityEventConsumer<
        DbTestShippingBrandShippingCarrier,
        BrandShippingCarrierEvent,
        BRAND_SHIPPING_CARRIER,
        >()
