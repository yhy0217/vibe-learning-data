package com.faire.catalogs.products.taxonomy_predictor

import com.faire.catalogs.client.events.taxonomy_prediction.TaxonomyPredictionReviewRequestEvent
import com.faire.catalogs.products.taxonomy_predictor.jobs.BookAdultLlmFallbackJob
import com.faire.catalogs.products.taxonomy_predictor.jobs.ExternalApiProductTaxonomyTypePredictionJob
import com.faire.catalogs.products.taxonomy_predictor.service.CatalogsProductTaxonomyTypePredictorDataLoader
import com.faire.core.event.EventPublisherModule
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.jobqueue.amazonsqs.JobPriority
import com.faire.core.misk.inject.KAbstractModule
import com.faire.products.taxonomy_predictor.CoreProductTaxonomyPredictorModule
import com.faire.products.taxonomy_predictor.ProductTaxonomyTypePredictor
import java.time.Duration

internal object ProductTaxonomyPredictorModule : KAbstractModule() {
    override fun configure() {
        install(CoreProductTaxonomyPredictorModule)
        bind<ProductTaxonomyTypePredictor.DataLoader>().to<CatalogsProductTaxonomyTypePredictorDataLoader>()

        install(
            AmazonSqsQueueConfig
                .builder<ProductTaxonomyTypePredictionJob>()
                .queueName("product-taxonomy-type-prediction")
                .maximumAgeOfOldestJob(Duration.ofHours(1))
                .handlerClass<ProductTaxonomyTypePredictionJobHandler>()
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<ExternalApiProductTaxonomyTypePredictionJob>()
                .queueName("external-api-product-taxonomy-type-prediction")
                .jobPriority(JobPriority.LOW)
                .defaultConsumerCount(2)
                .maximumAgeOfOldestJob(Duration.ofHours(6))
                .handlerClass<ExternalApiProductTaxonomyTypePredictionJobHandler>()
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<BookAdultLlmFallbackJob>()
                .queueName("book-adult-llm-fallback")
                .jobPriority(JobPriority.LOW)
                .defaultConsumerCount(1)
                .maximumAgeOfOldestJob(Duration.ofHours(6))
                .handlerClass<BookAdultLlmFallbackJobHandler>()
                .buildModule(),
        )

        install(EventPublisherModule.create<TaxonomyPredictionReviewRequestEvent>())
    }
}
