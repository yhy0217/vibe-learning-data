package com.faire.layout.actions

import com.faire.common.Token
import com.faire.common.TokenType.TREND
import com.faire.common.mapToSet
import com.faire.core.env.Env
import com.faire.core.env.FakeEnv
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.persistence.DbTrend
import com.faire.layout.users.RetailerUserTester
import com.faire.persistence.Transactor
import com.faire.proto.data.GetTrendStatsResponse
import com.faire.proto.data.TrendStat
import com.faire.proto.data.TrendStat.Direction
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.ObjectAssert
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.TRENDS)
internal class TrendsActionTest {
    @MiskTestModule
    private val module = TestLayoutAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var env: FakeEnv

    @Inject
    private lateinit var dbTrendFactory: DbTrend.Factory

    private lateinit var retailer: RetailerUserTester

    @BeforeEach
    fun setup() {
        retailer = retailerUserTesterFactory.create()
    }

    @Test
    fun `can get stubbed trend stats on non-production environments`() {
        val environments = listOf(Env.STAGING2, Env.PRERELEASE, Env.TEST)
        for (environment in environments) {
            println(environment)
            env.of(environment) {
                assertThat(retailer.getTrendStats(Token.generate())).isFakeTrendStats()
            }
        }

        env.of("production") {
            with(retailer.getTrendStats(Token.generate())) {
                assertThat(stats).isEmpty()
                assertThat(statsSource).isNull()
            }
        }
    }

    @Test
    fun `can get stored trend stats`() {
        val trendToken = Token.generate<TREND>()
        transactor.callPrimary { session ->
            dbTrendFactory.create(
                session = session,
                token = trendToken,
                stats = listOf(
                    TrendStat(bigNumber = "25%", direction = Direction.DOWN, description = "Churn"),
                ),
                statsSource = "Faire",
            )
        }

        with(retailer.getTrendStats(trendToken)) {
            val stat = stats.single()
            assertThat(stat.bigNumber).isEqualTo("25%")
            assertThat(stat.direction).isEqualTo(Direction.DOWN)
            assertThat(stat.description).isEqualTo("Churn")

            assertThat(statsSource).isEqualTo("Faire")
        }
    }
}
private fun ObjectAssert<GetTrendStatsResponse>.isFakeTrendStats() {
    satisfies { response ->
        assertThat(response.statsSource).isEqualTo("Retailer searches on Faire.com")
        assertThat(response.stats.map { it.bigNumber }).containsExactly("230%", "192%", "75%")
        assertThat(response.stats.map { it.description })
            .containsExactly("Fondue", "Martini glasses", "Cake trays")
        assertThat(response.stats.mapToSet { it.direction }).containsExactly(Direction.UP)
    }
}
