package com.faire.shipping.fulfillment.service

data class FulfillmentExchangeAccessCodeRequest(
    val accessCode: String,
    val redirectUri: String,
)
