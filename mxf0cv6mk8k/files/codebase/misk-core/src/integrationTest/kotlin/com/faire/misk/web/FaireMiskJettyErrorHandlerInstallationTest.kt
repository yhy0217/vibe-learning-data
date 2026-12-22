package com.faire.misk.web

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.webserver.RejectedExecutionAwareErrorHandler
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.MiskTestingServiceModule
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.WebServerTestingModule
import misk.web.jetty.JettyService
import org.assertj.core.api.Assertions.assertThat
import org.eclipse.jetty.server.handler.StatisticsHandler
import org.junit.jupiter.api.Test

/**
 * End-to-end guard that the [FaireMiskJettyErrorHandlerModule] override (installed in production by
 * `FaireMiskCommonWebModule`) actually results in a [RejectedExecutionAwareErrorHandler] being
 * registered on misk's running Jetty server. This boots misk's real `JettyService`, which sets the
 * server on the injected [StatisticsHandler] before starting it.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.WEBSERVER)
internal class FaireMiskJettyErrorHandlerInstallationTest {
    @MiskTestModule
    private val module = TestModule()

    // Inject JettyService to ensure the web server has been started by the time the test runs.
    @Inject
    private lateinit var jettyService: JettyService

    @Inject
    private lateinit var statisticsHandler: StatisticsHandler

    @Test
    fun `the RejectedExecutionAwareErrorHandler is installed on the running Jetty server`() {
        assertThat(jettyService.isRunning).isTrue()
        assertThat(statisticsHandler).isInstanceOf(ServerErrorHandlerInstallingStatisticsHandler::class.java)

        val server = requireNotNull(statisticsHandler.server) { "Jetty server was not set on the StatisticsHandler" }
        assertThat(server.getBean(RejectedExecutionAwareErrorHandler::class.java)).isNotNull()
    }

    private class TestModule : KAbstractModule() {
        override fun configure() {
            install(MiskTestingServiceModule())
            // Mirror how FaireMiskCommonWebModule installs the override in production.
            install(
                Modules.override(WebServerTestingModule(WebServerTestingModule.TESTING_WEB_CONFIG))
                    .with(FaireMiskJettyErrorHandlerModule),
            )
        }
    }
}
