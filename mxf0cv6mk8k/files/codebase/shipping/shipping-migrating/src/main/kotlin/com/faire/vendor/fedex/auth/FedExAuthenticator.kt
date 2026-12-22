package com.faire.vendor.fedex.auth

import com.faire.api.ApiException.Companion.badRequest
import com.faire.core.time.Clock
import com.faire.proto.fedex.FedExGetTokenResponse
import com.faire.vendor.fedex.api.FedExOAuthTokenApi
import jakarta.inject.Inject
import jakarta.inject.Singleton
import okhttp3.Authenticator
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.Route
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.create

private const val EXTRA_DURATION_MILLIS = 500L

/**
 * FedEx OAuth authenticator
 */
class FedExAuthenticator @Inject internal constructor(
    private val okHttpClient: OkHttpClient,
    private val clock: Clock,
) : Authenticator {
    private lateinit var apiUrl: String
    private lateinit var clientId: String
    private lateinit var clientSecret: String
    private var tokenResponse: FedExGetTokenResponse? = null
    private var lastIssuedAt: Long = 0L

    override fun authenticate(route: Route?, response: Response): Request? {
        if (isTokenExpired(tokenResponse)) {
            tokenResponse = getToken(
                apiUrl = apiUrl,
                clientId = clientId,
                clientSecret = clientSecret,
            )
            lastIssuedAt = clock.currentTimeMillis()
        }
        return response.request.newBuilder()
            .header("Authorization", "Bearer ${tokenResponse?.access_token}")
            .build()
    }

    private fun isTokenExpired(tokenResponse: FedExGetTokenResponse?): Boolean {
        val expiresIn = tokenResponse?.expires_in ?: 0L // in seconds
        val now = clock.currentTimeMillis()
        return now + EXTRA_DURATION_MILLIS > lastIssuedAt + (expiresIn * 1000)
    }

    private fun getToken(
        apiUrl: String,
        clientId: String,
        clientSecret: String,
    ): FedExGetTokenResponse {
        val tokenApi = createTokenApi(
            apiUrl = apiUrl,
        )
        val response = tokenApi
            .getToken(
                clientId = clientId,
                clientSecret = clientSecret,
            )
            .execute()

        val body = response.body() ?: throw badRequest("FedEx Authentication failed")
        return body
    }

    private fun createTokenApi(
        apiUrl: String,
    ): FedExOAuthTokenApi {
        val client = okHttpClient
            .newBuilder()
            .build()
        return Retrofit.Builder()
            .baseUrl(apiUrl)
            .client(client)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create<FedExOAuthTokenApi>()
    }
    /**
     * Factory for [FedExAuthenticator]
     */
    @Singleton
    class Factory @Inject internal constructor(
        private val okHttpClient: OkHttpClient,
        private val clock: Clock,
    ) {
        fun create(
            apiUrl: String,
            clientId: String,
            clientSecret: String,
        ): FedExAuthenticator {
            val fedExAuthenticator = FedExAuthenticator(
                okHttpClient = okHttpClient,
                clock = clock,
            )
            fedExAuthenticator.apiUrl = apiUrl
            fedExAuthenticator.clientId = clientId
            fedExAuthenticator.clientSecret = clientSecret
            return fedExAuthenticator
        }
    }
}
