package com.faire.promocodes.rules

import com.faire.carts.persistence.DbOrderTable
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.Order.Platform.RETAILER_APP_ANDROID
import com.faire.proto.data.Order.Platform.RETAILER_APP_IOS
import com.faire.proto.data.Order.State.CANCELED
import com.faire.proto.data.Order.State.FAILED
import com.faire.proto.data.Order.State.PROCESSING
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CartsOrderHistoryChecker @Inject constructor(
    private val transactor: Transactor,
) : OrderHistoryChecker {
    override fun isFirstNonCanceledOrder(retailerToken: Token<RETAILER>): Boolean {
        return transactor.callReplicaReadOnly { session ->
            !session.createYawnCriteria(DbOrderTable) { orders ->
                addEq(orders.retailerToken, retailerToken)
                addNotIn(orders.state, CANCELED, FAILED)
            }
                .exists()
        }
    }

    override fun hasPlacedFirstAppOrder(retailerToken: Token<RETAILER>): Boolean {
        return transactor.callReplicaReadOnly { session ->
            session.createYawnCriteria(DbOrderTable) { orders ->
                addEq(orders.retailerToken, retailerToken)
                addIn(orders.platform, RETAILER_APP_ANDROID, RETAILER_APP_IOS)
                addEq(orders.state, PROCESSING)
            }
                .exists()
        }
    }
}
