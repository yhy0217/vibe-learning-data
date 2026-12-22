package com.faire.layout.product

import com.faire.backfila.client.BackfillConfig
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.cache.UncachedWireAdapter
import com.faire.core.cache.WireCache
import com.faire.core.cache.backfill.BaseWireCacheBackfill
import com.faire.core.cache.backfill.WireCacheBackfillParameters
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbProduct
import com.faire.layout.persistence.DbProduct.Companion.getProduct
import com.faire.layout.persistence.ProductsQueries
import com.faire.persistence.DbEntity
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.LAYOUT_SERVICE)
private const val WIRE_CACHE_HEAL_REFRESH_LOG_KEY = "product-options-wire-cache-heal-refresh"

/**
 * Compares the primary-read [DbProduct] wire representation against the cached copy and refreshes DynamoDB and
 * Redis when they differ (used by both product-tile empty-options checks and `/product-detail-page` self-healing).
 */
@Singleton
@TagProductArea(ProductArea.LAYOUT_SERVICE)
class ProductOptionsWireCacheHealJobHandler @Inject internal constructor(
    private val baseWireCacheBackfill: BaseWireCacheBackfill,
    private val transactor: Transactor,
    private val uncachedWireAdapter: UncachedWireAdapter,
    private val wireCache: WireCache,
) : JobHandler<ProductOptionsWireCacheHealJob> {
    private val slowLogger = SlowLogger(logger)

    override fun handle(job: ProductOptionsWireCacheHealJob): JobRun {
        val productToken = job.productToken.toToken<PRODUCT>()

        val sqlProduct = transactor.callPrimaryReadOnly { session ->
            ProductsQueries.findByTokenOrNull(session, productToken)?.let { dbProduct ->
                uncachedWireAdapter.toWire(dbProduct)
            }
        } ?: return JobRun.done()

        val cachedProduct = wireCache.getProduct(productToken)

        if (sqlProduct != cachedProduct) {
            slowLogger.warn(
                key = WIRE_CACHE_HEAL_REFRESH_LOG_KEY,
                messageSupplier = { "Product wire cache mismatch detected; forcing refresh" },
            ) {
                CustomLogDetails.metadata(
                    "productToken" to productToken.id,
                    "cachedOptionsCount" to cachedProduct.options.size,
                    "sqlOptionsCount" to sqlProduct.options.size,
                )
            }

            forceRefreshWireCache(productToken)
        }

        return JobRun.done()
    }

    private fun forceRefreshWireCache(productToken: Token<PRODUCT>) {
        val wireCacheBackfillConfig = BackfillConfig(
            parameters = WireCacheBackfillParameters(
                entityClass = DbProduct::class.java.name,
                enableDynamoBackfill = true,
                enableRedisBackfill = "always",
            ),
            parametersMap = mapOf(),
            dryRun = false,
            backfillId = "product-options-wire-cache-heal",
        )

        val entityClass = DbProduct::class.java as Class<DbEntity>
        baseWireCacheBackfill.cacheEntities(wireCacheBackfillConfig, entityClass) { session ->
            ProductsQueries.findByTokenOrNull(session, productToken)?.let { listOf(it) } ?: listOf()
        }
    }
}
