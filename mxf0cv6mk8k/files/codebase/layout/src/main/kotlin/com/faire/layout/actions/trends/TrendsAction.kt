package com.faire.layout.actions.trends

import com.faire.api.ApiException.Companion.notFound
import com.faire.common.Token
import com.faire.common.TokenType.TREND
import com.faire.core.cache.WireAdapter
import com.faire.core.env.Env
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.layout.persistence.TrendQueries
import com.faire.persistence.Transactor
import com.faire.proto.data.GetTrendStatsResponse
import com.faire.proto.data.TrendStat
import com.faire.proto.data.TrendStat.Direction
import com.faire.proto.data.UserRole
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.PathParam
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.TRENDS)
@OpenForTesting
internal class TrendsAction @Inject constructor(
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
    private val env: Env,
    private val sessionDataProvider: SessionDataProvider,
) : WebAction {
    /**
     * This API fetches the stats for a trend, as needed by a client-driven component on the trend details page.
     *
     * Note that this API allows _all_ roles to access it. This is intentional, as we surface the trend details page to logged out users,
     * retailers, brands, and there's no reason an admin couldn't see it either.
     */
    @Get("/api/trends/{trendToken}/stats")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.ALL])
    fun getTrend(@PathParam("trendToken") trendToken: Token<TREND>): GetTrendStatsResponse {
        sessionDataProvider.get() ?: throw notFound()

        val trend = transactor.callReplicaReadOnly { session ->
            val dbTrend = TrendQueries.findByTokenOrNull(session, trendToken)

            dbTrend?.let { wireAdapter.toWire(it) }
        }

        if (trend == null && env.isStagingOrPrereleaseOrTest) {
            return GetTrendStatsResponse(
                stats = listOf(
                    TrendStat(bigNumber = "230%", direction = Direction.UP, description = "Fondue"),
                    TrendStat(bigNumber = "192%", direction = Direction.UP, description = "Martini glasses"),
                    TrendStat(bigNumber = "75%", direction = Direction.UP, description = "Cake trays"),
                ),
                statsSource = "Retailer searches on Faire.com",
            )
        }

        return GetTrendStatsResponse(stats = trend?.stats ?: listOf(), statsSource = trend?.statsSource)
    }
}
