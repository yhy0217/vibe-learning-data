package com.faire.carts.persistence

import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

internal object AddressQueries : EntityWithTokenQueries<DbAddress, ADDRESS>(DbAddress::class.java) {
    fun findRetailerShippingAddress(
        session: ReadSession,
        dbRetailer: DbRetailer,
        addressToken: Token<ADDRESS>,
        active: Boolean? = null,
    ): DbAddress? {
        return session.createYawnCriteria(DbAddressTable) { address ->
            addEq(address.token, addressToken)
            addEq(address.retailerToken, dbRetailer.token)
            active?.let { addEq(address.active, it) }
        }.uniqueResult()
    }
}
