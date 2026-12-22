package com.faire.layout

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.layout.persistence.LayoutUserQueries
import com.faire.layout.persistence.RetailerQueries
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class LayoutLocaleKeyRetrievalUtil @Inject constructor(
    private val transactor: Transactor,
) {
    fun getLocaleKeyFromOwnerUser(retailerToken: Token<RETAILER>): LocaleKey? {
        return transactor.callReplicaReadOnly { session ->
            val ownerUserToken = RetailerQueries.getOwnerUserToken(session, retailerToken)
                ?: return@callReplicaReadOnly null
            LayoutUserQueries.findLocaleKeyByUserToken(session, ownerUserToken)
        }
    }
}
