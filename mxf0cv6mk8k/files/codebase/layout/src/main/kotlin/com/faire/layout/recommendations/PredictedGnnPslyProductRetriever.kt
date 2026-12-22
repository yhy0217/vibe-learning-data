package com.faire.layout.recommendations

import com.faire.api.ApiException
import com.faire.api.GatewayTimeoutException
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.proto.ProductArea
import com.faire.events.ImpressionsRecorder
import com.faire.layout.recommendations.metrics.PslyCarouselOutcomeMetric
import com.faire.layout.recommendations.metrics.PslyCarouselOutcomeMetric.Outcome
import com.faire.layout.recommendations.metrics.PslySurface
import com.faire.search.SearchRecommendedProductsClient
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.io.InterruptedIOException
import java.time.Duration

private val logger = Logger.getLogger(ProductArea.RECOMMENDATIONS_INFRASTRUCTURE)
private val slowLogger = SlowLogger(logger)

private const val SEARCH_FAILED_LOG_KEY = "psly-predicted-gnn-search-failed"
private const val MAX_RETRIEVED_PRODUCTS = 150
private val SEARCH_TIMEOUT = Duration.ofMillis(400)

@Singleton
internal class PredictedGnnPslyProductRetriever @Inject constructor(
    private val searchRecommendedProductsClient: SearchRecommendedProductsClient,
) {
    fun retrieve(retailerToken: Token<RETAILER>, surface: PslySurface): List<Token<PRODUCT>> {
        val response = try {
            searchRecommendedProductsClient.getGnnEmbeddingC3FilteredRecommendationsForPsly(
                retailerToken = retailerToken.id,
                requestId = ImpressionsRecorder.generateRequestId(),
                maxNumResults = MAX_RETRIEVED_PRODUCTS,
                timeout = SEARCH_TIMEOUT,
            )
        } catch (e: Exception) {
            slowLogger.warn(
                key = SEARCH_FAILED_LOG_KEY,
                throwable = e,
                messageSupplier = { "PSLY predicted-GNN Search call failed" },
                metadataSupplier = { mapOf(LogMetadataKeys.RETAILER_TOKEN to retailerToken.id) },
            )
            PslyCarouselOutcomeMetric.increment(
                PslyCarouselOutcomeMetric.Labels.SURFACE withValue surface,
                PslyCarouselOutcomeMetric.Labels.OUTCOME withValue
                    if (e.isTimeout()) Outcome.SEARCH_TIMEOUT else Outcome.SEARCH_ERROR,
            )
            return listOf()
        }
        return response.rpcProducts.mapNotNull { it.token?.toToken<PRODUCT>() }
    }
}

private fun Throwable.isTimeout(): Boolean = generateSequence(this) { it.cause }.any { cause ->
    cause is InterruptedIOException ||
        (cause is ApiException && cause.error.statusCode == GatewayTimeoutException.STATUS_CODE)
}
