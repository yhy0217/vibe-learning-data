package com.faire.carts.persistence

import com.faire.common.Token
import com.faire.common.TokenType.USER
import com.faire.common.filterNotNullValues
import com.faire.core.email.EmailAddress
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.yawn.project.YawnProjections

internal object UserQueries : EntityWithTokenQueries<DbUser, USER>(DbUser::class.java) {
    fun getEmailAddressByToken(session: ReadSession, userToken: Token<USER>): EmailAddress? {
        return session.createYawnProjectedCriteria(DbUserTable) { user ->
            addEq(user.token, userToken)
            project(user.emailAddress)
        }.uniqueResult()
    }

    fun getFullNameByToken(session: ReadSession, userTokens: Set<Token<USER>>): Map<Token<USER>, String> {
        return session.createYawnProjectedCriteria(DbUserTable) { user ->
            addIn(user.token, userTokens)
            addIsNotNull(user.fullName)
            project(YawnProjections.pair(user.token, user.fullName))
        }.set().toMap().filterNotNullValues()
    }
}
