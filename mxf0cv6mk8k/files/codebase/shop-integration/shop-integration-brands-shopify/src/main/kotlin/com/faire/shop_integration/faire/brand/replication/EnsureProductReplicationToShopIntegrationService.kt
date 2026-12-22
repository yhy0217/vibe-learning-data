package com.faire.shop_integration.faire.brand.replication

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
import com.faire.shop_integration.faire.brand.DbFaireBrandProductOptionTable
import com.faire.shop_integration.faire.brand.FaireBrandProductOptionEventConsumer
import com.faire.shop_integration.faire.brand.FaireBrandProductQueries
import com.faire.shop_integration.faire.brand.ProductEventConsumer
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_DATA_REPLICATION)

@Singleton
internal class EnsureProductReplicationToShopIntegrationService @Inject internal constructor(
    private val transactor: Transactor,
    caffeineProvider: CaffeineProvider,
) : BaseEnsureProductReplicationService<
    ProductEventConsumer,
    FaireBrandProductOptionEventConsumer,
    >(logger) {
    private val existingProductsCache = caffeineProvider.getWithRedisCaching(
        expireAfter = Duration.ofMinutes(10),
        cacheName = "${EnsureProductReplicationToShopIntegrationService::class.simpleName}_existingProductsCache",
        keyTypeLiteral = typeLiteral<Token<PRODUCT>>(),
        valueTypeLiteral = typeLiteral<Boolean>(),
        maximumSize = 100_000L,
        batchLoadFunction = { tokens ->
            val existing = transactor.callPrimaryReadOnly { session ->
                FaireBrandProductQueries.findPersistedTokens(session, tokens)
            }

            // We return `false` for cases that do not exist, this is because we will overwrite the status after fetching
            // in [onProductTokensReplicated].
            tokens.associateWith { it in existing }
        },
        serializerPerformanceMode = CacheSerializationPerformance.STANDARD,
        productArea = ProductArea.BRAND_SHOPIFY_DATA_REPLICATION,
    )

    override fun onProductTokensReplicated(productTokens: Set<Token<PRODUCT>>) {
        super.onProductTokensReplicated(productTokens)
        existingProductsCache.putAll(productTokens.associateWith { true })
    }

    private val existingProductOptionsCache = caffeineProvider.getWithRedisCaching(
        expireAfter = Duration.ofMinutes(10),
        cacheName = "${EnsureProductReplicationToShopIntegrationService::class.simpleName}_existingProductOptionsCache",
        keyTypeLiteral = typeLiteral<Token<PRODUCT_OPTION>>(),
        valueTypeLiteral = typeLiteral<Token<PRODUCT>>(),
        maximumSize = 100_000L,
        batchLoadFunction = { tokens ->
            val pairs = transactor.callPrimaryReadOnly { session ->
                session.createYawnProjectedCriteria(DbFaireBrandProductOptionTable) { option ->
                    addIn(option.token, tokens)
                    project(
                        BaseEnsureProductReplicationService_ProductAndProductOptionJoinedProjection.create(
                            productOptionToken = option.token,
                            productToken = option.productToken,
                        ),
                    )
                }.set()
            }

            pairs.associate { it.productOptionToken to it.productToken }
        },
        serializerPerformanceMode = CacheSerializationPerformance.STANDARD,
        productArea = ProductArea.BRAND_SHOPIFY_DATA_REPLICATION,
    )

    override fun onProductOptionTokensReplicated(pairs: Set<Pair<Token<PRODUCT_OPTION>, Token<PRODUCT>>>) {
        super.onProductOptionTokensReplicated(pairs)
        existingProductOptionsCache.putAll(pairs.toMap())
    }

    override fun getLocalProductAndProductOptions(
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
    ): Set<ProductAndProductOptionJoined> {
        return existingProductOptionsCache.getAll(productOptionTokens).entries.mapToSet { entry ->
            ProductAndProductOptionJoined(
                productOptionToken = entry.key,
                productToken = entry.value,
            )
        }
    }

    override fun filterLocalProducts(productTokens: Set<Token<PRODUCT>>): Set<Token<PRODUCT>> {
        return existingProductsCache.getAll(productTokens).filterValues { it }.keys
    }

    fun checkAndAttemptProductOptionReplication(optionTokens: Set<Token<PRODUCT_OPTION>>) {
        checkAndReplicateProductOptionsImpl(optionTokens, throwOnFailure = false)
    }

    fun checkAndAttemptProductsReplication(productTokens: Set<Token<PRODUCT>>) {
        checkAndReplicateProductsImpl(productTokens, throwOnFailure = false)
    }

    fun checkAndForceProductOptionReplication(optionTokens: Set<Token<PRODUCT_OPTION>>) {
        checkAndReplicateProductOptionsImpl(optionTokens, throwOnFailure = true)
    }
}
