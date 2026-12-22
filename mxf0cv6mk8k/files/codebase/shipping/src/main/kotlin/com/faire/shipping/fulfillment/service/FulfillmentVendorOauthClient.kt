package com.faire.shipping.fulfillment.service

interface FulfillmentVendorOauthClient {
    fun exchangeAccessCode(request: FulfillmentExchangeAccessCodeRequest): FulfillmentAccessTokenResponse
    fun refreshAccessToken(request: FulfillmentTokenRefreshRequest): FulfillmentAccessTokenResponse
}
