package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.FAIRE_FORECAST
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

internal object FaireForecastQueries : EntityWithTokenQueries<DbFaireForecast, FAIRE_FORECAST>(DbFaireForecast::class.java) {
    fun singleByEdition(session: ReadSession, edition: String): DbFaireForecast? {
        return session.createYawnCriteria(DbFaireForecastTable) { faireForecasts ->
            addEq(faireForecasts.edition, edition)
            addEq(faireForecasts.deleted, false)
        }.uniqueResult()
    }

    fun findActiveByToken(session: ReadSession, token: Token<FAIRE_FORECAST>): DbFaireForecast? {
        return session.createYawnCriteria(DbFaireForecastTable) { faireForecasts ->
            addEq(faireForecasts.token, token)
            addEq(faireForecasts.deleted, false)
        }.uniqueResult()
    }
}
