package com.faire.shipping.fulfillment.service

import org.joda.time.DateTime

data class FulfillmentAccessTokenResponse(
    val accessToken: String,
    val accessTokenExpiresAt: DateTime,
    val refreshToken: String?,
    val refreshTokenExpiresAt: DateTime?,
    val scope: String?,
)
