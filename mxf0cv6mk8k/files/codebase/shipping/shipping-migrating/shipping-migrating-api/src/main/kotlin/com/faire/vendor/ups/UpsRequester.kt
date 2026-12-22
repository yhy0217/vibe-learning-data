package com.faire.vendor.ups

import com.faire.core.env.Env
import com.faire.resilience.Resilience
import jakarta.inject.Inject
import org.eclipse.jetty.http.HttpStatus
import retrofit2.Call
import retrofit2.Response

private const val MAX_ATTEMPTS = 5
private const val INITIAL_INTERVAL_MILLIS = 10_000L
private const val MAX_INTERVAL_MILLIS = 60_000L

/**
 * Class to execute API requests for UPS.
 * It handles 429 status code by retrying with an exponential back-off.
 */
class UpsRequester @Inject internal constructor(
    private val resilience: Resilience,
    private val env: Env,
) {
    fun <R> doRequestWithBackoffRetry(
        apiFunction: () -> Call<R>,
    ): Response<R?> {
        val maxAttempts = if (env.isProdOrStagingOrPrerelease) {
            MAX_ATTEMPTS
        } else {
            1
        }

        return resilience.retry(
            maxAttempts = maxAttempts,
            initialIntervalMs = INITIAL_INTERVAL_MILLIS,
            maxIntervalMs = MAX_INTERVAL_MILLIS,
        ).execute(this.javaClass.name) {
            val response = apiFunction().execute()
            if (!response.isSuccessful && response.code() == HttpStatus.TOO_MANY_REQUESTS_429) {
                // TODO(rika): create a better exception
                throw Exception("Retry limit exceeded")
            }
            response
        }
    }
}
