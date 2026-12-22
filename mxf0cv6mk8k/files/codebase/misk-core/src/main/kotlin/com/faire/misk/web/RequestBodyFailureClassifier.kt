package com.faire.misk.web

import com.google.common.base.Throwables
import org.eclipse.jetty.io.QuietException

internal enum class RequestBodyFailure {
    PEER_DISCONNECTED,
    DECODE_FAILED,
}

internal object RequestBodyFailureClassifier {
    fun classify(throwable: Throwable): RequestBodyFailure =
        if (Throwables.getCausalChain(throwable).any { it is QuietException }) {
            RequestBodyFailure.PEER_DISCONNECTED
        } else {
            RequestBodyFailure.DECODE_FAILED
        }
}
