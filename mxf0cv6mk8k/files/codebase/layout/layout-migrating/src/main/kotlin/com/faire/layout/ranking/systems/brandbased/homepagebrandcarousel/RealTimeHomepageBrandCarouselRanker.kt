package com.faire.layout.ranking.systems.brandbased.homepagebrandcarousel

import com.faire.layout.ranking.systems.brandbased.homepagebrandcarousel.model.HomepageBrandCarouselCandidateScorerFactory
import com.faire.ranking.RankingBrand
import com.faire.search.funnel.metrics.SearchFunnelRequestLatencyRecorder
import com.faire.search.ranking.RealTimeRanker
import com.faire.search.ranking.model.TwoPassModelExecutorService
import io.opentracing.Tracer
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Ranker for homepage brand carousels
 */
@Singleton
class RealTimeHomepageBrandCarouselRanker @Inject internal constructor(
    homepageBrandCarouselCandidateScorerFactory: HomepageBrandCarouselCandidateScorerFactory,
    homepageBrandCarouselTransformerFactory: HomepageBrandCarouselTransformerFactory,
    modelExecutorServiceFactory: TwoPassModelExecutorService.Factory<HomepageBrandCarouselRankingContext, RankingBrand>,
    tracer: Tracer,
    searchFunnelRequestLatencyRecorder: SearchFunnelRequestLatencyRecorder,
) : RealTimeRanker<
    HomepageBrandCarouselRankingContext,
    RankingBrand,
    >(
    modelExecutorService = modelExecutorServiceFactory.create(
        scorerFactory = homepageBrandCarouselCandidateScorerFactory,
        transformerFactories = listOf(homepageBrandCarouselTransformerFactory),
    ),
    tracer = tracer,
    searchFunnelRequestLatencyRecorder = searchFunnelRequestLatencyRecorder,
)
