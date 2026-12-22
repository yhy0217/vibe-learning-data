package com.faire.catalogs.web_bridge.service.search.index

import com.faire.catalogs.web_bridge.settings.WebBridgeSetting.WEB_BRIDGE_ELASTICSEARCH_INDEX_PRIMARIES_COUNT
import com.faire.catalogs.web_bridge.settings.WebBridgeSetting.WEB_BRIDGE_ELASTICSEARCH_INDEX_REPLICAS_COUNT
import com.faire.common.fromJson
import com.faire.core.env.Env
import com.faire.core.env.ServiceName
import com.faire.search.elasticsearch.ElasticsearchClusterName
import com.faire.search.elasticsearch.ElasticsearchGson
import com.faire.search.elasticsearch.index.AliasedElasticsearchIndex
import com.faire.search.elasticsearch.index.IndexJsonBuilder
import com.faire.search.elasticsearch.index.IndexMappings
import com.faire.search.elasticsearch.index.IndexModules
import com.faire.search.elasticsearch.index.IndexSettings
import com.faire.search.elasticsearch.indexer.ElasticsearchIndexType
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Elasticsearch index configuration for web bridge pre-import products.
 *
 * This index stores products that have been scraped and parsed but not yet imported to Faire.
 * It combines data from the parser output and entity resolution tables in DynamoDB.
 */
@Singleton
class WebBridgeProductIndex @Inject internal constructor(
    env: Env,
    serviceName: ServiceName,
    val settings: Settings,
) : AliasedElasticsearchIndex(env, serviceName) {

    private val gson = ElasticsearchGson.indexGson

    override val indexType: ElasticsearchIndexType = ElasticsearchIndexType.WEB_BRIDGE_PRODUCTS

    override fun getIndexJsonBuilder(env: Env, clusterName: ElasticsearchClusterName): IndexJsonBuilder {
        return IndexJsonBuilder(
            settings = IndexModules(
                index = getSettings(env),
            ),
            mappings = getMappings(),
        )
    }

    /**
     * Get the settings for the web bridge products index.
     *
     * The settings include the number of shards and replicas, the refresh interval, slowlog thresholds,
     * and the default similarity algorithm.
     *
     * @param env the environment
     * @return the settings for the web bridge products index
     */
    private fun getSettings(env: Env): IndexSettings {
        val numberOfShards = getNumberOfShards(env)
        val numberOfReplicas = getNumberOfReplicas(env)

        return IndexSettings(
            number_of_shards = numberOfShards,
            number_of_replicas = numberOfReplicas,
            // Represents the time interval between each refresh of the index.
            // Using 60s since this is primarily batch-updated and real-time visibility is not critical.
            refresh_interval = "60s",
            search = object {
                val slowlog = object {
                    val threshold = object {
                        val fetch = object {
                            val warn = "1500ms"
                            val info = -1
                            val debug = -1
                            val trace = -1
                        }
                        val query = object {
                            val warn = "2500ms"
                            val info = -1
                            val debug = -1
                            val trace = -1
                        }
                    }
                }
            },
            similarity = object {
                val default = object {
                    val type = "BM25"
                    val b = 0.01
                    val k1 = 0.01
                }
            },
        )
    }

    private fun getNumberOfShards(env: Env): Int {
        return if (!env.isProdOrStagingOrPrerelease) {
            1
        } else {
            settings.get(WEB_BRIDGE_ELASTICSEARCH_INDEX_PRIMARIES_COUNT)
        }
    }

    private fun getMappings(): IndexMappings {
        val propertiesJson = this::class.java.getResource(WEB_BRIDGE_PRODUCT_INDEX_MAPPING)!!.readText()
        val properties = gson.fromJson<Map<String, Any>>(propertiesJson)
        return IndexMappings(
            properties = properties,
        )
    }

    private fun getNumberOfReplicas(env: Env): Int {
        return if (!env.isProdOrStagingOrPrerelease) {
            1
        } else {
            settings.get(WEB_BRIDGE_ELASTICSEARCH_INDEX_REPLICAS_COUNT)
        }
    }

    internal companion object {
        const val SCHEMA_BASE_PATH = "/search/elastic/index"
        const val WEB_BRIDGE_PRODUCT_INDEX_MAPPING = "$SCHEMA_BASE_PATH/web_bridge_product_index_mapping.json"
    }
}
