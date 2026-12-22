package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.USER
import com.faire.core.email.EmailAddress
import com.faire.localization.LocaleKey
import com.faire.persistence.EntityQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

internal object LayoutUserQueries : EntityQueries<DbUser>(DbUser::class.java) {
    fun findLocaleKeyByUserToken(session: ReadSession, userToken: Token<USER>): LocaleKey? {
        return session.createYawnCriteria(DbUserTable) { user ->
            addEq(user.token, userToken)
        }.uniqueResult()?.localeKey
    }

    fun findFirstNameCapitalizedByUserToken(session: ReadSession, userToken: Token<USER>): String? {
        return session.createYawnCriteria(DbUserTable) { user ->
            addEq(user.token, userToken)
        }.uniqueResult()?.firstNameCapitalized
    }

    fun findEmailAddressByUserToken(session: ReadSession, userToken: Token<USER>): EmailAddress? {
        return session.createYawnCriteria(DbUserTable) { user ->
            addEq(user.token, userToken)
        }.uniqueResult()?.emailAddress
    }

    fun findFirstNameByUserToken(session: ReadSession, userToken: Token<USER>): String? {
        return session.createYawnCriteria(DbUserTable) { user ->
            addEq(user.token, userToken)
        }.uniqueResult()?.firstName
    }
}
