package com.faire.seo

import com.faire.common.mapNotNullToSet
import com.faire.common.mapToSet
import com.faire.core.cache.CacheSerializationPerformance
import com.faire.core.cache.CaffeineProvider
import com.faire.core.cache.getWithRedisCaching
import com.faire.core.localization.DynamoLocalizedFieldFetcher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbTaxonomyType
import com.faire.layout.persistence.TaxonomyTypeQueries
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.faire.taxonomy.TaxonomyDynamoReadGate
import com.faire.taxonomy.metrics.TaxonomyLegacyLocalizedDataReadMetric
import com.faire.taxonomy.metrics.TaxonomyLegacyLocalizedDataReadMetric.Root
import com.faire.taxonomy.metrics.TaxonomyLegacyLocalizedDataReadMetric.Site
import com.google.inject.TypeLiteral
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

/**
 * Mirrors `BackendProductTypeDisplayNameResolver` against the replicated taxonomy tables: English and the
 * pseudo-locales keep the group name, other locales read the Dynamo translation and then the CRDB localized data.
 * Uses an explicit bulk query for localized rows to avoid the N+1 that
 * `taxonomyType.getDataForLocale` would trigger on the SEO hot path.
 */
@Singleton
@TagProductArea(ProductArea.SEO)
internal class LayoutProductTypeDisplayNameResolver @Inject internal constructor(
    caffeineProvider: CaffeineProvider,
    private val transactor: Transactor,
    private val dynamoLocalizedFieldFetcher: DynamoLocalizedFieldFetcher,
    private val productTypeSlugToGroupNameCache: ProductTypeSlugToGroupNameCache,
) : ProductTypeDisplayNameResolver {

    private val localizedGroupNameCache = caffeineProvider.getWithRedisCaching(
        expireAfter = Duration.ofDays(1),
        cacheName = "LayoutProductTypeDisplayNameResolver.localizedGroupName",
        valueTypeLiteral = object : TypeLiteral<String>() {},
        batchLoadFunction = ::batchLoadLocalizedGroupNames,
        maximumSize = CaffeineProvider.DEFAULT_MAX_SIZE,
        serializerPerformanceMode = CacheSerializationPerformance.STANDARD,
        productArea = ProductArea.SEO,
    )

    override fun getProductTypeDisplayNameForGroupName(groupName: String, localeKey: LocaleKey): String {
        return localizedGroupNameCache[CacheKey(groupName, localeKey)]?.takeIf { it.isNotBlank() } ?: groupName
    }

    override fun getProductTypeDisplayNameForSlug(
        c3PathIdentifier: String,
        productTypeSlug: String,
        localeKey: LocaleKey,
    ): String? {
        return productTypeSlugToGroupNameCache.getSlugsToGroupNames(c3PathIdentifier)[productTypeSlug.lowercase()]
            ?.let { groupName -> getProductTypeDisplayNameForGroupName(groupName, localeKey) }
    }

    private fun batchLoadLocalizedGroupNames(cacheKeys: Set<CacheKey>): Map<CacheKey, String> {
        val (entityReadKeys, localizedKeys) = cacheKeys.partition {
            TaxonomyDynamoReadGate.shouldReadTaxonomyFromEntity(it.localeId)
        }
        val entityReadGroupNames = entityReadKeys.associateWith { "" }
        if (localizedKeys.isEmpty()) return entityReadGroupNames
        return entityReadGroupNames + transactor.callReplicaReadOnly { session ->
            val groupNames = localizedKeys.mapToSet { it.groupName }
            val taxonomyTypesByGroupName = TaxonomyTypeQueries.findByGroupNames(session, groupNames)
                .associateBy { it.groupName }

            val dynamoGroupNamesByLocale = localizedKeys.mapToSet { it.localeId }.associateWith { localeKey ->
                dynamoLocalizedFieldFetcher.fetchLocalizedFieldsFromDynamo(
                    entities = taxonomyTypesByGroupName.values,
                    sourceProperty = DbTaxonomyType::groupName,
                    localeKey = localeKey,
                )
            }
            val dynamoGroupNamesByKey = localizedKeys.mapNotNull { cacheKey ->
                taxonomyTypesByGroupName[cacheKey.groupName]?.let { taxonomyType ->
                    dynamoGroupNamesByLocale.getValue(cacheKey.localeId)[taxonomyType.token]
                        ?.ifBlank { null }
                        ?.let { cacheKey to it }
                }
            }.toMap()

            val crdbTokens = localizedKeys.filterNot { it in dynamoGroupNamesByKey }
                .mapNotNullToSet { taxonomyTypesByGroupName[it.groupName]?.token }
            val localizedRowsByToken = if (crdbTokens.isEmpty()) {
                mapOf()
            } else {
                TaxonomyTypeQueries.findLocalizedDataByTokens(session, crdbTokens)
                    .groupBy { it.cid.taxonomyTypeToken }
            }

            localizedKeys.associateWith { cacheKey ->
                dynamoGroupNamesByKey[cacheKey]?.let { return@associateWith it }
                val taxonomyType = taxonomyTypesByGroupName[cacheKey.groupName]
                    ?: return@associateWith ""
                TaxonomyLegacyLocalizedDataReadMetric.increment(Site.ENTITY_LOCALIZED_DATA, Root.TAXONOMY_TYPE)
                val rows = localizedRowsByToken[taxonomyType.token] ?: return@associateWith ""
                // Mirrors DbLocalizableEntity.getDataForLocale: exact match first, then broaden.
                val localizedData = rows.firstOrNull { it.localeKey == cacheKey.localeId }
                    ?: cacheKey.localeId.broadenKeyScope()?.let { broadened ->
                        rows.firstOrNull { it.localeKey == broadened }
                    }
                localizedData?.groupName ?: ""
            }
        }
    }

    internal data class CacheKey(
        val groupName: String,
        val localeId: LocaleKey,
    )
}
