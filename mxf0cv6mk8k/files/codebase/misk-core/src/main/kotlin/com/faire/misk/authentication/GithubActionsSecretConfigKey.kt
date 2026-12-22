package com.faire.misk.authentication

import com.faire.core.logging.proto.ProductArea
import com.faire.secret_config_vars.SecretConfigKey
import com.faire.secret_config_vars.SecretConfigKeyData

internal enum class GithubActionsSecretConfigKey(
    private val description: String,
    private val testValue: String,
) : SecretConfigKey by SecretConfigKeyData(description, testValue, ProductArea.CI_CD) {
    GITHUB_ACTIONS_SHARED_SECRET(
        description = "Shared secret for authenticating requests from GitHub Actions",
        testValue = "",
    ),
}
