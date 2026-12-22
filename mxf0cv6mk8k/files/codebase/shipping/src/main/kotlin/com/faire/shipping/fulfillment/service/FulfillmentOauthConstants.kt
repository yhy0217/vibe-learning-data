package com.faire.shipping.fulfillment.service

object FulfillmentOauthConstants {
    const val SHIPBOB_OAUTH_URL_PRODUCTION = "https://auth.shipbob.com/connect/authorize"
    const val SHIPBOB_OAUTH_URL_STAGING = "https://authstage.shipbob.com/connect/authorize"
    const val SHIPBOB_OAUTH_CALLBACK_PATH = "/api/shipbob/oauth-v2-callback"

    // TODO: Consider paring this back in the future if we don't need all scopes
    const val SHIPBOB_REQUIRED_SCOPES = "billing_read channels_read fulfillments_read fulfillments_write inventory_read inventory_write " +
        "locations_read locations_write offline_access orders_read orders_write pricing_read products_read products_write " +
        "receiving_read receiving_write returns_read returns_write webhooks_read webhooks_write"
}
