package com.faire.layout.replication

import com.faire.common.Token
import com.faire.common.TokenType.ORDER_ITEM
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbOrderItem
import com.faire.layout.persistence.DbOrderItemTable
import com.faire.orders.events.OrderItemEvent
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val IN_CLAUSE_CHUNK_SIZE = 2000

@Singleton
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class OrderItemEventConsumer @Inject constructor() :
    BatchReplicatedEntityEventConsumer<DbOrderItem, OrderItemEvent, Token<ORDER_ITEM>>() {

    override fun toEntityKey(event: OrderItemEvent): Token<ORDER_ITEM> = event.token

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<Token<ORDER_ITEM>>,
    ): Map<Token<ORDER_ITEM>, DbOrderItem> {
        return entityKeys
            .chunked(IN_CLAUSE_CHUNK_SIZE)
            .flatMap { chunk ->
                session.createYawnCriteria(DbOrderItemTable) { orderItem ->
                    addIn(orderItem.token, chunk)
                }
                    .list()
            }
            .associateBy { it.token }
    }
}
