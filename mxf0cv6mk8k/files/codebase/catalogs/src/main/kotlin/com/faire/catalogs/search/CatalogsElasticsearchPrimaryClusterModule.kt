package com.faire.catalogs.search

import com.faire.catalogs.products.search.index.service.ProductIndex
import com.faire.catalogs.products.search.service.CatalogsElasticsearchConfigKey
import com.faire.catalogs.products.search.service.CatalogsElasticsearchSecretConfigKey
import com.faire.catalogs.web_bridge.service.search.index.WebBridgeProductIndex
import com.faire.search.elasticsearch.ElasticsearchClusterName
import com.faire.search.elasticsearch.circuitbreaker.CircuitBreakerNames
import com.faire.vendor.elastic.elasticsearch.client.ElasticsearchClusterClientModule
import com.faire.vendor.elastic.elasticsearch.client.ElasticsearchIndexModule

object CatalogsElasticsearchPrimaryClusterModule :
    ElasticsearchClusterClientModule<CatalogsElasticsearchConfigKey, CatalogsElasticsearchSecretConfigKey>(
        clusterName = ElasticsearchClusterName.PRIMARY,
        clusterUrlKey = CatalogsElasticsearchConfigKey.ELASTICSEARCH_URL,
        usernameKey = CatalogsElasticsearchConfigKey.ELASTICSEARCH_USERNAME,
        passwordKey = CatalogsElasticsearchSecretConfigKey.ELASTICSEARCH_PASSWORD,
        fallbackPasswordKey = CatalogsElasticsearchConfigKey.ELASTICSEARCH_PASSWORD,
        circuitBreakerName = CircuitBreakerNames.CIRCUIT_BREAKER_NAME_ES,
        annotation = null,
    ) {
    override fun getIndexModules(): List<ElasticsearchIndexModule> {
        return listOf(
            indexModule<ProductIndex>(),
            indexModule<WebBridgeProductIndex>(),
        )
    }
}
