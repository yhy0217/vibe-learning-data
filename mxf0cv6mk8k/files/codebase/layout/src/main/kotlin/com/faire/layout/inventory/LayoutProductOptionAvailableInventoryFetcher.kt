package com.faire.layout.inventory

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.filterNotNullValues
import com.faire.common.mapToSet
import com.faire.core.cache.CacheSerializationPerformance
import com.faire.core.cache.RedisOnlyCacheProvider
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbProductOptionInventoryUnitTable
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.products.inventory.InventoryQuantity
import com.faire.products.inventory.OptionInventoryKey
import com.faire.products.inventory.ProductOptionAvailableInventoryFetcher
import com.faire.products.inventory.ProductOptionAvailableInventoryFetcher.InventoryInformation
import com.faire.yawn.project.YawnProjection
import com.google.inject.TypeLiteral
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import java.time.Duration

@Singleton
@TagProductArea(ProductArea.INVENTORY)
internal class LayoutProductOptionAvailableInventoryFetcher @Inject internal constructor(
    private val transactor: Transactor,
    redisOnlyCacheProvider: RedisOnlyCacheProvider,
) : ProductOptionAvailableInventoryFetcher {
    private val availableInventoryCache = redisOnlyCacheProvider.getRedisLoadingCache(
        expireAfter = Duration.ofHours(48),
        cacheName = "LayoutProductOptionAvailableInventoryFetcher.availableInventoryCache",
        valueTypeLiteral = object : TypeLiteral<List<ProductInventoryInformation>>() {},
        loader = ::getInventoryInfo,
        cacheSerializationPerformance = CacheSerializationPerformance.STANDARD,
        productArea = ProductArea.INVENTORY,
    )

    fun getProductOptionInventoryInfo(
        productTokens: Set<Token<PRODUCT>>,
    ): Map<Token<PRODUCT_OPTION>, InventoryInformation> {
        return availableInventoryCache.getAll(productTokens)
            .flatMap { it.value }
            .associateBy { it.optionToken }
            .mapValues { InventoryInformation(it.value.availableUnits, it.value.updatedAt) }
    }

    private fun getInventoryInfo(
        keys: Set<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, List<ProductInventoryInformation>> {
        return transactor.callPrimaryReadOnly { session ->
            val inventoryInformation = session.createYawnProjectedCriteria(DbProductOptionInventoryUnitTable) { row ->
                addIn(row.productToken, keys)
                project(
                    LayoutProductOptionAvailableInventoryFetcher_QueryResultProjection.create(
                        productToken = row.productToken,
                        optionToken = row.productOptionToken,
                        availableUnits = row.availableUnits,
                        updatedAt = row.sourceUpdatedAt,
                    ),
                )
            }.list()
                .groupBy { it.productToken }
                .mapValues { entry ->
                    entry.value.map { result ->
                        ProductInventoryInformation(
                            optionToken = result.optionToken,
                            availableUnits = result.availableUnits,
                            updatedAt = result.updatedAt,
                        )
                    }
                }

            keys.associateWith { inventoryInformation[it] ?: listOf() }
        }
    }

    fun invalidateCache(productTokens: Set<Token<PRODUCT>>) {
        if (productTokens.isEmpty()) {
            return
        }

        availableInventoryCache.deleteAllAsync(productTokens.toList()).join()
    }

    @YawnProjection
    data class QueryResult(
        val productToken: Token<PRODUCT>,
        val optionToken: Token<PRODUCT_OPTION>,
        val availableUnits: InventoryQuantity,
        val updatedAt: DateTime,
    )

    data class ProductInventoryInformation(
        val optionToken: Token<PRODUCT_OPTION>,
        val availableUnits: InventoryQuantity,
        val updatedAt: DateTime,
    )

    override fun getAvailableUnits(keys: Set<OptionInventoryKey>): Map<OptionInventoryKey, InventoryQuantity> {
        val inventoryQuantities = getProductOptionInventoryInfo(keys.mapToSet { it.productToken })
            .mapValues { it.value.availableQuantity }

        return keys.associateWith { inventoryQuantities[it.optionToken] }.filterNotNullValues()
    }

    override fun getInventoryInformation(keys: Set<OptionInventoryKey>): Map<OptionInventoryKey, InventoryInformation> {
        val inventoryInformation = getProductOptionInventoryInfo(keys.mapToSet { it.productToken })

        return keys.associateWith { inventoryInformation[it.optionToken] }.filterNotNullValues()
    }

    override fun getAvailableUnitsForProducts(products: Set<Token<PRODUCT>>): Map<OptionInventoryKey, InventoryQuantity> {
        TODO("Not yet implemented")
    }

    override fun getAvailableUnitsInSession(
        session: ReadSession,
        keys: Set<OptionInventoryKey>,
    ): Map<OptionInventoryKey, InventoryQuantity> {
        TODO("Not yet implemented")
    }
}
