package com.faire.misk.web

import com.faire.core.misk.inject.KAbstractModule
import com.faire.webserver.RejectedExecutionAwareErrorHandler
import com.google.inject.Provides
import jakarta.inject.Singleton
import org.eclipse.jetty.server.Server
import org.eclipse.jetty.server.handler.ErrorHandler
import org.eclipse.jetty.server.handler.StatisticsHandler

/**
 * Installs a [RejectedExecutionAwareErrorHandler] on misk's Jetty [Server] so that a request rejected
 * because the worker thread pool was full (before it reached servlet handling) is rendered as a
 * retryable 503 instead of a generic 500.
 *
 * Misk's `JettyService` creates the [Server] privately and never sets a Jetty [ErrorHandler], and its
 * `ServletContextHandler` has none either, so Jetty falls back to `Server.getBean(ErrorHandler::class)`.
 * There is no direct hook to the [Server], but `JettyService` does set `statisticsHandler.server`
 * before calling `server.start()`; we override the injected [StatisticsHandler] to register our handler
 * as a Server bean at that point. This is tied to misk's `JettyService` behavior (see the misk version
 * pinned in `MODULE.bazel`).
 *
 * See [com.faire.webserver.ThreadPoolRejectionStatusResolver] for the invariant that makes the remap
 * safe (only pre-servlet rejections reach the Jetty error handler).
 */
internal object FaireMiskJettyErrorHandlerModule : KAbstractModule() {
    override fun configure() = Unit

    @Provides
    @Singleton
    fun provideStatisticsHandler(): StatisticsHandler = ServerErrorHandlerInstallingStatisticsHandler()
}

internal class ServerErrorHandlerInstallingStatisticsHandler : StatisticsHandler() {
    override fun setServer(server: Server?) {
        if (server != null && server.getBean(ErrorHandler::class.java) == null) {
            server.addBean(RejectedExecutionAwareErrorHandler())
        }
        super.setServer(server)
    }
}
