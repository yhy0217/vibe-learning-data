package com.faire.catalogs.product_option_3d_models.service

import com.faire.core.logging.proto.ProductArea
import com.faire.secret_config_vars.SecretConfigKey
import com.faire.secret_config_vars.SecretConfigKeyData

enum class ProductOption3dModelsSecretConfigKey(
    private val description: String,
    private val testValue: String,
) : SecretConfigKey by SecretConfigKeyData(description, testValue, ProductArea.PRODUCT_PAGE) {
    TRIPO_API_KEY(
        description = "API key for Tripo 3D generation",
        testValue = "test-tripo-api-key",
    ),
}
