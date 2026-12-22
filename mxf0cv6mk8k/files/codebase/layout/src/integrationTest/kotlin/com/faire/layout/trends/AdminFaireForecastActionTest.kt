package com.faire.layout.trends

import com.faire.common.Token
import com.faire.common.TokenType.FAIRE_FORECAST
import com.faire.common.TokenType.TREND
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea.LAYOUT_SERVICE
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.persistence.DbTrend
import com.faire.layout.users.AdminUserTester
import com.faire.persistence.Transactor
import com.faire.proto.data.CreateOrUpdateFaireForecastRequest
import com.faire.proto.data.FaireForecast
import com.faire.proto.data.ListFaireForecastsRequest
import com.faire.proto.data.RequestPaginationData
import com.faire.proto.data.Trend
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(LAYOUT_SERVICE)
internal class AdminFaireForecastActionTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var dbTrendFactory: DbTrend.Factory

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

    private val adminUserTester by lazy { adminUserTesterFactory.create() }

    @Test
    fun `listForecasts should return empty list when no forecasts exist`() {
        val request = ListFaireForecastsRequest(
            paginationData = RequestPaginationData(pageSize = 25, pageNumber = 1),
        )

        val response = adminUserTester.listForecasts(request)

        assertThat(response.forecasts).isEmpty()
        assertThat(response.paginationData?.pageNumber).isEqualTo(1)
        assertThat(response.paginationData?.pageSize).isEqualTo(25)
    }

    @Test
    fun `createForecast should create and return a forecast`() {
        val request = CreateOrUpdateFaireForecastRequest(
            forecast = FaireForecast(
                edition = "2025",
                title = "Test Forecast",
                forecastDescription = "A test forecast description",
            ),
        )

        val response = adminUserTester.createForecast(request)

        assertThat(response.forecast).isNotNull()
        assertThat(response.forecast!!.title).isEqualTo("Test Forecast")
        assertThat(response.forecast!!.forecastDescription).isEqualTo("A test forecast description")
        assertThat(response.forecast!!.token).isNotNull()
    }

    @Test
    fun `getForecast should return the forecast for valid token`() {
        // First create a forecast
        val createRequest = CreateOrUpdateFaireForecastRequest(
            forecast = FaireForecast(
                edition = "2025",
                title = "Test Forecast",
                forecastDescription = "A test forecast description",
            ),
        )
        val createResponse = adminUserTester.createForecast(createRequest)
        val token = createResponse.forecast!!.token!!.toToken<FAIRE_FORECAST>()

        // Then get the forecast
        val getResponse = adminUserTester.getForecast(token)

        assertThat(getResponse.forecast).isNotNull()
        assertThat(getResponse.forecast!!.token).isEqualTo(createResponse.forecast!!.token)
        assertThat(getResponse.forecast!!.title).isEqualTo("Test Forecast")
        assertThat(getResponse.forecast!!.forecastDescription).isEqualTo("A test forecast description")
    }

    @Test
    fun `updateForecast should update and return the forecast`() {
        // First create a forecast
        val createRequest = CreateOrUpdateFaireForecastRequest(
            forecast = FaireForecast(
                edition = "2025",
                title = "Test Forecast",
                forecastDescription = "Original description",
            ),
        )
        val createResponse = adminUserTester.createForecast(createRequest)
        val token = createResponse.forecast!!.token!!.toToken<FAIRE_FORECAST>()

        // Then update the forecast
        val updateRequest = CreateOrUpdateFaireForecastRequest(
            forecast = FaireForecast(
                edition = "2025",
                title = "Updated Forecast",
                forecastDescription = "Updated description",
            ),
        )
        val updateResponse = adminUserTester.updateForecast(token, updateRequest)

        assertThat(updateResponse.forecast).isNotNull()
        assertThat(updateResponse.forecast!!.token).isEqualTo(createResponse.forecast!!.token)
        assertThat(updateResponse.forecast!!.title).isEqualTo("Updated Forecast")
        assertThat(updateResponse.forecast!!.forecastDescription).isEqualTo("Updated description")
    }

    @Test
    fun `updateForecast should update the trends in the forecast`() {
        // Create test trends
        val trend1Token = transactor.callPrimary { session ->
            val token = Token.generate<TREND>()
            dbTrendFactory.create(
                session = session,
                token = token,
                title = "Original Trend 1",
                description = "First trend description",
                isActive = true,
            )
            token
        }

        val trend2Token = transactor.callPrimary { session ->
            val token = Token.generate<TREND>()
            dbTrendFactory.create(
                session = session,
                token = token,
                title = "Original Trend 2",
                description = "Second trend description",
                isActive = true,
            )
            token
        }

        val trend3Token = transactor.callPrimary { session ->
            val token = Token.generate<TREND>()
            dbTrendFactory.create(
                session = session,
                token = token,
                title = "New Trend 3",
                description = "Third trend description",
                isActive = true,
            )
            token
        }

        // Create forecast with initial trends
        val createRequest = CreateOrUpdateFaireForecastRequest(
            forecast = FaireForecast(
                edition = "2025",
                title = "Test Forecast with Trends",
                forecastDescription = "A test forecast with trends",
                trends = listOf(
                    Trend(token = trend1Token.id),
                    Trend(token = trend2Token.id),
                ),
            ),
        )
        val createResponse = adminUserTester.createForecast(createRequest)
        val forecastToken = createResponse.forecast!!.token!!.toToken<FAIRE_FORECAST>()

        // Update forecast with different trends
        val updateRequest = CreateOrUpdateFaireForecastRequest(
            forecast = FaireForecast(
                edition = "2025",
                title = "Updated Forecast with New Trends",
                forecastDescription = "Updated forecast description",
                trends = listOf(
                    Trend(token = trend2Token.id),
                    Trend(token = trend3Token.id),
                ),
            ),
        )
        val updateResponse = adminUserTester.updateForecast(forecastToken, updateRequest)

        with(updateResponse.forecast!!) {
            assertThat(token).isEqualTo(createResponse.forecast!!.token)
            assertThat(title).isEqualTo("Updated Forecast with New Trends")
            assertThat(forecastDescription).isEqualTo("Updated forecast description")
            assertThat(trends.map { it.title }).containsExactly("Original Trend 2", "New Trend 3")
            assertThat(trends.map { it.token }).containsExactly(trend2Token.id, trend3Token.id)
        }
    }

    @Test
    fun `updateForecast should update the edition in the forecast`() {
        // Create test trends
        val trend1Token = transactor.callPrimary { session ->
            val token = Token.generate<TREND>()
            dbTrendFactory.create(
                session = session,
                token = token,
                title = "Original Trend 1",
                description = "First trend description",
                isActive = true,
            )
            token
        }

        // Create forecast with initial trends
        val createRequest = CreateOrUpdateFaireForecastRequest(
            forecast = FaireForecast(
                edition = "2025",
                title = "Test Forecast with Trends",
                forecastDescription = "A test forecast with trends",
                trends = listOf(Trend(token = trend1Token.id)),
            ),
        )
        val createResponse = adminUserTester.createForecast(createRequest)
        val forecastToken = createResponse.forecast!!.token!!.toToken<FAIRE_FORECAST>()

        // Update forecast with different trends
        val updateRequest = CreateOrUpdateFaireForecastRequest(
            forecast = FaireForecast(
                edition = "2026", // New edition
            ),
        )
        val updateResponse = adminUserTester.updateForecast(forecastToken, updateRequest)

        assertThat(updateResponse.forecast!!.edition).isEqualTo("2026")
    }

    @Test
    fun `listForecasts should return created forecasts`() {
        // Create a couple of forecasts
        val createRequest1 = CreateOrUpdateFaireForecastRequest(
            forecast = FaireForecast(
                edition = "2025",
                title = "Forecast 1",
                forecastDescription = "Updated description",
            ),
        )
        val createRequest2 = CreateOrUpdateFaireForecastRequest(
            forecast = FaireForecast(
                edition = "2026",
                title = "Forecast 2",
                forecastDescription = "Updated description",
            ),
        )
        adminUserTester.createForecast(createRequest1)
        adminUserTester.createForecast(createRequest2)

        // List forecasts
        val listRequest = ListFaireForecastsRequest(
            paginationData = RequestPaginationData(pageSize = 25, pageNumber = 1),
        )
        val listResponse = adminUserTester.listForecasts(listRequest)

        assertThat(listResponse.forecasts.map { it.title }).containsExactlyInAnyOrder("Forecast 1", "Forecast 2")
    }

    @Test
    fun `deleteForecast will delete forecast`() {
        // First create a forecast
        val createRequest = CreateOrUpdateFaireForecastRequest(
            forecast = FaireForecast(
                edition = "2025",
                title = "Test Forecast",
                forecastDescription = "A test forecast description",
            ),
        )
        val createResponse = adminUserTester.createForecast(createRequest)
        val token = createResponse.forecast!!.token!!.toToken<FAIRE_FORECAST>()

        // Then get the forecast
        val getResponse = adminUserTester.getForecast(token)

        assertThat(getResponse.forecast).isNotNull()
        assertThat(getResponse.forecast!!.token).isEqualTo(createResponse.forecast!!.token)
        assertThat(getResponse.forecast!!.title).isEqualTo("Test Forecast")
        assertThat(getResponse.forecast!!.forecastDescription).isEqualTo("A test forecast description")

        val deleteResponse = adminUserTester.deleteForecast(token)

        assertThat(deleteResponse.isSuccess).isTrue()
        assertThat(adminUserTester.getForecast(token).forecast).isNull()
    }
}
