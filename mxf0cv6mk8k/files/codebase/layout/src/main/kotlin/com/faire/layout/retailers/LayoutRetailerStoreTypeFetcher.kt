package com.faire.layout.retailers

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.cache.CacheSerializationPerformance
import com.faire.core.cache.CaffeineProvider
import com.faire.core.cache.getWithRedisCaching
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.RetailerGoogleSearchKnowledgeGraphMetadataQueries
import com.faire.layout.persistence.StyleQuizQueries
import com.faire.persistence.Transactor
import com.faire.retailers.RetailerKnowledgeGraphStoreTypesProvider
import com.faire.retailers.RetailerStoreTypeDynamoBackedDataProvider
import com.faire.retailers.RetailerStoreTypeFetcher
import com.faire.retailers.style_quiz.StyleQuizStoreTypeData.Companion.AMBIGUOUS_STORE_TYPES
import com.google.inject.TypeLiteral
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

@Singleton
internal class LayoutRetailerStoreTypeFetcher @Inject constructor(
    private val transactor: Transactor,
    private val retailerStoreTypeDynamoBackedDataProvider: RetailerStoreTypeDynamoBackedDataProvider,
    private val retailerKnowledgeGraphStoreTypesProvider: RetailerKnowledgeGraphStoreTypesProvider,
    caffeineProvider: CaffeineProvider,
) : RetailerStoreTypeFetcher {
    override fun getStoreType(retailerToken: Token<RETAILER>): String? {
        return retailerStoreTypeCache[retailerToken.id]?.storeType
    }

    override fun getStoreTypes(retailerTokens: Set<Token<RETAILER>>): Map<Token<RETAILER>, String?> {
        TODO("Not yet implemented")
    }

    override fun invalidateRetailerStoreTypeCache(retailerToken: Token<RETAILER>) {
        TODO("Not yet implemented")
    }

    override fun getStyleQuizStoreType(retailerToken: Token<RETAILER>): String? {
        return transactor.callReplicaReadOnly { session ->
            StyleQuizQueries.findLatestStoreType(session, retailerToken)
        }
    }

    private fun getInferredStoreType(knowledgeGraphType: String?): String? {
        if (knowledgeGraphType == null) return null

        // Types for local businesses typically follow the format "(something) in (location)"
        val cleanedKnowledgeGraphType = if (knowledgeGraphType.contains(" in ")) {
            knowledgeGraphType.splitToSequence(" in ").first().trim { it <= ' ' }.lowercase()
        } else {
            knowledgeGraphType.lowercase()
        }

        return retailerKnowledgeGraphStoreTypesProvider.get(cleanedKnowledgeGraphType)
    }

    private val retailerStoreTypeCache = caffeineProvider.getWithRedisCaching<String, CachedRetailerStoreType>(
        expireAfter = Duration.ofHours(4),
        cacheName = "RetailerStoreTypeResolver.retailerStoreTypeCache",
        valueTypeLiteral = object : TypeLiteral<CachedRetailerStoreType>() {},
        batchLoadFunction = { loadRetailerStoreType(it) },
        maximumSize = 25_000L,
        serializerPerformanceMode = CacheSerializationPerformance.STANDARD,
        productArea = ProductArea.RETAILER_PROFILE_INFO,
    )

    private fun loadRetailerStoreType(retailerTokens: Set<String>): Map<String, CachedRetailerStoreType> {
        return retailerTokens.associateWith { retailerToken ->
            val retailerTokenWithType = retailerToken.toToken<RETAILER>()
            val inferredStoreType = transactor.callReplicaReadOnly { session ->
                RetailerGoogleSearchKnowledgeGraphMetadataQueries
                    .getLastMetadataTypeForRetailer(session, retailerTokenWithType)?.let { getInferredStoreType(it) }
            }

            val prioritizedStoreTypes = listOfNotNull(
                getStyleQuizStoreType(retailerTokenWithType),
                inferredStoreType,
                retailerStoreTypeDynamoBackedDataProvider.getStoreType(retailerTokenWithType),
            )

            val selectedStoreType = prioritizedStoreTypes.firstOrNull { it.lowercase() !in AMBIGUOUS_STORE_TYPES }
                ?: prioritizedStoreTypes.firstOrNull()

            CachedRetailerStoreType(selectedStoreType)
        }
    }

    private data class CachedRetailerStoreType(val storeType: String?)
}
