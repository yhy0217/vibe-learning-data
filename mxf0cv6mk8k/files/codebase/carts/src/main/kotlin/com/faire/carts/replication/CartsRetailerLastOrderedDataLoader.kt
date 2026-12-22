package com.faire.carts.replication

import com.faire.carts.persistence.RetailerQueries
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.orders.RefreshOrderedBrandsJobHandler.RetailerLastOrderedDataLoader
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

@Singleton
internal class CartsRetailerLastOrderedDataLoader @Inject internal constructor(
    private val transactor: Transactor,
) : RetailerLastOrderedDataLoader {
    override fun getLastOrderPlacedAt(retailerToken: Token<RETAILER>): DateTime? {
        return transactor.callPrimaryReadOnly { session ->
            RetailerQueries.findByToken(session, retailerToken).lastOrderAt
        }
    }
}
