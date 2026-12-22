package com.faire.shipments.event_consumers

import com.faire.common.TokenType.RETAILER
import com.faire.core.event.CrdbBatchReplicatedExposedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.retailers.RetailerEvent
import com.faire.shipping.persistence.entities.DbShippingRetailer
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.SHIPPING)
internal class ShippingRetailerBatchReplicatedEntityEventConsumer @Inject constructor() :
    CrdbBatchReplicatedExposedEntityEventConsumer<DbShippingRetailer, RetailerEvent, RETAILER>()
