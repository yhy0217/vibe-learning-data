package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.persistence.EntityQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.users.AccountUserStatus

internal object AccountUserQueries : EntityQueries<DbAccountUser>(DbAccountUser::class.java) {
    fun retailerHasActiveSubUsers(session: ReadSession, retailerToken: Token<RETAILER>): Boolean {
        return session.createYawnCriteria(DbAccountUserTable) { user ->
            addEq(user.retailerToken, retailerToken)
            addEq(user.status, AccountUserStatus.ACTIVE)
        }.rowCount() > 1
    }
}
