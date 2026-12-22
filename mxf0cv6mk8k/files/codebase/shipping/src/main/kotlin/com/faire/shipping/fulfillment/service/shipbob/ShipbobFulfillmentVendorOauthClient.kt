package com.faire.shipping.fulfillment.service.shipbob

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.shipping.fulfillment.service.FulfillmentAccessTokenResponse
import com.faire.shipping.fulfillment.service.FulfillmentExchangeAccessCodeRequest
import com.faire.shipping.fulfillment.service.FulfillmentTokenRefreshRequest
import com.faire.shipping.fulfillment.service.FulfillmentVendorOauthClient
import com.faire.vendor.shipbob.oauth.ShipbobOauthClient
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * ShipBob refresh tokens are valid for 30 days, but we set it to slightly less to account for any delays.
 * See: https://developer.shipbob.com/auth#:~:text=Refresh%20tokens%20are%20valid%20for%2030%20days
 */
private const val REFRESH_TOKEN_VALIDITY_HOURS = 30 * 24 - 1

@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class ShipbobFulfillmentVendorOauthClient @Inject constructor(
    private val shipbobOauthClient: ShipbobOauthClient,
    private val clock: Clock,
) : FulfillmentVendorOauthClient {
    override fun exchangeAccessCode(request: FulfillmentExchangeAccessCodeRequest): FulfillmentAccessTokenResponse {
        val response = shipbobOauthClient.exchangeAccessCode(request.accessCode, request.redirectUri)
        val accessTokenExpiresAt = clock.currentDateTime().plusSeconds(response.expiresIn)
        val refreshTokenExpiresAt = clock.currentDateTime().plusHours(REFRESH_TOKEN_VALIDITY_HOURS)

        return FulfillmentAccessTokenResponse(
            accessToken = response.accessToken,
            accessTokenExpiresAt = accessTokenExpiresAt,
            refreshToken = response.refreshToken,
            refreshTokenExpiresAt = refreshTokenExpiresAt,
            scope = response.scope,
        )
    }

    override fun refreshAccessToken(request: FulfillmentTokenRefreshRequest): FulfillmentAccessTokenResponse {
        val response = shipbobOauthClient.refreshAccessToken(request.refreshToken)
        val accessTokenExpiresAt = clock.currentDateTime().plusSeconds(response.expiresIn)
        val refreshTokenExpiresAt = clock.currentDateTime().plusHours(REFRESH_TOKEN_VALIDITY_HOURS)

        return FulfillmentAccessTokenResponse(
            accessToken = response.accessToken,
            accessTokenExpiresAt = accessTokenExpiresAt,
            refreshToken = response.refreshToken,
            refreshTokenExpiresAt = refreshTokenExpiresAt,
            scope = response.scope,
        )
    }
}
