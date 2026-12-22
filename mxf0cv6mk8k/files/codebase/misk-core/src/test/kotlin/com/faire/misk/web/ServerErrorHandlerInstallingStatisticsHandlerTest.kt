package com.faire.misk.web

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.webserver.RejectedExecutionAwareErrorHandler
import org.assertj.core.api.Assertions.assertThat
import org.eclipse.jetty.server.Server
import org.eclipse.jetty.server.handler.ErrorHandler
import org.junit.jupiter.api.Test

/**
 * Verifies the hook used to install a [RejectedExecutionAwareErrorHandler] on misk's Jetty server.
 * Misk's `JettyService` sets `statisticsHandler.server` before starting the server, at which point we
 * register our error handler as a Server bean (Jetty resolves it via `Server.getBean(ErrorHandler)`).
 */
@TagProductArea(ProductArea.WEBSERVER)
internal class ServerErrorHandlerInstallingStatisticsHandlerTest {
    @Test
    fun `registers the RejectedExecutionAwareErrorHandler as a server bean`() {
        val server = Server()

        ServerErrorHandlerInstallingStatisticsHandler().server = server

        assertThat(server.getBean(RejectedExecutionAwareErrorHandler::class.java)).isNotNull()
        assertThat(server.getBean(ErrorHandler::class.java))
            .isInstanceOf(RejectedExecutionAwareErrorHandler::class.java)
    }

    @Test
    fun `does not override an error handler that is already present`() {
        val server = Server()
        val existing = ErrorHandler()
        server.errorHandler = existing

        ServerErrorHandlerInstallingStatisticsHandler().server = server

        assertThat(server.getBean(RejectedExecutionAwareErrorHandler::class.java)).isNull()
        assertThat(server.errorHandler).isSameAs(existing)
    }

    @Test
    fun `tolerates a null server`() {
        // Jetty may call setServer(null) during teardown; this must not throw.
        ServerErrorHandlerInstallingStatisticsHandler().server = null
    }
}
