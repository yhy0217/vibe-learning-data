package com.faire.prepack

import com.faire.common.Token
import com.faire.common.TokenType.PREPACK
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.cache.CacheSerializationPerformance
import com.faire.core.cache.CaffeineProvider
import com.faire.core.cache.getWithRedisCaching
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.CurrentUser
import com.faire.localization.LocaleKey
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.prepack.PrePackUtils.DataLoader.PrePackUtilsProduct.PrePackUtilsProductOption
import com.faire.product.DbBackendProductOption
import com.faire.proto.data.ProductCollection
import com.faire.yawn.project.YawnProjection
import com.google.inject.TypeLiteral
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped
import org.hibernate.sql.JoinType
import org.joda.time.DateTime
import java.time.Duration

@Singleton
internal class BackendPrePackUtilsDataLoader @Inject internal constructor(
    @CurrentUser private val localeKeyProvider: ActionScoped<LocaleKey>,
    private val caffeineProvider: CaffeineProvider,
    private val transactor: Transactor,
) : PrePackUtils.DataLoader {
    private val productCollectionCache = caffeineProvider.getWithRedisCaching(
        expireAfter = Duration.ofHours(8L),
        cacheName = "BackendProductCollectionCache",
        valueTypeLiteral = object : TypeLiteral<ProductCollectionCacheValue>() {},
        batchLoadFunction = ::getProductCollectionCacheValues,
        maximumSize = 50_000,
        serializerPerformanceMode = CacheSerializationPerformance.STANDARD,
        productArea = ProductArea.PREPACKS,
    )

    override fun findPrepackDataByProductOptionPrimaryKey(
        session: ReadSession,
        products: Collection<PrePackUtils.DataLoader.PrePackUtilsProduct>,
    ): Sequence<PrePackUtils.DataLoader.PrepackData> {
        return queryByIdPrePackData(products, session)
    }

    private fun queryByIdPrePackData(
        products: Collection<PrePackUtils.DataLoader.PrePackUtilsProduct>,
        session: ReadSession,
    ): Sequence<PrePackUtils.DataLoader.PrepackData> {
        if (products.isEmpty()) {
            return sequenceOf()
        }

        val results = getProductOptionsById(products)
        return results.keys.asSequence()
            .filterIsInstance<Id<DbBackendProductOption>>()
            .chunked(200) { productOptionIdsChunk ->
                findPrepackDataByProductOptionIds(
                    session = session,
                    productOptionIdsChunk = productOptionIdsChunk,
                    productOptionsById = results as Map<Id<DbBackendProductOption>, PrePackUtilsProductOption>,
                )
            }
            .flatten()
    }

    private fun findPrepackDataByProductOptionIds(
        session: ReadSession,
        productOptionIdsChunk: List<Id<DbBackendProductOption>>,
        productOptionsById:
        Map<Id<DbBackendProductOption>, PrePackUtilsProductOption>,
    ): List<PrePackUtils.DataLoader.PrepackData> {
        val collectionItems = session.createYawnProjectedCriteria(DbBackendProductCollectionItemTable) { collectionItems ->
            val collections = join(collectionItems.productCollection)
            val productOptions = join(collectionItems._productOption)

            addIn(productOptions.id, productOptionIdsChunk)
            addEq(collections.state, ProductCollection.State.PUBLISHED)

            project(
                BackendPrePackUtilsDataLoader_CollectionItemQueryResultProjection.create(
                    collectionId = collections.id,
                    productOptionId = productOptions.id,
                    itemQuantity = collectionItems.quantity,
                ),
            )
        }.list()
        val localeId = localeKeyProvider.get().toLocaleId()
        val collections = productCollectionCache.getAll(
            collectionItems.mapToSet { ProductCollectionCacheKey(it.collectionId, localeId) },
        )
        return collectionItems.map { queryResult ->
            val cacheKey = ProductCollectionCacheKey(queryResult.collectionId, localeId)
            val collection = collections.getValue(cacheKey)
            val productOption = productOptionsById.getValue(queryResult.productOptionId)
            PrePackUtils.DataLoader.PrepackData(
                collectionToken = collection.collectionToken,
                collectionState = collection.collectionState,
                collectionCreatedAt = collection.collectionCreatedAt,
                collectionUpdatedAt = collection.collectionUpdatedAt,
                collectionTranslatedName = collection.collectionTranslatedName,
                collectionUntranslatedName = collection.collectionUntranslatedName,
                collectionDescription = collection.collectionDescription,
                itemProductOptionToken = productOption.token.toToken(),
                itemProductToken = productOption.productToken,
                itemQuantity = queryResult.itemQuantity,
            )
        }
    }

    private fun getProductCollectionCacheValues(
        productCollectionCacheKeys: Set<ProductCollectionCacheKey>,
    ): Map<ProductCollectionCacheKey, ProductCollectionCacheValue> {
        return transactor.callReplicaReadOnly { session ->
            productCollectionCacheKeys.groupBy { it.localeId }
                .flatMap { (localeId, keys) ->
                    session.createYawnProjectedCriteria(DbBackendProductCollectionTable) { collections ->
                        // Keep locale filtering on the join so collections without translations still load.
                        val localizedData = join(collections.localizedData, JoinType.LEFT_OUTER_JOIN) { localizedData ->
                            addEq(localizedData.localeId, localeId)
                        }
                        val nameTranslations = join(localizedData.nameTranslation, JoinType.LEFT_OUTER_JOIN)

                        addIn(collections.id, keys.mapToSet { it.collectionId })

                        project(
                            BackendPrePackUtilsDataLoader_ProductCollectionCacheValueProjection.create(
                                collectionId = collections.id,
                                collectionToken = collections.token,
                                collectionState = collections.state,
                                collectionCreatedAt = collections.createdAt,
                                collectionUpdatedAt = collections.updatedAt,
                                collectionTranslatedName = nullable(nameTranslations.text),
                                collectionUntranslatedName = collections.name,
                                collectionDescription = collections.description,
                            ),
                        )
                    }.list()
                        .map { result -> ProductCollectionCacheKey(result.collectionId, localeId) to result }
                }
                .associate { it.first to it.second }
        }
    }

    @YawnProjection
    internal data class CollectionItemQueryResult(
        val collectionId: Id<DbBackendProductCollection>,
        val productOptionId: Id<DbBackendProductOption>,
        val itemQuantity: Long,
    )

    private data class ProductCollectionCacheKey(
        val collectionId: Id<DbBackendProductCollection>,
        val localeId: String,
    )

    @YawnProjection
    internal data class ProductCollectionCacheValue(
        val collectionId: Id<DbBackendProductCollection>,
        val collectionToken: Token<PREPACK>,
        val collectionState: ProductCollection.State,
        val collectionCreatedAt: DateTime,
        val collectionUpdatedAt: DateTime,
        val collectionTranslatedName: String?,
        val collectionUntranslatedName: String?,
        val collectionDescription: String?,
    )
}
