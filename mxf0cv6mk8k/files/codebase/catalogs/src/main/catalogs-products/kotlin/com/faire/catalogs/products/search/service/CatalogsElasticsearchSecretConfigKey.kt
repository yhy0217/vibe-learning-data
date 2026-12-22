package com.faire.catalogs.products.search.service

import com.faire.core.logging.proto.ProductArea
import com.faire.secret_config_vars.SecretConfigKey
import com.faire.secret_config_vars.SecretConfigKeyData

enum class CatalogsElasticsearchSecretConfigKey(
    private val description: String,
    private val testValue: String,
) : SecretConfigKey by SecretConfigKeyData(description, testValue, ProductArea.SEARCH_INFRASTRUCTURE) {
    ELASTICSEARCH_PASSWORD(
        description = "The password for the Elasticsearch cluster in catalogs.",
        testValue = "",
    ),
}
