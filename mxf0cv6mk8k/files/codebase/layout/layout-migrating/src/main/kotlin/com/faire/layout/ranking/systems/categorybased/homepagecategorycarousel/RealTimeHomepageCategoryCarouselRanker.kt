package com.faire.layout.ranking.systems.categorybased.homepagecategorycarousel

import com.faire.layout.ranking.systems.categorybased.homepagecategorycarousel.model.HomepageCategoryCarouselCandidateScorerFactory
import com.faire.ranking.RankingCategory
import com.faire.search.funnel.metrics.SearchFunnelRequestLatencyRecorder
import com.faire.search.ranking.RealTimeRanker
import com.faire.search.ranking.model.TwoPassModelExecutorService
import io.opentracing.Tracer
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class RealTimeHomepageCategoryCarouselRanker @Inject internal constructor(
    scorerFactory: HomepageCategoryCarouselCandidateScorerFactory,
    homepageCategoryCarouselTransformerFactory: HomepageCategoryCarouselTransformerFactory,
    modelExecutorServiceFactory:
    TwoPassModelExecutorService.Factory<HomepageCategoryCarouselRankingContext, RankingCategory>,
    tracer: Tracer,
    searchFunnelRequestLatencyRecorder: SearchFunnelRequestLatencyRecorder,
) : RealTimeRanker<HomepageCategoryCarouselRankingContext, RankingCategory>(
    modelExecutorService = modelExecutorServiceFactory.create(
        scorerFactory = scorerFactory,
        transformerFactories = listOf(homepageCategoryCarouselTransformerFactory),
    ),
    tracer = tracer,
    searchFunnelRequestLatencyRecorder = searchFunnelRequestLatencyRecorder,
)
