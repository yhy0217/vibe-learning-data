package com.faire.shipments.event_consumers

import com.faire.address.AddressEvent
import com.faire.common.TokenType.ADDRESS
import com.faire.core.event.CrdbBatchReplicatedExposedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shipping.persistence.entities.DbShippingAddress
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.SHIPPING)
internal class ShippingAddressBatchReplicatedEntityEventConsumer @Inject constructor() :
    CrdbBatchReplicatedExposedEntityEventConsumer<DbShippingAddress, AddressEvent, ADDRESS>()
