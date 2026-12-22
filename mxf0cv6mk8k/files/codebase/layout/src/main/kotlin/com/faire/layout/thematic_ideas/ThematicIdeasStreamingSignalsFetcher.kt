package com.faire.layout.thematic_ideas

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.inference.features.NonFeatureTypes
import com.faire.inference.features.StreamingFeatureStore
import com.faire.proto.inference.streaming.StreamingCartedProduct
import com.squareup.wire.Message
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val STREAMING_FETCH_CHUNK_SIZE = 100
private val logger = Logger.getLogger(ProductArea.RECOMMENDATIONS_INFRASTRUCTURE)

internal data class ThematicIdeasStreamingSignals(
    val clickedProductTokens: List<String>,
    val searchQueries: List<String>,
    val cartedProductTokens: List<String>,
)

@Singleton
@TagProductArea(ProductArea.RECOMMENDATIONS_INFRASTRUCTURE)
internal class ThematicIdeasStreamingSignalsFetcher @Inject constructor(
    private val streamingFeatureStore: StreamingFeatureStore,
) {
    fun fetch(retailerTokens: Set<Token<RETAILER>>): Map<Token<RETAILER>, ThematicIdeasStreamingSignals> {
        val identifiers = retailerTokens.map { it.id }
        val clicked = fetchAllOrEmpty(NonFeatureTypes.ClickedProducts, identifiers)
        val queries = fetchAllOrEmpty(NonFeatureTypes.SearchedQueries, identifiers)
        val carted = fetchAllOrEmpty(NonFeatureTypes.CartedProducts, identifiers)

        return retailerTokens.associateWith { retailerToken ->
            val id = retailerToken.id
            ThematicIdeasStreamingSignals(
                clickedProductTokens = clicked[id]?.clickedProducts.orEmpty()
                    .newestFirstDistinct({ it.timestamp?.seconds }) { it.product.productToken },
                searchQueries = queries[id]?.searchedQueries.orEmpty()
                    .newestFirstDistinct({ it.timestamp?.seconds }) {
                        ThematicIdeasGenerationDataSizer.truncateSearchQuery(it.query.trim()).trimEnd()
                    }
                    .take(ThematicIdeasGenerationDataSizer.MAX_SEARCH_QUERIES),
                cartedProductTokens = carted[id]?.cartedProducts.orEmpty().toCartedProductTokens(),
            )
        }
    }

    private fun <T : Message<T, *>> fetchAllOrEmpty(
        type: NonFeatureTypes<T>,
        identifiers: List<String>,
    ): Map<String, T> {
        return try {
            fetchAll(type, identifiers)
        } catch (e: Exception) {
            logger.warn(
                e,
                "Failed to fetch thematic ideas streaming signals",
                CustomLogDetails.metadata(
                    "identifierCount" to identifiers.size,
                    "nonFeatureType" to (type::class.simpleName ?: ""),
                ),
            )
            mapOf()
        }
    }

    private fun <T : Message<T, *>> fetchAll(type: NonFeatureTypes<T>, identifiers: List<String>): Map<String, T> {
        return identifiers.chunked(STREAMING_FETCH_CHUNK_SIZE)
            .flatMap { chunk -> streamingFeatureStore.getNonFeature(type, chunk).entries }
            .associate { it.key to it.value }
    }

    private fun List<StreamingCartedProduct>.toCartedProductTokens(): List<String> {
        return asSequence()
            .sortedByDescending { it.timestamp?.seconds ?: 0 }
            .distinctBy { it.product.productToken }
            .filter { it.product.productToken.isNotEmpty() }
            .filter { it.product.isCheckedOut || (it.product.quantity ?: 1) > 0 }
            .map { it.product.productToken }
            .toList()
    }

    private fun <T> List<T>.newestFirstDistinct(timestampSeconds: (T) -> Long?, value: (T) -> String): List<String> {
        return asSequence()
            .sortedByDescending { timestampSeconds(it) ?: 0 }
            .map(value)
            .filter { it.isNotEmpty() }
            .distinct()
            .toList()
    }
}
