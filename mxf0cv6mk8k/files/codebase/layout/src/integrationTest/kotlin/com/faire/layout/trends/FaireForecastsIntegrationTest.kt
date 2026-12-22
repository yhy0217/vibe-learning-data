package com.faire.layout.trends

import com.faire.common.Token
import com.faire.common.TokenType.FAIRE_FORECAST
import com.faire.common.TokenType.TREND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea.LAYOUT_SERVICE
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.persistence.DbFaireForecast
import com.faire.layout.persistence.DbTrend
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(LAYOUT_SERVICE)
internal class FaireForecastsIntegrationTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var dbTrendFactory: DbTrend.Factory

    @Inject
    private lateinit var dbFaireForecastFactory: DbFaireForecast.Factory

    @Test
    fun `create faire forecast with trends persists correctly in database`() {
        val forecastToken = Token.generate<FAIRE_FORECAST>()
        val trendToken = Token.generate<TREND>()

        val trendId = createTrend(trendToken)
        val createdForecastId = transactor.callPrimary { session ->
            val trend = session.get(DbTrend::class.java, trendId)!!

            createFaireForecastWithTrends(session, forecastToken, listOf(trend))
        }

        // Fetch the forecast from database using the returned ID
        transactor.callReplicaReadOnly { session ->
            val retrievedForecast = session.get(DbFaireForecast::class.java, createdForecastId)

            // Assert main forecast properties
            assertThat(retrievedForecast).isNotNull()
            assertThat(retrievedForecast!!.token).isEqualTo(forecastToken)
            assertThat(retrievedForecast.title).isEqualTo("Test Forecast")
            assertThat(retrievedForecast.edition).isEqualTo("2025")
            assertThat(retrievedForecast.forecastDescription).isEqualTo("The latest in Faire Trends")
            assertThat(retrievedForecast.forecastBody).isEqualTo("Lorem Lipsum")

            // Assert forecast trends are persisted
            assertThat(retrievedForecast.faireForecastTrends).hasSize(1)
            val forecastTrend = retrievedForecast.faireForecastTrends[0]
            assertThat(forecastTrend.trend.token).isEqualTo(trendToken)
            assertThat(forecastTrend.orderIndex).isEqualTo(0)

            // Assert the trend properties through the relationship
            assertThat(retrievedForecast.trends).hasSize(1)
            val associatedTrend = retrievedForecast.trends[0]
            assertThat(associatedTrend.token).isEqualTo(trendToken)
            assertThat(associatedTrend.title).isEqualTo("Test Trend Title")
            assertThat(associatedTrend.description).isEqualTo("This is a detailed description of the test trend")
        }
    }

    @Test
    fun `create faire forecast with multiple trends preserves order`() {
        val forecastToken = Token.generate<FAIRE_FORECAST>()
        val trend1Token = Token.generate<TREND>()
        val trend2Token = Token.generate<TREND>()

        val trend1Id = createTrend(trend1Token)
        val trend2Id = createTrend(trend2Token)

        val createdForecastId = transactor.callPrimary { session ->
            val trends = listOf(
                session.get(DbTrend::class.java, trend1Id)!!,
                session.get(DbTrend::class.java, trend2Id)!!,
            )
            createFaireForecastWithTrends(session, forecastToken, trends)
        }

        transactor.callReplicaReadOnly { session ->
            val retrievedForecast = session.get(DbFaireForecast::class.java, createdForecastId)

            assertThat(retrievedForecast).isNotNull()
            assertThat(retrievedForecast!!.faireForecastTrends).hasSize(2)

            val sortedForecastTrends = retrievedForecast.faireForecastTrends.sortedBy { it.orderIndex }
            assertThat(sortedForecastTrends[0].trend.token).isEqualTo(trend1Token)
            assertThat(sortedForecastTrends[0].orderIndex).isEqualTo(0)
            assertThat(sortedForecastTrends[1].trend.token).isEqualTo(trend2Token)
            assertThat(sortedForecastTrends[1].orderIndex).isEqualTo(1)
        }
    }

    @Test
    fun `deleting faire forecast trends removes it`() {
        val forecastToken = Token.generate<FAIRE_FORECAST>()
        val trend1Token = Token.generate<TREND>()
        val trend2Token = Token.generate<TREND>()

        val trend1Id = createTrend(trend1Token)
        val trend2Id = createTrend(trend2Token)

        val createdForecastId = transactor.callPrimary { session ->
            val trends = listOf(
                session.get(DbTrend::class.java, trend1Id)!!,
                session.get(DbTrend::class.java, trend2Id)!!,
            )
            createFaireForecastWithTrends(session, forecastToken, trends)
        }

        transactor.callPrimary { session ->
            val retrievedForecast = session.get(DbFaireForecast::class.java, createdForecastId)

            assertThat(retrievedForecast).isNotNull()
            assertThat(retrievedForecast!!.faireForecastTrends).hasSize(2)
            val trendToDelete = retrievedForecast.faireForecastTrends.first()
            trendToDelete.deleted = true
            session.update(trendToDelete)
        }

        transactor.callPrimaryReadOnly { session ->
            val retrievedForecast = session.get(DbFaireForecast::class.java, createdForecastId)

            assertThat(retrievedForecast).isNotNull()
            assertThat(retrievedForecast!!.faireForecastTrends).hasSize(1)
            val remainingTrend = retrievedForecast.faireForecastTrends.first()
            assertThat(remainingTrend.trend.id).isEqualTo(trend2Id)
        }
    }

    private fun createFaireForecastWithTrends(
        session: WriteSession,
        forecastToken: Token<FAIRE_FORECAST>,
        trends: List<DbTrend>,
    ): Id<DbFaireForecast> {
        return dbFaireForecastFactory.create(
            session = session,
            token = forecastToken,
            title = "Test Forecast",
            edition = "2025",
            forecastDescription = "The latest in Faire Trends",
            forecastBody = "Lorem Lipsum",
            trends = trends,
        )
    }

    private fun createTrend(trendToken: Token<TREND>): Id<DbTrend> {
        return transactor.callPrimary { session ->
            dbTrendFactory.create(
                session = session,
                token = trendToken,
                title = "Test Trend Title",
                description = "This is a detailed description of the test trend",
                headerImageUrl = "https://example.com/header.jpg",
                headerImageWidth = 1200L,
                headerImageHeight = 600L,
                imageCaption = "Header image showing the latest trend",
                descriptionTitle = "Description Section",
                descriptionBody = "This detailed body text explains the significance and impact of this emerging trend in the marketplace.",
                headlineDataTitle = "Key Data Points",
                headlineDataBody = "These statistics demonstrate the measurable impact and growth potential of this trend across various market segments.",
                statsSource = "Market Research Institute, Industry Analytics Report 2024",
                isActive = true,
            )
        }
    }
}
