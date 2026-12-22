package com.faire.layout

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.misk.inject.KAbstractModule
import com.faire.inference.features.FakeInferenceFeatureStoreClientModule
import com.faire.inference.features.TestFeatureStoreModule
import com.faire.inference.generated.callers.BrandPageProductGridDeepLearningV0Caller
import com.faire.inference.pipeline.FakeInferencePipelineServiceClient
import com.faire.layout.ranking.FakeBrandPageProductRankerFactory
import com.faire.layout.ranking.brandpagebrandcarousel.FakeBrandPageBrandCarouselCandidateScorerFactory
import com.faire.proto.inference.pipeline.services.InferencePipelineServiceClient
import com.faire.ranking.Ranker
import com.faire.ranking.RankingBrand
import com.faire.recommendations.RecommenderRetailer
import com.faire.recommendations.ranking.RecommendationBrandPageRankerContext
import com.faire.search.ranking.model.CandidateScoringModelFactory
import com.faire.search.ranking.systems.brandbased.brandpagebrandcarousel.BrandPageBrandCarouselRankingContext
import com.google.inject.TypeLiteral

object TestLayoutRankingModule : KAbstractModule() {
    override fun configure() {
        install(FakeInferenceFeatureStoreClientModule)
        bind<InferencePipelineServiceClient>().to<FakeInferencePipelineServiceClient>()
        registerCandidateScorerFactories()
        bindBrandPageProductRankerFactory()
    }

    private fun registerCandidateScorerFactories() {
        bind(object :
            TypeLiteral<CandidateScoringModelFactory<BrandPageBrandCarouselRankingContext, RankingBrand>>() {})
            .to(FakeBrandPageBrandCarouselCandidateScorerFactory::class.java)
        install(TestFeatureStoreModule)
    }

    private fun bindBrandPageProductRankerFactory() {
        bindTypeLiteral<
            Ranker.Factory<
                RecommendationBrandPageRankerContext,
                BrandPageProductGridDeepLearningV0Caller,
                Token<PRODUCT>,
                RecommenderRetailer,
                >,
            >().to(FakeBrandPageProductRankerFactory::class.java)
    }
}
