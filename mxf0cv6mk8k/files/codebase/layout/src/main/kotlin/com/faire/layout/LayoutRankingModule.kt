package com.faire.layout

import com.faire.core.firehose.FirehoseRecorderModule
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.jobqueue.amazonsqs.JobPriority
import com.faire.core.misk.inject.KAbstractModule
import com.faire.layout.brand_page.LayoutSimilarBrandsRankingDataLoader
import com.faire.layout.pipeline.TestInferencePipelineJob
import com.faire.layout.pipeline.TestInferencePipelineJobHandler
import com.faire.layout.ranking.BrandPageBrandCarouselCandidateScorerFactory
import com.faire.layout.ranking.LayoutAppInferenceConsolidatedBrandRankerDeepLearningV0ScoringModelDataLoader
import com.faire.layout.ranking.LayoutInferenceConsolidatedBrandRankerDeepLearningV0ScoringModel
import com.faire.layout.ranking.LayoutLastCartedRankingProductProvider
import com.faire.layout.ranking.LayoutLastClickedRankingProductProvider
import com.faire.layout.ranking.SimilarBrandsRankingContextFactory
import com.faire.layout.ranking.systems.brandbased.homepagebrandcarousel.RealHomepageBrandCarouselRankingModule
import com.faire.layout.ranking.systems.categorybased.homepagecategorycarousel.RealHomepageCategoryCarouselRankingModule
import com.faire.layout.ranking.systems.productbased.morefrombrand.MoreFromBrandRankingModule
import com.faire.ranking.RankingBrand
import com.faire.recommendations.activity.UserInteractionEventModule
import com.faire.search.ranking.CoreRankingModule
import com.faire.search.ranking.FeaturesRecordingSamplingStartIndex
import com.faire.search.ranking.LastCartedRankingProductProvider
import com.faire.search.ranking.LastClickedRankingProductProvider
import com.faire.search.ranking.RankingSessionDataProducerGraphModule
import com.faire.search.ranking.model.CandidateScoringModelFactory
import com.faire.search.ranking.systems.brandbased.brandpagebrandcarousel.BrandPageBrandCarouselRankingContext
import com.faire.search.recording.RawRankingCandidate
import com.faire.search.recording.RawRankingCandidatesRecorder
import com.google.inject.TypeLiteral

object LayoutRankingModule : KAbstractModule() {
    override fun configure() {
        install(FirehoseRecorderModule<RawRankingCandidate, RawRankingCandidatesRecorder>())

        bind<Int>().annotatedWith<FeaturesRecordingSamplingStartIndex>().toInstance(600)
        install(CoreRankingModule)
        install(RankingSessionDataProducerGraphModule)

        install(RealHomepageBrandCarouselRankingModule)
        install(RealHomepageCategoryCarouselRankingModule)

        install(MoreFromBrandRankingModule())
        bind<LastCartedRankingProductProvider>().to<LayoutLastCartedRankingProductProvider>()
        bind<LastClickedRankingProductProvider>().to<LayoutLastClickedRankingProductProvider>()

        install(UserInteractionEventModule)

        bind<SimilarBrandsRankingContextFactory.DataLoader>()
            .to<LayoutSimilarBrandsRankingDataLoader>()
        bind(object : TypeLiteral<CandidateScoringModelFactory<BrandPageBrandCarouselRankingContext, RankingBrand>>() {})
            .to(BrandPageBrandCarouselCandidateScorerFactory::class.java)

        bind<LayoutInferenceConsolidatedBrandRankerDeepLearningV0ScoringModel.DataLoader>()
            .to<LayoutAppInferenceConsolidatedBrandRankerDeepLearningV0ScoringModelDataLoader>()

        install(
            AmazonSqsQueueConfig
                .builder<TestInferencePipelineJob>()
                .queueName("backend-inference-pipeline-test")
                .jobPriority(JobPriority.NORMAL)
                .consumersPerWorker(4)
                .handlerClass<TestInferencePipelineJobHandler>()
                .buildModule(),
        )
    }
}
