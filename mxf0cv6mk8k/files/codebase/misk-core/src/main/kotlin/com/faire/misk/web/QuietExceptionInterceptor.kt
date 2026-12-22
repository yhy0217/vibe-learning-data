package com.faire.misk.web

import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.Action
import misk.web.NetworkChain
import misk.web.NetworkInterceptor
import org.eclipse.jetty.io.QuietException

/**
 * An interceptor that silences any exception caused by [QuietException] which is designed to be quiet by Jetty.
 *
 * The most common case is `IOException` caused by clients closing connections. Note that we do NOT silence all
 * `IOException` because it may arise from other scenarios. This is different from the otherwise similar
 * [com.faire.webserver.ServletIOException] setup in the monolith, which is only raised during socket IO.
 *
 * This is a [NetworkInterceptor] instead of a [misk.web.exceptions.ExceptionMapper] because the latter only allows
 * mapping by class hierarchy but not causal chain.
 */
internal object QuietExceptionInterceptor : NetworkInterceptor {
    override fun intercept(chain: NetworkChain) {
        try {
            chain.proceed(chain.httpCall)
        } catch (th: Throwable) {
            var t: Throwable? = th
            while (t != null) {
                if (t is QuietException) return
                t = t.cause
            }
            throw th
        }
    }

    @Singleton
    internal class Factory @Inject constructor() : NetworkInterceptor.Factory {
        override fun create(action: Action): QuietExceptionInterceptor = QuietExceptionInterceptor
    }
}
