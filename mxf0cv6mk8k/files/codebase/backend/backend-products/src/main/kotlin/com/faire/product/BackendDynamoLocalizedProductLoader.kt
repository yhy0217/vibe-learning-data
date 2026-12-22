// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.cache.DynamoLocalizableWireCache
import com.faire.core.localization.LocalizableStringExtractor
import com.faire.core.localization.LocalizationKeyIndexBuilder
import com.faire.core.localization.persistence.LocalizationTranslationsFetcher
import com.faire.localization.LocaleKey
import com.faire.localization.Localizer
import com.faire.persistence.Transactor
import com.faire.persistence.getByTokens
import com.faire.product.translation.BackendProductLocalizationKeyIndexStore
import com.faire.proto.data.Product
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped

/**
 * Loads products opted into Dynamo localization from their [LocaleKey.RAW] wire-cache entries and localizes them in the
 * current user's locale with their [ProductLocalizationKeyIndex]. Indexes the store misses are built from the product
 * entities and stored. Must run in an action scope, since translations are read through the scoped
 * [LocalizationTranslationsFetcher].
 */
@Singleton
internal class BackendDynamoLocalizedProductLoader @Inject constructor(
    private val transactor: Transactor,
    private val dynamoLocalizableWireCache: DynamoLocalizableWireCache,
    private val indexStore: BackendProductLocalizationKeyIndexStore,
    private val extractor: LocalizableStringExtractor,
    private val productLocalizer: Localizer<Product>,
    private val translationsFetcher: ActionScoped<LocalizationTranslationsFetcher>,
) {
    /** Locale-neutral products: text holds raw column data. Products that do not exist are omitted. */
    fun getRawProductsByTokens(productTokens: Collection<Token<PRODUCT>>): Map<Token<PRODUCT>, Product> {
        return dynamoLocalizableWireCache.getRawEntitiesBatchedToken(
            cacheName = DbBackendProduct.WIRE_CACHE_NAME,
            entityClass = DbBackendProduct::class.java,
            adapter = Product.ADAPTER,
            cacheKeys = productTokens,
        )
    }

    /** Products localized in the current user's locale. Products that do not exist are omitted. */
    fun getProductsByTokens(productTokens: Collection<Token<PRODUCT>>): Map<Token<PRODUCT>, Product> {
        val rawProducts = getRawProductsByTokens(productTokens)
        if (rawProducts.isEmpty()) return mapOf()
        val indexes = getIndexes(rawProducts.keys)
        translationsFetcher.get().prefetch(indexes.keys.map { it.id })
        return rawProducts.entries.mapNotNull { (productToken, rawProduct) ->
            val index = indexes[productToken] ?: return@mapNotNull null
            productToken to productLocalizer.migratingLocalize(dbLocalized = rawProduct, raw = rawProduct, index = index)
        }.toMap()
    }

    private fun getIndexes(productTokens: Set<Token<PRODUCT>>): Map<Token<*>, ProductLocalizationKeyIndex> {
        val stored = indexStore.getAll(productTokens)
        val missingTokens = productTokens.filterNot(stored::containsKey)
        if (missingTokens.isEmpty()) return stored
        val built = buildIndexes(missingTokens)
        indexStore.putAll(built)
        return stored + built
    }

    private fun buildIndexes(productTokens: Collection<Token<PRODUCT>>): Map<Token<*>, ProductLocalizationKeyIndex> {
        return transactor.callReplicaReadOnly { session ->
            session.getByTokens<DbBackendProduct, PRODUCT>(productTokens).associate { product ->
                val entries = product.buildLocalizationKeyIndex(LocalizationKeyIndexBuilder(extractor)).build()
                product.token to indexStore.create(rootToken = product.token, entries = entries)
            }
        }
    }
}
