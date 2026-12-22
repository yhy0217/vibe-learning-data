package com.faire.vendor.ups.auth

import com.faire.core.http.addCredentials
import com.faire.core.time.Clock
import com.faire.proto.ups.UpsGetTokenResponse
import com.faire.vendor.ups.UpsRequester
import com.faire.vendor.ups.api.UpsOAuthTokenApi
import jakarta.inject.Inject
import jakarta.inject.Singleton
import okhttp3.Authenticator
import okhttp3.Credentials
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.Route
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.create

private const val EXTRA_DURATION_MILLIS = 500L

/**
 * Client Credentials OAuth authenticator for UPS
 */
class UpsAuthenticator @Inject internal constructor(
    private val okHttpClient: OkHttpClient,
    private val clock: Clock,
    private val upsRequester: UpsRequester,
) : Authenticator {
    private lateinit var apiUrl: String
    private lateinit var clientId: String
    private lateinit var clientSecret: String
    private var tokenResponse: UpsGetTokenResponse? = null

    override fun authenticate(route: Route?, response: Response): Request {
        if (isTokenExpired(tokenResponse)) {
            tokenResponse = getToken(
                apiUrl = apiUrl,
                clientId = clientId,
                clientSecret = clientSecret,
            )
        }
        return response.request.newBuilder()
            .header("Authorization", "Bearer ${tokenResponse?.access_token}")
            .build()
    }

    private fun isTokenExpired(tokenResponse: UpsGetTokenResponse?): Boolean {
        val issuedAt = tokenResponse?.issued_at?.toLong() ?: 0L
        val expiresIn = tokenResponse?.expires_in?.toLong() ?: 0L
        val now = clock.currentTimeMillis()
        return now + EXTRA_DURATION_MILLIS > issuedAt + expiresIn
    }

    private fun getToken(
        apiUrl: String,
        clientId: String,
        clientSecret: String,
    ): UpsGetTokenResponse? {
        val tokenApi = createTokenApi(
            apiUrl = apiUrl,
            clientId = clientId,
            clientSecret = clientSecret,
        )
        val response = upsRequester.doRequestWithBackoffRetry {
            tokenApi.getToken()
        }
        return response.body()
    }

    private fun createTokenApi(
        apiUrl: String,
        clientId: String,
        clientSecret: String,
    ): UpsOAuthTokenApi {
        val client = okHttpClient
            .newBuilder()
            .addCredentials("Authorization", Credentials.basic(clientId, clientSecret))
            .build()

        return Retrofit.Builder()
            .baseUrl(apiUrl)
            .client(client)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create<UpsOAuthTokenApi>()
    }

    /**
     * Factory for [UpsAuthenticator]
     */
    @Singleton
    class Factory @Inject internal constructor(
        private val okHttpClient: OkHttpClient,
        private val clock: Clock,
        private val upsRequester: UpsRequester,
    ) {
        fun create(
            apiUrl: String,
            clientId: String,
            clientSecret: String,
        ): UpsAuthenticator {
            val upsAuthenticator = UpsAuthenticator(
                okHttpClient = okHttpClient,
                clock = clock,
                upsRequester = upsRequester,
            )
            upsAuthenticator.apiUrl = apiUrl
            upsAuthenticator.clientId = clientId
            upsAuthenticator.clientSecret = clientSecret
            return upsAuthenticator
        }
    }
}
