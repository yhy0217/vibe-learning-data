package com.faire.catalogs.replication

import com.faire.catalogs.events.replication.EnsureProductReplicationFromCatalogsService
import com.faire.catalogs.products.BaseEnsureProductReplicationService
import com.faire.catalogs.products.BaseEnsureProductReplicationService_ProductAndProductOptionJoinedProjection
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.core.cache.CacheSerializationPerformance
import com.faire.core.cache.CaffeineProvider
import com.faire.core.inject.typeLiteral
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.product.BackendProductOptionReplicationEventConsumer
import com.faire.product.BackendProductReplicationEventConsumer
import com.faire.product.DbBackendProductOptionTable
import com.faire.product.ProductQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

private val logger = Logger.getLogger(ProductArea.PRODUCTS_API)

/**
 * Checks if the products and product options are replicated to monolith. If not, it fetches them
 * from catalogs and publishes the events to the monolith's consumer synchronously.
 */
@Singleton
internal class RealEnsureProductReplicationFromCatalogsService @Inject internal constructor(
    private val transactor: Transactor,
    caffeineProvider: CaffeineProvider,
) : BaseEnsureProductReplicationService<
    BackendProductReplicationEventConsumer,
    BackendProductOptionReplicationEventConsumer,
    >(
    logger = logger,
),
    EnsureProductReplicationFromCatalogsService {
    private val existingProductsCache = caffeineProvider.getWithRedisCaching(
        expireAfter = Duration.ofMinutes(10),
        cacheName = "${RealEnsureProductReplicationFromCatalogsService::class.simpleName}_existingProductsCache",
        keyTypeLiteral = typeLiteral<Token<PRODUCT>>(),
        valueTypeLiteral = typeLiteral<Boolean>(),
        maximumSize = 100_000L,
        batchLoadFunction = { tokens ->
            val existing = transactor.callReplicaReadOnly { session ->
                ProductQueries.filterExistingTokens(session, tokens)
            }

            // We return `false` for cases that do not exist, this is because we will overwrite the status after fetching
            // in [onProductTokensReplicated].
            tokens.associateWith { it in existing }
        },
        serializerPerformanceMode = CacheSerializationPerformance.STANDARD,
        productArea = ProductArea.PRODUCTS_API,
    )

    override fun onProductTokensReplicated(productTokens: Set<Token<PRODUCT>>) {
        super.onProductTokensReplicated(productTokens)
        existingProductsCache.putAll(productTokens.associateWith { true })
    }

    private val existingProductOptionsCache = caffeineProvider.getWithRedisCaching(
        expireAfter = Duration.ofMinutes(10),
        cacheName = "${RealEnsureProductReplicationFromCatalogsService::class.simpleName}_existingProductOptionsCache",
        keyTypeLiteral = typeLiteral<Token<PRODUCT_OPTION>>(),
        valueTypeLiteral = typeLiteral<Token<PRODUCT>>(),
        maximumSize = 100_000L,
        batchLoadFunction = { tokens ->
            val pairs = transactor.callReplicaReadOnly { session ->
                session.createYawnProjectedCriteria(DbBackendProductOptionTable) { productOption ->
                    addIn(productOption.token, tokens)
                    project(
                        BaseEnsureProductReplicationService_ProductAndProductOptionJoinedProjection.create(
                            productOptionToken = productOption.token,
                            productToken = productOption.productToken,
                        ),
                    )
                }.set()
            }

            pairs.associate { it.productOptionToken to it.productToken }
        },
        serializerPerformanceMode = CacheSerializationPerformance.STANDARD,
        productArea = ProductArea.PRODUCTS_API,
    )

    override fun onProductOptionTokensReplicated(pairs: Set<Pair<Token<PRODUCT_OPTION>, Token<PRODUCT>>>) {
        super.onProductOptionTokensReplicated(pairs)
        existingProductOptionsCache.putAll(pairs.toMap())
    }

    override fun checkAndForceProductsAndOptionsReplication(productTokens: Set<Token<PRODUCT>>) {
        checkAndReplicateProductsAndOptionsImpl(productTokens, throwOnFailure = true)
    }

    override fun checkAndForceProductOptionsReplication(productOptionTokens: Set<Token<PRODUCT_OPTION>>) {
        checkAndReplicateProductOptionsImpl(productOptionTokens, throwOnFailure = true)
    }

    override fun checkAndAttemptProductOptionsReplication(productOptionTokens: Set<Token<PRODUCT_OPTION>>) {
        checkAndReplicateProductOptionsImpl(productOptionTokens, throwOnFailure = false)
    }

    override fun checkAndForceProductsReplication(productTokens: Set<Token<PRODUCT>>) {
        checkAndReplicateProductsImpl(productTokens, throwOnFailure = true)
    }

    override fun checkAndAttemptProductsReplication(productTokens: Set<Token<PRODUCT>>) {
        checkAndReplicateProductsImpl(productTokens, throwOnFailure = false)
    }

    override fun getLocalProductAndProductOptions(
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
    ): Set<ProductAndProductOptionJoined> {
        return existingProductOptionsCache.getAll(productOptionTokens).entries.mapToSet {
            ProductAndProductOptionJoined(it.key, it.value)
        }
    }

    override fun filterLocalProducts(productTokens: Set<Token<PRODUCT>>): Set<Token<PRODUCT>> {
        return existingProductsCache.getAll(productTokens).filterValues { it }.keys
    }
}
