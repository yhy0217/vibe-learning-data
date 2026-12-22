package com.faire.shipping.backfills.easypost_rates

import com.faire.service.ServiceException
import org.eclipse.jetty.http.HttpStatus
import java.io.IOException
import java.util.concurrent.TimeoutException

internal object BoEasyPostRateFailure {
    const val OK = "ok"
    const val ERROR = "error"
    const val SKIPPED = "skipped"

    fun isTerminal(status: String): Boolean = status == OK || status == SKIPPED

    fun status(throwable: Throwable): String {
        generateSequence(throwable) { it.cause }.forEach { cause ->
            when (cause) {
                is TimeoutException, is IOException -> return ERROR
                is ServiceException -> {
                    val httpStatus = cause.httpStatus.code
                    return if (httpStatus >= 500 || httpStatus == HttpStatus.Code.TOO_MANY_REQUESTS.code) {
                        ERROR
                    } else {
                        SKIPPED
                    }
                }
                is IllegalArgumentException, is IllegalStateException -> return SKIPPED
            }
        }
        return ERROR
    }
}
