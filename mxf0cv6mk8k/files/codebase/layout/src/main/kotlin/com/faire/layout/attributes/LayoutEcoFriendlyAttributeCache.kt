package com.faire.layout.attributes

import com.faire.common.mapToSet
import com.faire.core.cache.CacheSerializationPerformance
import com.faire.core.cache.CaffeineProvider
import com.faire.core.cache.getWithRedisCaching
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.TaxonomyQueries
import com.faire.layout.taxonomy.LayoutLocalizedTaxonomyFetcher
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.faire.settings.Settings
import com.faire.taxonomy.EcoFriendlyAttributeCache
import com.faire.taxonomy.EcoFriendlyAttributeCache.EcoFriendlyAttributeCacheKey
import com.faire.taxonomy.EcoFriendlyAttributeCache.EcoFriendlyAttributeData
import com.faire.taxonomy.EcoFriendlyAttributeCache.EcoFriendlyAttributeValueData
import com.faire.taxonomy.EcoFriendlyTaxonomyUtils
import com.faire.taxonomy.TaxonomyCoreSettings.USE_V2_SERIALIZER_FOR_ECO_FRIENDLY_ATTRIBUTE_CACHE_261014
import com.github.benmanes.caffeine.cache.LoadingCache
import com.google.inject.TypeLiteral
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

@Singleton
@TagProductArea(ProductArea.ECO_FRIENDLY)
internal class LayoutEcoFriendlyAttributeCache @Inject internal constructor(
    private val ecoFriendlyTaxonomyUtils: EcoFriendlyTaxonomyUtils,
    private val transactor: Transactor,
    private val settings: Settings,
    private val localizedTaxonomyFetcher: LayoutLocalizedTaxonomyFetcher,
    caffeineProvider: CaffeineProvider,
) : EcoFriendlyAttributeCache {
    override fun getAttributeAndValueData(localeKey: LocaleKey): Set<EcoFriendlyAttributeData> {
        val cacheKey = EcoFriendlyAttributeCacheKey(localeKey)
        return activeCache()[cacheKey] ?: setOf()
    }

    override fun invalidateAll() {
        legacyEcoFriendlyAttributeDataCache.invalidateAll()
        ecoFriendlyAttributeDataCache.invalidateAll()
    }

    private fun activeCache(): LoadingCache<
        EcoFriendlyAttributeCacheKey,
        Set<EcoFriendlyAttributeData>,
        > = if (settings.get(USE_V2_SERIALIZER_FOR_ECO_FRIENDLY_ATTRIBUTE_CACHE_261014)) {
        ecoFriendlyAttributeDataCache
    } else {
        legacyEcoFriendlyAttributeDataCache
    }

    private val legacyEcoFriendlyAttributeDataCache = caffeineProvider.getWithRedisCaching(
        expireAfter = Duration.ofDays(1),
        cacheName = "EcoFriendlyAttributeCache.ecoFriendlyAttributeDataCache",
        valueTypeLiteral = object : TypeLiteral<Set<EcoFriendlyAttributeData>>() {},
        batchLoadFunction = ::loadEcoFriendlyAttributeDataCache,
        maximumSize = 250L,
        serializerPerformanceMode = CacheSerializationPerformance.STANDARD,
        productArea = ProductArea.TAXONOMY,
    )

    private val ecoFriendlyAttributeDataCache = caffeineProvider.getWithRedisCaching(
        expireAfter = Duration.ofDays(1),
        cacheName = "EcoFriendlyAttributeCache.ecoFriendlyAttributeDataCache2",
        valueTypeLiteral = object : TypeLiteral<Set<EcoFriendlyAttributeData>>() {},
        batchLoadFunction = ::loadEcoFriendlyAttributeDataCache,
        // cache key is locale
        maximumSize = 100L,
        serializerPerformanceMode = CacheSerializationPerformance.V2,
        productArea = ProductArea.TAXONOMY,
    )

    private fun fetchAttributesAndValues(localeKey: LocaleKey): Set<EcoFriendlyAttributeData> {
        val ecoFriendlyAttributeTokens = ecoFriendlyTaxonomyUtils.ecoFriendlyTaxonomyAttributeTokens()
        return transactor.callReplicaReadOnly { session ->
            val dbTaxonomyAttributes = TaxonomyQueries.getAttributesByToken(
                session = session,
                tokens = ecoFriendlyAttributeTokens,
                eagerLoadAttributeValues = true,
            )
            val dynamoTexts = localizedTaxonomyFetcher.fetchDynamoAttributeAndValueTexts(
                session = session,
                attributes = dbTaxonomyAttributes,
                localeKey = localeKey,
            )

            dbTaxonomyAttributes.mapToSet { dbAttribute ->
                val attributeValues = dbAttribute.taxonomyAttributeValues.map { attributeValue ->
                    EcoFriendlyAttributeValueData(
                        value = attributeValue.value,
                        localizedName = dynamoTexts.valuesByValueToken[attributeValue.token]
                            ?: attributeValue.getDataForLocale(localeKey)?.value
                            ?: attributeValue.value,
                        token = attributeValue.token,
                        slug = attributeValue.slug,
                    )
                }

                EcoFriendlyAttributeData(
                    name = dbAttribute.name,
                    localizedName = dynamoTexts.namesByAttributeToken[dbAttribute.token]
                        ?: dbAttribute.getDataForLocale(localeKey)?.name
                        ?: dbAttribute.name,
                    token = dbAttribute.token,
                    attributeValues = attributeValues,
                    attributeSlug = dbAttribute.slug,
                )
            }
        }
    }

    private fun loadEcoFriendlyAttributeDataCache(
        cacheKeys: Set<EcoFriendlyAttributeCacheKey>,
    ): Map<EcoFriendlyAttributeCacheKey, Set<EcoFriendlyAttributeData>> {
        return cacheKeys.associateWith { cacheKey ->
            fetchAttributesAndValues(cacheKey.localeKey)
        }
    }
}
