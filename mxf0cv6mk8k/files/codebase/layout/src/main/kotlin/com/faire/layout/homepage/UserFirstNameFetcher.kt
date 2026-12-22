package com.faire.layout.homepage

import com.faire.common.Token
import com.faire.common.TokenType.USER
import com.faire.layout.persistence.LayoutUserQueries
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class UserFirstNameFetcher @Inject internal constructor(
    private val transactor: Transactor,
) {
    fun getFirstName(userToken: Token<USER>): String? {
        return transactor.callReplicaReadOnly { session ->
            LayoutUserQueries.findFirstNameByUserToken(session, userToken)
        }
    }
}
