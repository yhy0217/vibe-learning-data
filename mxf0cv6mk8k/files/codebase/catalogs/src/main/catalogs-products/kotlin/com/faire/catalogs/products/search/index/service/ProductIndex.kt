@file:TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)

package com.faire.catalogs.products.search.index.service

import com.faire.catalogs.settings.CatalogsSearchSetting.CATALOGS_ELASTICSEARCH_PRODUCTS_INDEX_PRIMARIES_COUNT
import com.faire.catalogs.settings.CatalogsSearchSetting.CATALOGS_ELASTICSEARCH_PRODUCTS_INDEX_REPLICAS_COUNT
import com.faire.common.fromJson
import com.faire.core.env.Env
import com.faire.core.env.ServiceName
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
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
 * Utility methods for the products index.
 */
@Singleton
class ProductIndex @Inject internal constructor(
    env: Env,
    serviceName: ServiceName,
    val settings: Settings,
) : AliasedElasticsearchIndex(env, serviceName) {

    private val gson = ElasticsearchGson.indexGson

    override val indexType: ElasticsearchIndexType = ElasticsearchIndexType.PRODUCTS

    override fun getIndexJsonBuilder(env: Env, clusterName: ElasticsearchClusterName): IndexJsonBuilder {
        return IndexJsonBuilder(
            settings = IndexModules(
                index = getSettings(env),
            ),
            mappings = getMappings(),
        )
    }

    /**
     * Get the settings for the products index.
     *
     * The settings include the number of shards and replicas, the refresh interval, slowlog thresholds, and the default
     * similarity algorithm.
     *
     * The number of shards and replicas are set based on the environment.
     *
     * @param env the environment
     * @return the settings for the products index
     */
    private fun getSettings(env: Env): IndexSettings {
        val numberOfShards = getNumberOfShards(env)
        val numberOfReplicas = getNumberOfReplicas(env)

        return IndexSettings(
            number_of_shards = numberOfShards,
            number_of_replicas = numberOfReplicas,
            // Represents the time interval between each refresh of the index.
            // We are setting it to 1s to reduce the time a product gets indexed so
            // brands can see the product in search results faster.
            refresh_interval = "1s",
            search = object {
                val slowlog = object {
                    val threshold = object {
                        val fetch = object {
                            // represents the threshold for slow fetch queries.
                            val warn = "1500ms"
                            val info = -1
                            val debug = -1
                            val trace = -1
                        }
                        val query = object {
                            // represents the threshold for slow query queries.
                            val warn = "2500ms"
                            val info = -1
                            val debug = -1
                            val trace = -1
                        }
                    }
                }
            },
            similarity =
            object {
                val default = object {
                    // represents the default similarity algorithm. BM25 is the algorithm used for ranking.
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
            settings.get(CATALOGS_ELASTICSEARCH_PRODUCTS_INDEX_PRIMARIES_COUNT)
        }
    }

    private fun getMappings(): IndexMappings {
        val propertiesJson = this::class.java.getResource(PRODUCT_INDEX_MAPPING)!!.readText()
        val properties = gson.fromJson<Map<String, Any>>(propertiesJson)
        return IndexMappings(
            properties = properties,
        )
    }

    private fun getNumberOfReplicas(env: Env): Int {
        return if (!env.isProdOrStagingOrPrerelease) {
            1
        } else {
            settings.get(CATALOGS_ELASTICSEARCH_PRODUCTS_INDEX_REPLICAS_COUNT)
        }
    }

    internal companion object {
        const val SCHEMA_BASE_PATH = "/search/elastic/index"
        const val PRODUCT_INDEX_MAPPING = "${SCHEMA_BASE_PATH}/product_index_mapping.json"
    }
}
