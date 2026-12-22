package com.faire.shipments

import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

object UpsDapCarrierAccountBlacklistAddressQueries {
    fun findByBrandTokenAndAddressToken(
        session: ReadSession,
        brandToken: Token<BRAND>,
        addressToken: Token<ADDRESS>,
    ): DbUpsDapCarrierAccountBlackListAddress? {
        return session.createYawnCriteria(DbUpsDapCarrierAccountBlackListAddressTable) { upsDapCarrierAccountBlacklistAddress ->
            addEq(upsDapCarrierAccountBlacklistAddress.brandToken, brandToken)
            addEq(upsDapCarrierAccountBlacklistAddress.addressToken, addressToken)
            addIsNull(upsDapCarrierAccountBlacklistAddress.deletedAt)
        }.uniqueResult()
    }

    fun existsByBrandTokenAndAddressToken(
        session: ReadSession,
        brandToken: Token<BRAND>,
        addressToken: Token<ADDRESS>,
    ): Boolean {
        return findByBrandTokenAndAddressToken(
            session = session,
            brandToken = brandToken,
            addressToken = addressToken,
        ) != null
    }
}
