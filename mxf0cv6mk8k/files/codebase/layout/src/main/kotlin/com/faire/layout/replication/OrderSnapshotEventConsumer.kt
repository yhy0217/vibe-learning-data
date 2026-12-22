package com.faire.layout.replication

import com.faire.common.TokenType.ORDER
import com.faire.core.event.BatchReplicatedExposedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbOrder
import com.faire.orders.events.OrderSnapshotEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class OrderSnapshotEventConsumer @Inject constructor() :
    BatchReplicatedExposedEntityEventConsumer<DbOrder, OrderSnapshotEvent, ORDER>()
