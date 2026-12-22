package com.faire.catalogs.product_listing_quality

import app.cash.backfila.client.s3.S3DatasourceBackfillModule
import com.faire.backfila.client.BackfillModule
import com.faire.catalogs.persistence.product_listing_quality.CatalogsProductListingQualityEventsModule
import com.faire.catalogs.persistence.product_listing_quality.entities.CatalogsListingQualityEntitiesModule
import com.faire.catalogs.product_listing_quality.backfill.BackfillDescriptionRecommendationLocaleKey
import com.faire.catalogs.product_listing_quality.backfill.BackfillHeroImageSuggestionBrandToken
import com.faire.catalogs.product_listing_quality.backfill.DescriptionFormattingRecommendationBackfill
import com.faire.catalogs.product_listing_quality.backfill.DescriptionRecommendationBackfill
import com.faire.catalogs.product_listing_quality.backfill.RevertHeroImageSuggestionsByModelVersionBackfill
import com.faire.catalogs.product_listing_quality.backfill.RevertHeroImageSuggestionsByTaxonomyTypeBackfill
import com.faire.catalogs.product_listing_quality.backfill.RevertHeroImageSwapsByProductTokensBackfillModule
import com.faire.catalogs.product_listing_quality.backfill.S3GenerateDescriptionRecommendationsBackfill
import com.faire.catalogs.product_listing_quality.endpoint.ListingQualityCriteriaActionsModule
import com.faire.catalogs.product_listing_quality.jobs.MarkAutoCropRecommendationStaleJob
import com.faire.catalogs.product_listing_quality.jobs.MarkHeroImageSuggestionStaleJob
import com.faire.catalogs.product_listing_quality.jobs.ProcessFocusCropsSuggestionJob
import com.faire.catalogs.product_listing_quality.jobs.ProcessImageOrderingSuggestionJob
import com.faire.catalogs.product_listing_quality.jobs.ProcessNewHeroImageSuggestionJob
import com.faire.catalogs.product_listing_quality.jobs.ProcessSecondImageSuggestionJob
import com.faire.catalogs.product_listing_quality.real_time_recommendation.DescriptionRecommendationJob
import com.faire.catalogs.product_listing_quality.real_time_recommendation.DescriptionRecommendationJobHandler
import com.faire.catalogs.product_listing_quality.real_time_recommendation.images.AutoCropRecommendationJob
import com.faire.catalogs.product_listing_quality.real_time_recommendation.images.AutoCropRecommendationJobHandler
import com.faire.catalogs.product_listing_quality.real_time_recommendation.images.RemoveAutoCropsForBrandJob
import com.faire.catalogs.product_listing_quality.real_time_recommendation.images.RemoveAutoCropsForBrandJobHandler
import com.faire.catalogs.product_listing_quality.real_time_recommendation.images.RevertFocusCropsForBrandJob
import com.faire.catalogs.product_listing_quality.real_time_recommendation.images.RevertFocusCropsForBrandJobHandler
import com.faire.catalogs.product_listing_quality.real_time_recommendation.images.RevertHeroImageSwapsForBrandJob
import com.faire.catalogs.product_listing_quality.real_time_recommendation.images.RevertHeroImageSwapsForBrandJobHandler
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.jobqueue.amazonsqs.JobPriority
import com.faire.core.misk.inject.KAbstractModule
import java.time.Duration

object CatalogsProductListingQualityModule : KAbstractModule() {
    override fun configure() {
        install(CatalogsProductListingQualityEventsModule)
        install(CatalogsListingQualityEntitiesModule)
        install(ListingQualityCriteriaActionsModule)
        install(ListingQualityLifecycleModule)

        // Backfills
        install(BackfillModule.create<BackfillHeroImageSuggestionBrandToken>())
        install(BackfillModule.create<BackfillDescriptionRecommendationLocaleKey>())
        install(BackfillModule.create<DescriptionRecommendationBackfill>())
        install(BackfillModule.create<DescriptionFormattingRecommendationBackfill>())
        install(BackfillModule.create<RevertHeroImageSuggestionsByTaxonomyTypeBackfill>())
        install(BackfillModule.create<RevertHeroImageSuggestionsByModelVersionBackfill>())
        install(RevertHeroImageSwapsByProductTokensBackfillModule())
        install(S3DatasourceBackfillModule.create<S3GenerateDescriptionRecommendationsBackfill>())

        install(
            AmazonSqsQueueConfig
                .builder<MarkHeroImageSuggestionStaleJob>()
                .queueName("mark-hero-image-suggestion-stale")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<MarkHeroImageSuggestionStaleJobHandler>()
                .maxAttempts(3)
                .maximumAgeOfOldestJob(Duration.ofHours(4))
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<MarkAutoCropRecommendationStaleJob>()
                .queueName("mark-auto-crop-recommendation-stale")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<MarkAutoCropRecommendationStaleJobHandler>()
                .maxAttempts(5)
                .maximumAgeOfOldestJob(Duration.ofHours(4))
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<ProcessDescriptionFormattingRecommendationJob>()
                .queueName("process-description-formatting-recommendation")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<ProcessDescriptionFormattingRecommendationJobHandler>()
                .defaultConsumerCount(6)
                .maxAttempts(3)
                .maximumAgeOfOldestJob(Duration.ofDays(7))
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<MarkDescriptionFormattingRecommendationStaleJob>()
                .queueName("mark-description-formatting-recommendation-stale")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<MarkDescriptionFormattingRecommendationStaleJobHandler>()
                .maxAttempts(3)
                .maximumAgeOfOldestJob(Duration.ofHours(4))
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<UpdateRealTimeDescriptionRecommendationStateJob>()
                .queueName("update-rt-description-rec-state")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<UpdateRealTimeDescriptionRecommendationStateJobHandler>()
                .maxAttempts(3)
                .maximumAgeOfOldestJob(Duration.ofHours(4))
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<AutoCropRecommendationJob>()
                .queueName("generate-auto-crop-recommendation")
                .jobPriority(JobPriority.LOW)
                .handlerClass<AutoCropRecommendationJobHandler>()
                // Google Vision rate limiting can persist for a while; give the handler's long, jittered rate-limit
                // backoff enough attempts and runway to ride out the quota window instead of dead-lettering.
                .maxAttempts(6)
                .maximumAgeOfOldestJob(Duration.ofHours(24))
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<FastlyTransformationSuggestionJob>()
                .queueName("fastly-transform-image-suggestion")
                .jobPriority(JobPriority.LOW)
                .defaultConsumerCount(2)
                .handlerClass<FastlyTransformationSuggestionHandler>()
                .maxAttempts(3)
                .maximumAgeOfOldestJob(Duration.ofHours(24))
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<ProcessFocusCropsSuggestionJob>()
                .queueName("process-focus-crops-image-suggestion")
                .jobPriority(JobPriority.LOW)
                .defaultConsumerCount(2)
                .handlerClass<ProcessFocusCropsSuggestionHandler>()
                .maxAttempts(3)
                .maximumAgeOfOldestJob(Duration.ofHours(24))
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<ProcessNewHeroImageSuggestionJob>()
                .queueName("process-new-hero-image-suggestion")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<ProcessNewHeroImageSuggestionJobHandler>()
                .maxAttempts(3)
                .maximumAgeOfOldestJob(Duration.ofHours(4))
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<ProcessSecondImageSuggestionJob>()
                .queueName("process-second-image-suggestion")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<ProcessSecondImageSuggestionJobHandler>()
                .maxAttempts(3)
                .maximumAgeOfOldestJob(Duration.ofHours(4))
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<ProcessImageOrderingSuggestionJob>()
                .queueName("process-image-ordering-suggestion")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<ProcessImageOrderingSuggestionJobHandler>()
                .maxAttempts(3)
                .maximumAgeOfOldestJob(Duration.ofHours(4))
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<RemoveAutoCropsForBrandJob>()
                // Don't copy: queue names should be kebab-case.
                .queueName("remove_brand_image_auto_crop")
                .handlerClass<RemoveAutoCropsForBrandJobHandler>()
                .maxAttempts(3)
                .maximumAgeOfOldestJob(Duration.ofHours(1))
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<DescriptionRecommendationJob>()
                .queueName("generate-description-recommendation")
                .jobPriority(JobPriority.LOW)
                .handlerClass<DescriptionRecommendationJobHandler>()
                .maxAttempts(6)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<RevertFocusCropsForBrandJob>()
                // Don't copy: queue names should be kebab-case.
                .queueName("revert_brand_focus_crops")
                .handlerClass<RevertFocusCropsForBrandJobHandler>()
                .maxAttempts(3)
                .maximumAgeOfOldestJob(Duration.ofHours(1))
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<RevertHeroImageSwapsForBrandJob>()
                .queueName("revert-brand-hero-image-swaps")
                .handlerClass<RevertHeroImageSwapsForBrandJobHandler>()
                .maxAttempts(3)
                .maximumAgeOfOldestJob(Duration.ofHours(1))
                .buildModule(),
        )
    }
}
