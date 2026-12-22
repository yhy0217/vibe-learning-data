package com.faire.trends

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TREND
import com.faire.core.env.Env
import com.faire.core.env.FakeEnv
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.persistence.DbTrend
import com.faire.layout.persistence.TrendQueries
import com.faire.persistence.Transactor
import com.faire.proto.data.Image
import com.faire.proto.data.TrendProduct
import com.faire.trends.producers.TrendProducer
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.ObjectAssert
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.TRENDS)
internal class TrendProducerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var trendProducer: TrendProducer

    @Inject
    private lateinit var env: FakeEnv

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var dbTrendFactory: DbTrend.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Test
    fun `returns an empty map on production when no real trends exist`() {
        env.of("production") {
            assertThat(produceTrends()).isEmpty()
        }
    }

    @Test
    fun `returns test data on staging, prerelease, and tests when no real trends exist`() {
        val environments = listOf(Env.TEST, Env.STAGING2, Env.PRERELEASE)

        for (environment in environments) {
            env.of(environment) {
                assertThat(produceTrends().values.single()).isFakeTrend()
            }
        }
    }

    @Test
    fun `returns trends by token`() {
        val brand = testSetupHelper.createBrand()
        val housePartyProducts = List(3) { testSetupHelper.createProductForBrand(brand.token) }
        val houseParty = createTrend(
            title = "The House Party",
            description = "Restaurants are out. Hosting at home is in, and everyone is invited.",
            productTokens = housePartyProducts.map { it.token },
            headerImage = Image(url = "fakeUrl", height = 100L, width = 100L),
        )

        val theGreatIndoorsProducts = List(3) { testSetupHelper.createProductForBrand(brand.token) }
        val theGreatIndoors = createTrend(
            title = "The Great Indoors",
            description = "Find joy in the quiet, together. Reconnect with yourself and each other.",
            productTokens = theGreatIndoorsProducts.map { it.token },
            headerImage = Image(url = "fakeUrl2", height = 200L, width = 200L),
        )

        val producedTrends = produceTrends(listOf(houseParty.token, theGreatIndoors.token))
        assertThat(producedTrends).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                houseParty.token to houseParty,
                theGreatIndoors.token to theGreatIndoors,
            ),
        )
    }

    private fun createTrend(
        title: String,
        description: String,
        productTokens: List<Token<PRODUCT>>,
        headerImage: Image,
    ): Trend {
        val trendToken = Token.generate<TREND>()

        transactor.callPrimary { session ->
            dbTrendFactory.create(
                session = session,
                token = trendToken,
                title = title,
                description = description,
                products = productTokens.map { TrendProduct(productToken = it.id) },
                headerImageUrl = headerImage.url,
                headerImageHeight = headerImage.height,
                headerImageWidth = headerImage.width,
            )
        }

        return transactor.callPrimaryReadOnly { session -> TrendQueries.findByToken(session, trendToken).toTrend() }
    }

    private fun produceTrends(trendTokens: List<Token<TREND>> = listOf(Token.generate())): Map<Token<TREND>, Trend> {
        return trendProducer.produces(trendTokens)
    }
}

private fun ObjectAssert<Trend>.isFakeTrend() {
    satisfies { trend ->
        with(trend) {
            assertThat(token).isNotNull()
            assertThat(title).isEqualTo("The House Party")
            assertThat(description).isEqualTo("Restaurants are out. Hosting at home is in, and everyone is invited.")
            assertThat(headerImage?.url).isEqualTo("https://cdn.faire.com/fastly/0f8db41de0c55d381b890403f7e0828bfee29e97b6c87b4e0e11f029f3459c9e.jpeg")
        }
    }
}

private fun DbTrend.toTrend(): Trend {
    return Trend(
        token = token,
        title = title!!,
        description = description!!,
        headerImage = Image(
            url = headerImageUrl!!,
            height = headerImageHeight!!,
            width = headerImageWidth!!,
        ),
        productTokens = products.map { it.productToken!! },
    )
}
