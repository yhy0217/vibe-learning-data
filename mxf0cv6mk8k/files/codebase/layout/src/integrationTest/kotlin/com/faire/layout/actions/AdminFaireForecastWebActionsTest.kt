package com.faire.layout.actions

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.actions.trends.AdminFaireForecastAction
import com.faire.misk.web.WebActionHandlerTester
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.mediatype.MediaTypes.APPLICATION_PROTOBUF
import okhttp3.Headers
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import java.lang.reflect.Method
import kotlin.reflect.jvm.javaMethod

@MiskTest(startService = true)
@TagProductArea(ProductArea.TRENDS)
internal class AdminFaireForecastWebActionsTest {
    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(TestLayoutAppModule())
            install(WebActionHandlerTester.Module)
        }
    }

    @Inject
    private lateinit var webActionHandlerTester: WebActionHandlerTester

    @ParameterizedTest(name = "{0} {1}")
    @MethodSource("apiMethods")
    fun `API methods should go to the correct handlers`(
        method: String,
        path: String,
        handler: Method,
    ) {
        assertThat(webActionHandlerTester.handlerFor(method, path)).isEqualTo(handler)
    }

    @ParameterizedTest(name = "{0} {1}")
    @MethodSource("apiMethods")
    fun `API methods support protobuf response type`(
        method: String,
        path: String,
        handler: Method,
    ) {
        val headers = Headers.headersOf(
            "Accept",
            APPLICATION_PROTOBUF,
        )
        assertThat(webActionHandlerTester.handlerFor(method, path, headers)).isEqualTo(handler)
    }

    companion object {
        @JvmStatic
        fun apiMethods(): List<Array<Any?>> {
            return listOf(
                arrayOf(
                    "POST",
                    "/api/admin/faire-forecasts/list",
                    AdminFaireForecastAction::listForecasts.javaMethod!!,
                ),
                arrayOf(
                    "POST",
                    "/api/admin/faire-forecasts",
                    AdminFaireForecastAction::createForecast.javaMethod!!,
                ),
                arrayOf(
                    "GET",
                    "/api/admin/faire-forecasts/{token}",
                    AdminFaireForecastAction::getForecast.javaMethod!!,
                ),
                arrayOf(
                    "POST",
                    "/api/admin/faire-forecasts/{token}",
                    AdminFaireForecastAction::updateForecast.javaMethod!!,
                ),
            )
        }
    }
}
