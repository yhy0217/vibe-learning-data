package com.faire.homepage.critical_restocks

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.homepage.critical_restocks.metrics.CriticalRestocksDlv2BatchDurationMetric
import com.faire.homepage.critical_restocks.metrics.CriticalRestocksDlv2DurationMetric
import com.faire.homepage.critical_restocks.metrics.CriticalRestocksDlv2DurationMetric.Labels.OUTCOME
import com.faire.homepage.critical_restocks.metrics.CriticalRestocksDlv2DurationMetric.Outcome
import com.faire.layout.ranking.LayoutInferenceConsolidatedRankerDLV2ScoringModel
import com.faire.layout.ranking.fromLayoutProduct
import com.faire.product.ProductPriceProvider
import com.faire.proto.data.LayoutProduct
import com.faire.proto.layout.LayoutBrand
import com.faire.proto.layout.LayoutRetailer
import com.faire.ranking.RankingProduct
import com.faire.search.ranking.RealTimeRankingExecutor
import com.faire.search.ranking.model.candidatescore.CandidateScore
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.util.concurrent.TimeUnit

private const val PROMOTED_TYPE = "ORGANIC"
private const val SURFACE_METRIC_LABEL = "critical_restocks"
private const val SCORING_BATCH_SIZE = 50

@Singleton
@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class CriticalRestocksDlv2Scorer @Inject constructor(
    private val productPriceProvider: ProductPriceProvider,
    private val rankingContextFactory: CriticalRestocksRankingContext.Factory,
    private val dlv2ScoringModelFactory: LayoutInferenceConsolidatedRankerDLV2ScoringModel.Factory,
    private val realTimeRankingExecutor: RealTimeRankingExecutor,
    private val clock: Clock,
) {
    fun score(
        requestId: String,
        retailer: LayoutRetailer,
        products: Collection<LayoutProduct>,
        brands: Map<Token<BRAND>, LayoutBrand>,
    ): Map<Token<PRODUCT>, Double> {
        if (products.isEmpty()) return mapOf()

        val startedAtNanos = clock.nanoTime()
        val scores = runCatching { scoreCandidates(requestId, retailer, products, brands) }
        val outcome = if (scores.isSuccess) Outcome.SCORED else Outcome.FAILED
        CriticalRestocksDlv2DurationMetric.record(millisSince(startedAtNanos), OUTCOME withValue outcome)
        return scores.getOrThrow()
    }

    private fun scoreCandidates(
        requestId: String,
        retailer: LayoutRetailer,
        products: Collection<LayoutProduct>,
        brands: Map<Token<BRAND>, LayoutBrand>,
    ): Map<Token<PRODUCT>, Double> {
        val rankingProducts = products.mapIndexed { index, product ->
            RankingProduct.fromLayoutProduct(
                layoutProduct = product,
                productPriceProvider = productPriceProvider,
                candidateIndex = index,
            )
        }
        val context = rankingContextFactory.create(
            requestId = requestId,
            products = rankingProducts,
            retailer = retailer,
            brands = brands,
        )
        val model = dlv2ScoringModelFactory.create(
            context = context,
            promotedType = PROMOTED_TYPE,
            isLoggedInMetricLabel = true,
            surfaceMetricLabel = SURFACE_METRIC_LABEL,
        )
        val scores = realTimeRankingExecutor
            .parallelMap(rankingProducts.chunked(SCORING_BATCH_SIZE), logExceptions = false) { chunk ->
                val batchStartedAtNanos = clock.nanoTime()
                val batchScores = model.batchScoreCandidates(chunk)
                CriticalRestocksDlv2BatchDurationMetric.record(millisSince(batchStartedAtNanos))
                chunk.zip(batchScores)
            }
            .flatten()
        return scores.associate { (product, score) ->
            product.token to (score.getTypedScore() as CandidateScore.Score.Known).score
        }
    }

    private fun millisSince(startedAtNanos: Long): Long =
        TimeUnit.NANOSECONDS.toMillis(clock.nanoTime() - startedAtNanos)
}
