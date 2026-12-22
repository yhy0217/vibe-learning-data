package com.faire.layout.services

import com.faire.api.ApiException.Companion.badRequest
import com.faire.common.Token
import com.faire.common.TokenType.FAIRE_FORECAST
import com.faire.common.TokenType.TREND
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.layout.persistence.DbFaireForecast
import com.faire.layout.persistence.DbFaireForecastTrend
import com.faire.layout.persistence.DbTrend
import com.faire.layout.persistence.FaireForecastQueries
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.proto.data.CreateOrUpdateFaireForecastRequest
import com.faire.proto.data.FaireForecast
import com.faire.proto.data.Trend
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class FaireForecastManager @Inject constructor(
    private val transactor: Transactor,
    private val faireForecastFactory: DbFaireForecast.Factory,
    private val faireForecastTrendFactory: DbFaireForecastTrend.Factory,
    private val wireAdapter: WireAdapter,
) {
    fun createForecast(request: CreateOrUpdateFaireForecastRequest): FaireForecast {
        val forecastProto = checkNotNull(request.forecast) { "Forecast is required" }

        return transactor.callPrimary { session ->
            val token = Token.generate<FAIRE_FORECAST>()
            val title = checkNotNull(forecastProto.title) { "Forecast title is required" }
            val edition = checkNotNull(forecastProto.edition) { "Forecast edition is required" }

            if (FaireForecastQueries.singleByEdition(session, forecastProto.edition!!) != null) {
                throw badRequest("A forecast with ${forecastProto.edition} already exists.")
            }

            val trends = resolveTrends(session, forecastProto.trends)

            val forecastId = faireForecastFactory.create(
                session = session,
                token = token,
                title = title,
                edition = edition,
                forecastDescription = forecastProto.forecastDescription,
                forecastBody = forecastProto.forecastBody,
                trends = trends,
            )

            val savedForecast = checkNotNull(session.get(DbFaireForecast::class.java, forecastId)) {
                "Failed to retrieve created forecast"
            }

            wireAdapter.toWire(savedForecast)
        }
    }

    fun updateForecast(
        token: Token<FAIRE_FORECAST>,
        request: CreateOrUpdateFaireForecastRequest,
    ): FaireForecast {
        val forecastProto = checkNotNull(request.forecast) { "Forecast is required" }
        checkNotNull(forecastProto.edition) { "Forecast edition is required" }

        return transactor.callPrimary { session ->
            val existingForecast = FaireForecastQueries.findByToken(session, token)
            val existingForecastByEdition = FaireForecastQueries.singleByEdition(session, forecastProto.edition!!)

            if (existingForecastByEdition != null && existingForecastByEdition != existingForecast) {
                throw badRequest("A forecast with ${forecastProto.edition} already exists.")
            }

            forecastProto.title?.let { existingForecast.title = it }
            forecastProto.edition?.let { existingForecast.edition = it }
            forecastProto.forecastDescription?.let { existingForecast.forecastDescription = it }
            forecastProto.forecastBody?.let { existingForecast.forecastBody = it }

            if (forecastProto.trends.isNotEmpty()) {
                existingForecast.faireForecastTrends.forEach { it.deleted = true }
                session.update(existingForecast)
                session.flush()

                val trends = resolveTrends(session, forecastProto.trends)
                val forecastTrends = mutableListOf<DbFaireForecastTrend>()
                for ((order, trend) in trends.withIndex()) {
                    forecastTrends.add(faireForecastTrendFactory.create(session, existingForecast, trend, order))
                }
                existingForecast.faireForecastTrends = forecastTrends
            }

            session.update(existingForecast)
            wireAdapter.toWire(existingForecast)
        }
    }

    fun deleteForecast(
        token: Token<FAIRE_FORECAST>,
    ): Boolean {
        return transactor.callPrimary { session ->
            val existingForecast = FaireForecastQueries.findActiveByToken(session, token) ?: return@callPrimary false
            existingForecast.faireForecastTrends.forEach { it.deleted = true }
            existingForecast.deleted = true
            session.update(existingForecast)

            return@callPrimary true
        }
    }

    private fun resolveTrends(session: WriteSession, trendProtos: List<Trend>): List<DbTrend> {
        return trendProtos.mapNotNull { trendProto ->
            trendProto.token?.let { tokenString ->
                val trendToken = tokenString.toToken<TREND>()
                session.getByToken(DbTrend::class, trendToken)
            }
        }
    }
}
