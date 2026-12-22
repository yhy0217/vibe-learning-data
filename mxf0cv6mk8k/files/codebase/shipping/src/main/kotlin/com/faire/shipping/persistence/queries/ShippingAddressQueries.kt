package com.faire.shipping.persistence.queries

import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.RETAILER
import com.faire.persistence.EntityQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.shipping.persistence.entities.DbShippingAddress
import com.faire.shipping.persistence.entities.DbShippingAddressTable

object ShippingAddressQueries : EntityQueries<DbShippingAddress>(DbShippingAddress::class.java) {

    fun findActiveRetailerShippingAddress(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
        addressToken: Token<ADDRESS>,
    ): DbShippingAddress? {
        return session.createYawnCriteria(DbShippingAddressTable) { addresses ->
            addEq(addresses.token, addressToken)
            addEq(addresses.retailerToken, retailerToken)
            addEq(addresses.active, true)
        }.uniqueResult()
    }

    fun listActiveForRetailer(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
        maxResults: Int,
    ): List<DbShippingAddress> {
        return session.createYawnCriteria(DbShippingAddressTable) { addresses ->
            addEq(addresses.retailerToken, retailerToken)
            addEq(addresses.active, true)
            orderAsc(addresses.token)
        }.maxResults(maxResults).list()
    }
}
