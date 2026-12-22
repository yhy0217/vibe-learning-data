package com.faire.shipping.migrations.infra

import com.faire.core.env.ConfigKey
import com.faire.core.env.ConfigKeyData

/**
 * When changing a `*GER_MODE` config var, update the e2e environments too (Faire/crafting-terraform).
 * e2e reads staging2 settings but has its own config vars, so moving CRDB traffic in staging2 without
 * a matching GER mode in e2e leaves MySQL without replicated rows and breaks e2e tests
 * (see Faire/crafting-terraform#4520).
 */
internal enum class ShippingConfigKey(private val data: ConfigKeyData) :
    ConfigKey by data {
    /** @see com.faire.persistence.GerMode */
    FAIRE_OWNED_SHIPPING_GER_MODE(ConfigKeyData(defaultValue = "DISABLED")),

    /** @see com.faire.persistence.GerMode */
    FULFILLMENT_INBOUND_SHIPPING_GER_MODE(ConfigKeyData(defaultValue = "DISABLED")),

    /** @see com.faire.persistence.GerMode */
    FULFILLMENT_ORDER_SHIPPING_GER_MODE(ConfigKeyData(defaultValue = "DISABLED")),

    /** @see com.faire.persistence.GerMode */
    MAIN_SHIPPING_GER_MODE(ConfigKeyData(defaultValue = "DISABLED")),

    /** @see com.faire.persistence.GerMode */
    PRODUCT_TOKEN_SHIPPING_GER_MODE(ConfigKeyData(defaultValue = "DISABLED")),

    SCHEDULED_PICKUP_SHIPPING_GER_MODE(ConfigKeyData(defaultValue = "DISABLED")),

    /** @see com.faire.persistence.GerMode */
    THIRD_PARTY_BILLING_SHIPPING_GER_MODE(ConfigKeyData(defaultValue = "DISABLED")),
}
