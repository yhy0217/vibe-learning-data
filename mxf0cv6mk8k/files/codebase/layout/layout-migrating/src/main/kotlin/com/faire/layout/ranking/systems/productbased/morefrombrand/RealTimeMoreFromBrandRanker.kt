package com.faire.layout.ranking.systems.productbased.morefrombrand

import com.faire.layout.ranking.systems.productbased.morefrombrand.model.MoreFromBrandCandidateScorerFactory
import com.faire.layout.ranking.systems.productbased.morefrombrand.model.MoreFromBrandVisualRelevancePenaltyBoostTransformerFactory
import com.faire.ranking.RankingProduct
import com.faire.search.funnel.metrics.SearchFunnelRequestLatencyRecorder
import com.faire.search.ranking.RealTimeRanker
import com.faire.search.ranking.model.TwoPassModelExecutorService
import io.opentracing.Tracer
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class RealTimeMoreFromBrandRanker @Inject internal constructor(
    moreFromBrandCandidateScorerFactory: MoreFromBrandCandidateScorerFactory,
    moreFromBrandVisualRelevancePenaltyBoostTransformerFactory: MoreFromBrandVisualRelevancePenaltyBoostTransformerFactory,
    modelExecutorServiceFactory: TwoPassModelExecutorService.Factory<MoreFromBrandRankingContext, RankingProduct>,
    tracer: Tracer,
    searchFunnelRequestLatencyRecorder: SearchFunnelRequestLatencyRecorder,
) : RealTimeRanker<MoreFromBrandRankingContext, RankingProduct>(
    modelExecutorService = modelExecutorServiceFactory.create(
        scorerFactory = moreFromBrandCandidateScorerFactory,
        transformerFactories = listOf(moreFromBrandVisualRelevancePenaltyBoostTransformerFactory),
    ),
    tracer = tracer,
    searchFunnelRequestLatencyRecorder = searchFunnelRequestLatencyRecorder,
)
