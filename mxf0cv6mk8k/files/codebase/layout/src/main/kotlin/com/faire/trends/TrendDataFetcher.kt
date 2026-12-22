package com.faire.trends

import com.faire.common.Token
import com.faire.common.TokenType.TREND
import com.faire.common.filterNotNullValues
import com.faire.common.mapNotNullValues
import com.faire.common.toToken
import com.faire.core.env.Env
import com.faire.layout.persistence.TrendQueries
import com.faire.persistence.Transactor
import com.faire.proto.data.Image
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class TrendDataFetcher @Inject constructor(
    private val transactor: Transactor,
    private val env: Env,
) {
    fun getTrendsByToken(trendTokens: Collection<Token<TREND>>): Map<Token<TREND>, Trend> {
        val trends = transactor.callReplicaReadOnly { session ->
            TrendQueries.findByTokens(session, trendTokens)
                .associateBy { it.token }
                .mapNotNullValues { (_, dbTrend) ->
                    if (dbTrend.title == null || dbTrend.description == null) return@mapNotNullValues null

                    val image = if (dbTrend.headerImageUrl != null) {
                        Image(
                            url = dbTrend.headerImageUrl,
                            height = dbTrend.headerImageHeight,
                            width = dbTrend.headerImageWidth,
                        )
                    } else {
                        null
                    }

                    Trend(
                        token = dbTrend.token,
                        title = dbTrend.title!!,
                        description = dbTrend.description!!,
                        headerImage = image,
                        productTokens = dbTrend.products.mapNotNull { it.productToken },
                    )
                }
        }

        return trends.ifEmpty {
            mapOf(trendTokens.first() to getFakeTrend(trendTokens.first())).filterNotNullValues()
        }
    }

    private fun getFakeTrend(trendToken: Token<TREND>): Trend? {
        if (!env.isStagingOrPrereleaseOrTest) return null

        return Trend(
            token = trendToken,
            title = "The House Party",
            description = "Restaurants are out. Hosting at home is in, and everyone is invited.",
            headerImage = Image(
                url = "https://cdn.faire.com/fastly/0f8db41de0c55d381b890403f7e0828bfee29e97b6c87b4e0e11f029f3459c9e.jpeg",
            ),
            productTokens = listOf(
                "p_xpdneaquxw".toToken(),
                "p_gpgwf52w83".toToken(),
                "p_j5jabrfr9u".toToken(),
                "p_gku94ab7hf".toToken(),
            ),
        )
    }
}
