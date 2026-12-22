package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.TREND
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

internal object TrendQueries : EntityWithTokenQueries<DbTrend, TREND>(DbTrend::class.java) {
    fun findActiveByToken(session: ReadSession, token: Token<TREND>): DbTrend? {
        return session.createYawnCriteria(DbTrendTable) { trend ->
            addEq(trend.token, token)
            addEq(trend.isActive, true)
        }.uniqueResult()
    }
}
