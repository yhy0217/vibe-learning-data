package com.faire.catalogs.persistence.queries

import com.faire.catalogs.persistence.replicated.entities.DbCatalogAccountUser
import com.faire.catalogs.persistence.replicated.entities.DbCatalogAccountUserTable
import com.faire.common.Token
import com.faire.common.TokenType.ACCOUNT_USER
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.USER
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.users.AccountUserStatus

object CatalogAccountUserQueries :
    EntityWithTokenQueries<DbCatalogAccountUser, ACCOUNT_USER>(DbCatalogAccountUser::class.java) {
    fun findActiveUserTokensByBrandToken(session: ReadSession, brandToken: Token<BRAND>): Set<Token<USER>> {
        return session.createYawnProjectedCriteria(DbCatalogAccountUserTable) { accountUsers ->
            addEq(accountUsers.brandToken, brandToken)
            addEq(accountUsers.status, AccountUserStatus.ACTIVE)
            addIsNotNull(accountUsers.userToken)
            project(accountUsers.userToken)
        }.set().filterNotNullTo(mutableSetOf())
    }
}
