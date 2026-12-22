package com.faire.shipping.fulfillment.service.shipbob

import com.faire.BaseUrlProvider
import com.faire.BaseUrlSubdomain
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.applyIfNotNull
import com.faire.core.env.BackendConfigKey.SHIPBOB_OAUTH_CLIENT_ID
import com.faire.core.env.ConfigVars
import com.faire.core.env.Env
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.SecretString
import com.faire.persistence.Transactor
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentCredentialsQueries
import com.faire.shipping.fulfillment.service.FulfillmentOauthConstants.SHIPBOB_OAUTH_CALLBACK_PATH
import com.faire.shipping.fulfillment.service.FulfillmentOauthConstants.SHIPBOB_OAUTH_URL_PRODUCTION
import com.faire.shipping.fulfillment.service.FulfillmentOauthConstants.SHIPBOB_OAUTH_URL_STAGING
import com.faire.shipping.fulfillment.service.FulfillmentOauthConstants.SHIPBOB_REQUIRED_SCOPES
import com.faire.shipping.fulfillment.service.FulfillmentTokenRefreshRequest
import com.faire.shipping.fulfillment.service.FulfillmentVendorOauthClient
import com.faire.shipping.proto.FulfillmentVendor
import com.squareup.wire.toHttpUrl
import jakarta.inject.Inject
import jakarta.inject.Singleton
import okhttp3.HttpUrl
import org.joda.time.DateTime

@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfillmentAuthenticationService @Inject constructor(
    @CrdbDefaultCustom private val transactor: Transactor,
    private val clock: Clock,
    private val fulfillmentVendorOauthClient: FulfillmentVendorOauthClient,
    private val env: Env,
    private val configVars: ConfigVars,
    private val baseUrlProvider: BaseUrlProvider,
) {
    // TODO: Cache tokens using Caffeine to reduce database load

    fun getAccessToken(brandToken: Token<BRAND>, fulfillmentVendor: FulfillmentVendor): SecretString? {
        val now = clock.currentDateTime()
        val result = transactor.callReplicaReadOnly { session ->
            val dbCredentials = FulfillmentCredentialsQueries.singleOrNullByBrandToken(session, brandToken, fulfillmentVendor)
                ?: return@callReplicaReadOnly TokenResult.NotFound

            if (dbCredentials.unlinkedAt != null) {
                return@callReplicaReadOnly TokenResult.NotFound
            }

            val accessToken = dbCredentials.accessToken ?: return@callReplicaReadOnly TokenResult.NotFound
            val accessTokenExpiresAt = dbCredentials.accessTokenExpiresAt

            // If the access token can expire, consider expiration
            if (accessTokenExpiresAt != null && accessTokenExpiresAt.isBefore(now)) {
                TokenResult.Expired(
                    refreshToken = dbCredentials.refreshToken,
                    refreshTokenExpiresAt = dbCredentials.refreshTokenExpiresAt,
                    fulfillmentVendor = dbCredentials.fulfillmentVendor,
                )
            } else {
                // The access token can't expire, or it hasn't expired yet
                TokenResult.Fresh(accessToken)
            }
        }

        when (result) {
            is TokenResult.Fresh -> return result.accessToken
            is TokenResult.NotFound -> return null

            is TokenResult.Expired -> {
                val response = fulfillmentVendorOauthClient.refreshAccessToken(
                    FulfillmentTokenRefreshRequest(
                        refreshToken = result.refreshToken!!.value,
                    ),
                )
                transactor.callPrimary { session ->
                    val dbCredentials = FulfillmentCredentialsQueries.singleOrNullByBrandToken(session, brandToken, fulfillmentVendor)!!
                    dbCredentials.setCredentials(
                        newAccessToken = SecretString(response.accessToken),
                        newRefreshToken = response.refreshToken?.let { token -> SecretString(token) },
                        newAccessTokenExpiresAt = response.accessTokenExpiresAt,
                        newRefreshTokenExpiresAt = response.refreshTokenExpiresAt,
                        refreshTime = clock.currentDateTime(),
                    )
                    session.update(dbCredentials)
                }

                return SecretString(response.accessToken)
            }
        }
    }

    /**
     * Returns the OAuth redirect URI for the given fulfillment vendor.
     *
     * Uses the shipping.api subdomain for all redirect URIs.
     */
    fun getRedirectUri(fulfillmentVendor: FulfillmentVendor): HttpUrl {
        val baseUrl = baseUrlProvider.getSubdomain(BaseUrlSubdomain.SHIPPING)
        return when (fulfillmentVendor) {
            FulfillmentVendor.SHIPBOB -> baseUrl.resolve(SHIPBOB_OAUTH_CALLBACK_PATH)!!
            FulfillmentVendor.FULFILLMENT_VENDOR_UNKNOWN ->
                throw IllegalArgumentException("Unsupported fulfillment vendor: $fulfillmentVendor")
        }
    }

    /**
     * Returns the URL to initiate the OAuth flow for the given fulfillment vendor.
     *
     * [state] should be obtained from [TokenCSRFTokenStore#generateCSRFTokenAndStoreData] to prevent CSRF attacks and help identify
     * the customer.
     */
    fun getOauthUrlForVendor(
        state: String,
        fulfillmentVendor: FulfillmentVendor,
        nonce: String?,
    ): HttpUrl {
        val isProd = env.isProduction
        return when (fulfillmentVendor) {
            FulfillmentVendor.SHIPBOB -> {
                val baseUrlString = if (isProd) SHIPBOB_OAUTH_URL_PRODUCTION else SHIPBOB_OAUTH_URL_STAGING
                baseUrlString.toHttpUrl().newBuilder()
                    .setQueryParameter("client_id", configVars.getString(SHIPBOB_OAUTH_CLIENT_ID))
                    .setQueryParameter("scope", getRequiredOauthScopesForVendor(fulfillmentVendor))
                    .setQueryParameter("redirect_uri", getRedirectUri(fulfillmentVendor).toString())
                    .setQueryParameter("state", state)
                    .applyIfNotNull(nonce) { setQueryParameter("nonce", nonce) }
                    .setQueryParameter("response_mode", "form_post")
                    .setQueryParameter("integration_name", "Faire")
                    .build()
            }
            FulfillmentVendor.FULFILLMENT_VENDOR_UNKNOWN ->
                throw IllegalArgumentException("Unsupported fulfillment vendor: $fulfillmentVendor")
        }
    }

    fun getRequiredOauthScopesForVendor(fulfillmentVendor: FulfillmentVendor): String {
        return when (fulfillmentVendor) {
            FulfillmentVendor.SHIPBOB -> SHIPBOB_REQUIRED_SCOPES
            FulfillmentVendor.FULFILLMENT_VENDOR_UNKNOWN ->
                throw IllegalArgumentException("Unsupported fulfillment vendor: $fulfillmentVendor")
        }
    }

    sealed interface TokenResult {
        data class Fresh(val accessToken: SecretString) : TokenResult
        data class Expired(
            val refreshToken: SecretString?,
            val refreshTokenExpiresAt: DateTime?,
            val fulfillmentVendor: FulfillmentVendor,
        ) : TokenResult

        data object NotFound : TokenResult
    }
}
