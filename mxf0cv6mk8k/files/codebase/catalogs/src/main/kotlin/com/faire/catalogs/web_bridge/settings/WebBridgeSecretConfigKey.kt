package com.faire.catalogs.web_bridge.settings

import com.faire.core.logging.proto.ProductArea
import com.faire.secret_config_vars.SecretConfigKey
import com.faire.secret_config_vars.SecretConfigKeyData

enum class WebBridgeSecretConfigKey(
    private val description: String,
    private val testValue: String,
) : SecretConfigKey by SecretConfigKeyData(description, testValue, ProductArea.WEB_BRIDGE) {
    FIRECRAWL_WEBHOOK_SECRET(
        description = "Secret for verifying Firecrawl webhook signatures",
        testValue = "test-firecrawl-secret",
    ),
}
