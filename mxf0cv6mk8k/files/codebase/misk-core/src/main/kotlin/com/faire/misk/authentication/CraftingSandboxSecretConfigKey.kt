package com.faire.misk.authentication

import com.faire.core.logging.proto.ProductArea
import com.faire.secret_config_vars.SecretConfigKey
import com.faire.secret_config_vars.SecretConfigKeyData

internal enum class CraftingSandboxSecretConfigKey(
    private val description: String,
    private val testValue: String,
) : SecretConfigKey by SecretConfigKeyData(description, testValue, ProductArea.SANDBOX) {
    CRAFTING_SANDBOX_SHARED_SECRET(
        description = "Shared secret for authenticating requests from Crafting Sandboxes",
        testValue = "",
    ),
}
