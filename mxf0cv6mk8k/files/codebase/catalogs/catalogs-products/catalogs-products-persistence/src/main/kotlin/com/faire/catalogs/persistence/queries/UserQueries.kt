package com.faire.catalogs.persistence.queries

import com.faire.catalogs.persistence.replicated.entities.DbCatalogUser
import com.faire.catalogs.persistence.replicated.entities.DbCatalogUserTable
import com.faire.common.Token
import com.faire.common.TokenType.USER
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.yawn.project.YawnProjections

object UserQueries : EntityWithTokenQueries<DbCatalogUser, USER>(DbCatalogUser::class.java) {
    fun findFullNamesByTokens(
        session: ReadSession,
        userTokens: Set<Token<USER>>,
    ): Map<Token<USER>, String?> {
        if (userTokens.isEmpty()) return mapOf()

        return session.createYawnProjectedCriteria(DbCatalogUserTable) { users ->
            addIn(users.token, userTokens)
            project(YawnProjections.pair(users.token, users.fullName))
        }.list().toMap()
    }
}
