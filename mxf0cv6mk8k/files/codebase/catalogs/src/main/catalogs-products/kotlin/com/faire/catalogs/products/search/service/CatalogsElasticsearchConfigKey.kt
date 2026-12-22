package com.faire.catalogs.products.search.service

import com.faire.core.env.ConfigKey
import com.faire.core.env.ConfigKeyData

enum class CatalogsElasticsearchConfigKey(
    private val defaultValue: String?,
    override val testValue: String? = defaultValue,
    override val shouldBeSecretConfigVar: Boolean = false,
) : ConfigKey by ConfigKeyData(defaultValue, testValue) {
    /**
     * The URL for the Elasticsearch cluster in catalogs.
     */
    ELASTICSEARCH_URL(
        defaultValue = "http://localhost:9200",
    ),

    /**
     * The username for the Elasticsearch cluster in catalogs.
     */
    ELASTICSEARCH_USERNAME(
        defaultValue = "",
    ),

    /**
     * The password for the Elasticsearch cluster in catalogs.
     */
    @Deprecated("Use the entry in CatalogsElasticsearchSecretConfigKey instead")
    ELASTICSEARCH_PASSWORD(
        defaultValue = "",
        shouldBeSecretConfigVar = true,
    ),

    ELASTICSEARCH_BULK_INDEX_THREADPOOL_SIZE(
        defaultValue = "16",
    ),

    ELASTICSEARCH_BULK_INDEX_THREADPOOL_QUEUE_SIZE(
        defaultValue = "500",
    ),
}
