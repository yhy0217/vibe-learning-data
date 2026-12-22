package com.faire.shipments.ups_dap

import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.persistence.Transactor
import com.faire.shipments.UpsDapCarrierAccountBlacklistAddressQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class UpsDapCarrierAccountBlacklistChecker @Inject constructor(
    private val transactor: Transactor,
) {
    fun isCarrierAccountCreationBlacklisted(
        brandToken: Token<BRAND>,
        addressToken: Token<ADDRESS>,
    ): Boolean {
        return transactor.callReplicaReadOnly { session ->
            UpsDapCarrierAccountBlacklistAddressQueries.existsByBrandTokenAndAddressToken(
                session = session,
                brandToken = brandToken,
                addressToken = addressToken,
            )
        }
    }
}
