package com.faire.layout.replication

import com.faire.carts.CartItemEvent
import com.faire.common.Token
import com.faire.common.TokenType.CART_ITEM
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbCartItem
import com.faire.layout.persistence.DbCartItemTable
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val IN_CLAUSE_CHUNK_SIZE = 2000

@Singleton
@TagProductArea(ProductArea.CART)
internal class CartItemEventConsumer @Inject constructor() :
    BatchReplicatedEntityEventConsumer<DbCartItem, CartItemEvent, Token<CART_ITEM>>() {

    override fun toEntityKey(event: CartItemEvent): Token<CART_ITEM> = event.token

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<Token<CART_ITEM>>,
    ): Map<Token<CART_ITEM>, DbCartItem> {
        return entityKeys
            .chunked(IN_CLAUSE_CHUNK_SIZE)
            .flatMap { chunk ->
                session.createYawnCriteria(DbCartItemTable) { cartItem ->
                    addIn(cartItem.token, chunk)
                }
                    .list()
            }
            .associateBy { it.token }
    }
}
