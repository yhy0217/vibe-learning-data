package com.faire.misk.authentication

import com.faire.core.logging.proto.ProductArea
import com.faire.secret_config_vars.SecretConfigKey
import com.faire.secret_config_vars.SecretConfigKeyData

enum class CrossEnvSecretConfigKey(
    private val description: String,
    private val testValue: String,
) : SecretConfigKey by SecretConfigKeyData(description, testValue, ProductArea.WEBSERVER) {
    CROSS_ENV_SIGNATURE_SECRET(
        description = "Secret key for validating signed requests sent to this environment. Used by" +
            " CrossEnvRequestSigner.",
        testValue = "secret",
    ),

    OTHER_ENV_SIGNATURE_SECRETS(
        description = "Map of secret keys for signing requests sent to other environments. Used by" +
            " CrossEnvRequestSigner.",
        testValue = "{\"test\":\"secret\"}",
    ),
}
