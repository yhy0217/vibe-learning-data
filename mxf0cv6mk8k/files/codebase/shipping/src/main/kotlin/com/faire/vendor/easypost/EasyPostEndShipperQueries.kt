package com.faire.vendor.easypost

import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria

object EasyPostEndShipperQueries {
    fun findEndShipperIdByBrand(session: ReadSession, brandToken: Token<BRAND>): String? {
        return session.createYawnProjectedCriteria(DbEasyPostEndShipperTable) { endShippers ->
            addEq(endShippers.userToken, brandToken.id)
            project(endShippers.endShipperId)
        }.maxBy { createdAt }
    }

    fun findEndShipperIdByBrandAndAddress(
        session: ReadSession,
        brandToken: Token<BRAND>,
        addressToken: Token<ADDRESS>?,
    ): String? {
        return session.createYawnProjectedCriteria(DbEasyPostEndShipperTable) { endShippers ->
            addEq(endShippers.userToken, brandToken.id)
            addEqOrIsNull(endShippers.addressToken, addressToken)
            project(endShippers.endShipperId)
        }.maxBy { createdAt }
    }

    fun getEasyPostEndShipper(session: ReadSession, brandToken: Token<BRAND>): DbEasyPostEndShipper? {
        return session.createYawnCriteria(DbEasyPostEndShipperTable) { endShippers ->
            addEq(endShippers.userToken, brandToken.id)
        }.maxBy { createdAt }
    }
}
