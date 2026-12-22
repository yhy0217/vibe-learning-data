package com.faire.shipping.backend_views

import com.faire.common.TokenType.RETAILER
import com.faire.core.event.BatchReplicatedExposedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.retailers.RetailerEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.SHIPPING)
internal class ShippingRetailerMysqlTestReplicationEventConsumer @Inject constructor() :
    BatchReplicatedExposedEntityEventConsumer<DbTestShippingRetailer, RetailerEvent, RETAILER>()
