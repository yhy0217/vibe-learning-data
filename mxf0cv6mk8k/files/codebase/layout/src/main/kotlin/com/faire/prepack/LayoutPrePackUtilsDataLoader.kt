package com.faire.prepack

import com.faire.common.Token
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.core.cache.CacheSerializationPerformance
import com.faire.core.cache.RedisOnlyCacheProvider
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbProductCollectionItemTable
import com.faire.layout.persistence.DbProductCollectionTable
import com.faire.layout.persistence.DbProductCollection_DbLocalizedDataTable
import com.faire.localization.LocaleKey
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.ProductCollection
import com.faire.yawn.project.YawnProjection
import com.google.inject.TypeLiteral
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import java.time.Duration

@Singleton
@TagProductArea(ProductArea.PREPACKS)
internal class LayoutPrePackUtilsDataLoader @Inject constructor(
    redisOnlyCacheProvider: RedisOnlyCacheProvider,
    private val transactor: Transactor,
) : PrePackUtils.DataLoader {
    private val prePackDataCache = redisOnlyCacheProvider.getRedisLoadingCache(
        expireAfter = Duration.ofHours(24),
        cacheName = "LayoutPrePackDataCache",
        valueTypeLiteral = object : TypeLiteral<List<PrePackUtils.DataLoader.PrepackData>>() {},
        loader = ::loadPrePackSummary,
        cacheSerializationPerformance = CacheSerializationPerformance.STANDARD,
        productArea = ProductArea.PREPACKS,
    )

    override fun findPrepackDataByProductOptionPrimaryKey(
        session: ReadSession,
        products: Collection<PrePackUtils.DataLoader.PrePackUtilsProduct>,
    ): Sequence<PrePackUtils.DataLoader.PrepackData> {
        return getPrepackDataByProductTokens(products.map { it.productToken }).asSequence()
    }

    fun getPrepackDataByProductTokens(
        productTokens: Collection<Token<PRODUCT>>,
    ): List<PrePackUtils.DataLoader.PrepackData> {
        if (productTokens.isEmpty()) {
            return listOf()
        }

        return prePackDataCache.getAll(productTokens)
            .flatMap { it.value }
    }

    private fun findCollectionsByToken(
        session: ReadSession,
        collectionTokens: Set<Token<PREPACK>>,
        localeKey: LocaleKey? = null,
    ): Map<Token<PREPACK>, CollectionResult> {
        val collectionsByToken = collectionTokens.chunked(200).flatMap { collectionTokensChunk ->
            session.createYawnProjectedCriteria(DbProductCollectionTable) { collections ->
                addIn(collections.token, collectionTokensChunk)
                project(
                    LayoutPrePackUtilsDataLoader_CollectionProjectionProjection.create(
                        collectionToken = collections.token,
                        name = collections.name,
                        description = collections.description,
                        sourceCreatedAt = collections.sourceCreatedAt,
                        sourceUpdatedAt = collections.sourceUpdatedAt,
                    ),
                )
            }.list()
        }.associateBy { it.collectionToken }

        val localizedNamesByToken = localeKey?.let {
            findLocalizedNames(session, collectionTokens, localeKeysFor(it))
        } ?: mapOf()

        return collectionsByToken.mapValues { (token, collection) ->
            CollectionResult(
                collectionToken = collection.collectionToken,
                name = collection.name,
                description = collection.description,
                sourceCreatedAt = collection.sourceCreatedAt,
                sourceUpdatedAt = collection.sourceUpdatedAt,
                translatedName = localizedNamesByToken[token],
            )
        }
    }

    private fun findLocalizedNames(
        session: ReadSession,
        collectionTokens: Set<Token<PREPACK>>,
        localeKeys: List<LocaleKey>,
    ): Map<Token<PREPACK>, String> {
        val localizedData = collectionTokens.chunked(200).flatMap { collectionTokensChunk ->
            session.createYawnProjectedCriteria(DbProductCollection_DbLocalizedDataTable) { data ->
                addIn(data.cid.productCollectionToken, collectionTokensChunk)
                addIn(data.cid.localeId, localeKeys)
                project(
                    LayoutPrePackUtilsDataLoader_LocalizedNameProjectionProjection.create(
                        productCollectionToken = data.cid.productCollectionToken,
                        localeId = data.cid.localeId,
                        name = data.name,
                    ),
                )
            }.list()
        }.groupBy { it.productCollectionToken }

        return localizedData.mapNotNull { (token, data) ->
            localeKeys.firstNotNullOfOrNull { localeKey ->
                data.firstOrNull { it.localeId == localeKey }
            }?.name?.let { token to it }
        }.toMap()
    }

    private fun localeKeysFor(localeKey: LocaleKey): List<LocaleKey> {
        val normalizedLocaleKey = if (localeKey == LocaleKey.GIBBERISH || localeKey == LocaleKey.STRING_ID) {
            LocaleKey.ENGLISH
        } else {
            localeKey
        }
        return listOfNotNull(normalizedLocaleKey, normalizedLocaleKey.broadenKeyScope()).distinct()
    }

    private fun loadPrePackSummary(
        productTokens: Set<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, List<PrePackUtils.DataLoader.PrepackData>> {
        val prePackData = transactor.callPrimaryReadOnly { session ->
            productTokens
                .chunked(200)
                .flatMap { productTokensChunk ->
                    findPrepackDataByProductTokensAndStates(
                        session = session,
                        productTokensChunk = productTokensChunk,
                        states = listOf(ProductCollection.State.PUBLISHED),
                    )
                }
                .groupBy { it.itemProductToken }
        }

        return productTokens.associateWith { prePackData[it] ?: listOf() }
    }

    fun invalidateCache(productTokens: Collection<Token<PRODUCT>>) {
        if (productTokens.isEmpty()) {
            return
        }

        prePackDataCache.deleteAllAsync(productTokens.toList()).get()
    }

    fun getPrepackDataByProductTokensForStates(
        productTokens: Collection<Token<PRODUCT>>,
        states: List<ProductCollection.State>,
        localeKey: LocaleKey,
    ): List<PrePackUtils.DataLoader.PrepackData> {
        if (productTokens.isEmpty()) {
            return listOf()
        }

        return transactor.callReplicaReadOnly { session ->
            productTokens.chunked(200).flatMap { productTokensChunk ->
                findPrepackDataByProductTokensAndStates(
                    session = session,
                    productTokensChunk = productTokensChunk,
                    states = states,
                    localeKey = localeKey,
                )
            }
        }
    }

    private fun findPrepackDataByProductTokensAndStates(
        session: ReadSession,
        productTokensChunk: List<Token<PRODUCT>>,
        states: List<ProductCollection.State>,
        localeKey: LocaleKey? = null,
    ): List<PrePackUtils.DataLoader.PrepackData> {
        val itemResults = session.createYawnProjectedCriteria(DbProductCollectionItemTable) { productCollectionItems ->
            addIn(productCollectionItems.productCollectionState, states)
            addIn(productCollectionItems.productToken, productTokensChunk)
            project(
                LayoutPrePackUtilsDataLoader_QueryResultProjection.create(
                    collectionToken = productCollectionItems.productCollectionToken,
                    collectionState = productCollectionItems.productCollectionState,
                    itemQuantity = productCollectionItems.quantity,
                    itemProductOptionToken = productCollectionItems.productOptionToken,
                    itemProductToken = productCollectionItems.productToken,
                ),
            )
        }.list()

        if (itemResults.isEmpty()) {
            return listOf()
        }

        val collectionsByToken = findCollectionsByToken(
            session = session,
            collectionTokens = itemResults.mapToSet { it.collectionToken },
            localeKey = localeKey,
        )

        return itemResults.map { queryResult ->
            val collection = collectionsByToken[queryResult.collectionToken]
            PrePackUtils.DataLoader.PrepackData(
                collectionToken = queryResult.collectionToken,
                collectionState = queryResult.collectionState,
                collectionCreatedAt = collection?.sourceCreatedAt ?: DateTime(0),
                collectionUpdatedAt = collection?.sourceUpdatedAt ?: DateTime(0),
                collectionTranslatedName = collection?.translatedName,
                collectionUntranslatedName = collection?.name,
                collectionDescription = collection?.description,
                itemProductOptionToken = queryResult.itemProductOptionToken,
                itemProductToken = queryResult.itemProductToken,
                itemQuantity = queryResult.itemQuantity,
            )
        }
    }

    @YawnProjection
    data class QueryResult(
        val collectionToken: Token<PREPACK>,
        val collectionState: ProductCollection.State,
        val itemProductOptionToken: Token<PRODUCT_OPTION>,
        val itemProductToken: Token<PRODUCT>,
        val itemQuantity: Long = 0,
    )

    @YawnProjection
    data class CollectionProjection(
        val collectionToken: Token<PREPACK>,
        val name: String?,
        val description: String?,
        val sourceCreatedAt: DateTime?,
        val sourceUpdatedAt: DateTime?,
    )

    @YawnProjection
    data class LocalizedNameProjection(
        val productCollectionToken: Token<PREPACK>,
        val localeId: LocaleKey,
        val name: String?,
    )

    data class CollectionResult(
        val collectionToken: Token<PREPACK>,
        val name: String?,
        val description: String?,
        val sourceCreatedAt: DateTime?,
        val sourceUpdatedAt: DateTime?,
        val translatedName: String? = null,
    )
}
