package com.faire.vendor.sapient.auth

import com.faire.api.ApiException.Companion.badRequest
import com.faire.core.retrofit.safeExecute
import com.faire.core.time.Clock
import com.faire.proto.sapient.SapientGetTokenResponse
import com.faire.vendor.sapient.api.SapientOAuthServiceApi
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
 * Authenticator for the Intersoft SAPIENT HTTP client.
 */
class SapientAuthenticator(
    private val clock: Clock,
    private val apiAuthUrl: String,
    private val clientId: String,
    private val clientSecret: String,
    private val okHttpClient: OkHttpClient,
) : Authenticator {
    private var tokenResponse: SapientGetTokenResponse? = null
    private var lastIssuedAt: Long = 0L

    override fun authenticate(route: Route?, response: Response): Request? {
        if (isTokenExpired(tokenResponse)) {
            tokenResponse = getToken()
            lastIssuedAt = clock.currentTimeMillis()
        }

        return response.request.newBuilder()
            .header("Authorization", "Bearer ${tokenResponse?.access_token}")
            .build()
    }

    private fun isTokenExpired(tokenResponse: SapientGetTokenResponse?): Boolean {
        val expiresIn = tokenResponse?.expires_in ?: 0L // in seconds
        val now = clock.currentTimeMillis()

        return now + EXTRA_DURATION_MILLIS > lastIssuedAt + (expiresIn * 1000)
    }

    private fun getToken(): SapientGetTokenResponse {
        val tokenApi = createTokenApi()
        val result = tokenApi
            .getToken(
                clientId = clientId,
                clientSecret = clientSecret,
            ).safeExecute(false)

        if (!result.isSuccess() || result.success == null) {
            throw badRequest("Sapient Authentication failed: ${result.failure}")
        }

        return result.success!!
    }

    // TODO(ben.wong): Investigate to move this to module level to work with Guice
    private fun createTokenApi(): SapientOAuthServiceApi {
        val client = okHttpClient
            .newBuilder()
            .build()
        return Retrofit.Builder()
            .baseUrl(apiAuthUrl)
            .client(client)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create<SapientOAuthServiceApi>()
    }
}
