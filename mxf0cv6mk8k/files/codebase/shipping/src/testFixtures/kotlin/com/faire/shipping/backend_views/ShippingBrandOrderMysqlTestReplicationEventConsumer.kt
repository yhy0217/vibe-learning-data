package com.faire.shipping.backend_views

import com.faire.common.TokenType.BRAND_ORDER
import com.faire.core.event.BatchReplicatedExposedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.orders.events.BrandOrderEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.SHIPPING)
internal class ShippingBrandOrderMysqlTestReplicationEventConsumer @Inject constructor() :
    BatchReplicatedExposedEntityEventConsumer<
        DbTestShippingBrandOrder,
        BrandOrderEvent,
        BRAND_ORDER,
        >()
