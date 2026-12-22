package com.faire.carts.replication

import com.faire.carts.persistence.DbOrderPromoCode
import com.faire.carts.persistence.DbOrderPromoCodeTable
import com.faire.core.event.SingleEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.orders.events.OrderPromoCodeEvent
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.CART)
internal class OrderPromoCodeEventConsumer @Inject constructor(
    private val transactor: Transactor,
) : SingleEventConsumer<OrderPromoCodeEvent> {
    override fun consume(event: OrderPromoCodeEvent) {
        transactor.callPrimary { session ->
            val exists = session.createYawnCriteria(DbOrderPromoCodeTable) { orderPromoCode ->
                addEq(orderPromoCode.cid.orderToken, event.orderToken)
                addEq(orderPromoCode.cid.code, event.code)
            }
                .exists()

            if (exists) return@callPrimary

            DbOrderPromoCode.Factory.create(session, event.orderToken, event.code, event.retailerToken)
        }
    }
}
