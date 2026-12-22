package com.faire.shipping.backend_views

import com.faire.address.AddressEvent
import com.faire.common.TokenType.ADDRESS
import com.faire.core.event.BatchReplicatedExposedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.SHIPPING)
internal class ShippingAddressMysqlTestReplicationEventConsumer @Inject constructor() :
    BatchReplicatedExposedEntityEventConsumer<DbTestShippingAddress, AddressEvent, ADDRESS>()
