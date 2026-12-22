package com.faire.shipments.event_consumers

import com.faire.common.TokenType.BRAND_ORDER
import com.faire.core.event.CrdbBatchReplicatedExposedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.orders.events.BrandOrderEvent
import com.faire.shipping.persistence.entities.DbShippingBrandOrder
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.SHIPPING)
internal class ShippingBrandOrderBatchReplicatedEntityEventConsumer @Inject constructor() :
    CrdbBatchReplicatedExposedEntityEventConsumer<DbShippingBrandOrder, BrandOrderEvent, BRAND_ORDER>()
