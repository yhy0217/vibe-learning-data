package com.faire.carts

import com.faire.carts.persistence.DbBrandOrderTable
import com.faire.carts.persistence.DbRetailerTable
import com.faire.carts.v2.CartRetailerLoader
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.fbf.faire_source.FaireSourceDoubleDashWindowCalculator
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.BrandOrder.CreationReason.NEW_ORDER
import com.faire.proto.data.BrandOrder.State.CANCELED
import com.faire.proto.data.Retailer.InsiderMembershipState.ACTIVE
import com.faire.retailers.insider.CoreInsiderMembershipStateService
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import org.joda.time.DateTimeZone

@Singleton
@TagProductArea(ProductArea.FAIRE_SOURCE)
internal class CartsFaireSourceDoubleDashWindowCalculatorDataLoader @Inject constructor(
    private val transactor: Transactor,
    private val cartRetailerLoader: CartRetailerLoader,
    private val coreInsiderMembershipStateService: CoreInsiderMembershipStateService,
) : FaireSourceDoubleDashWindowCalculator.DataLoader {
    override fun isActiveInsider(retailerToken: Token<RETAILER>): Boolean {
        val retailer = cartRetailerLoader.loadCartRetailer(retailerToken)
        return coreInsiderMembershipStateService.getInsiderMembershipStateForRetailer(
            retailerToken = retailer.token,
            insiderMemberships = retailer.insiderMemberships,
        ) == ACTIVE
    }

    override fun getRetailerTimeZone(retailerToken: Token<RETAILER>): DateTimeZone? {
        return transactor.callReplicaReadOnly { session ->
            session.createYawnCriteria(DbRetailerTable) { retailers ->
                addEq(retailers.token, retailerToken)
            }.uniqueResult()?.timeZone
        }
    }

    override fun hasFaireSourceOrder(
        retailerToken: Token<RETAILER>,
        createdAtStart: DateTime,
        createdAtEnd: DateTime,
    ): Boolean {
        return transactor.callPrimaryReadOnly { session ->
            session.createYawnCriteria(DbBrandOrderTable) { brandOrders ->
                addEq(brandOrders.cid.retailerToken, retailerToken)
                addEq(brandOrders.isFaireSource, true)
                addNotEq(brandOrders.state, CANCELED)
                addEq(brandOrders.creationReason, NEW_ORDER)
                addGe(brandOrders.createdAt, createdAtStart)
                addLt(brandOrders.createdAt, createdAtEnd)
            }.exists()
        }
    }
}
