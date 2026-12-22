package com.faire.catalogs.taxonomy

import com.faire.backfila.client.BackfillModule
import com.faire.catalogs.products.taxonomy_predictor.OfflineTaxonomyCorrectionJob
import com.faire.catalogs.products.taxonomy_predictor.OfflineTaxonomyCorrectionJobHandler
import com.faire.catalogs.products.taxonomy_predictor.ProductTaxonomyPredictorModule
import com.faire.catalogs.taxonomy.backfill.BackfillBookAdultLlmFallbackJobs
import com.faire.catalogs.taxonomy.backfill.BackfillTaxonomyTypeLlavaPredictionJobs
import com.faire.catalogs.taxonomy.backfill.BrandProductsRemoveGptAttributesBackfill
import com.faire.catalogs.taxonomy.endpoint.CatalogsTaxonomyActionsModule
import com.faire.catalogs.taxonomy.jobs.ImportProductTaxonomyAttributeValueJob
import com.faire.catalogs.taxonomy.service.CatalogsTaxonomyLoader
import com.faire.catalogs.taxonomy.task.GptTagStorageTask
import com.faire.catalogs.taxonomy.task.ThemeHubStorageTask
import com.faire.core.firehose.FirehoseRecorderModule
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.jobqueue.amazonsqs.JobPriority
import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.HibernateModule
import com.faire.tasks.RecoveryMethod
import com.faire.tasks.TaskConfiguration
import com.faire.tasks.TaskExecutionStrategy
import com.faire.taxonomy.BaseTaxonomyLoader
import com.faire.taxonomy.GptTagRegenerateRecord
import com.faire.taxonomy.GptTagRegenerateRecorder
import org.hibernate.event.spi.EventType
import java.time.Duration

internal object CatalogsTaxonomyModule : KAbstractModule() {
    override fun configure() {
        bind<BaseTaxonomyLoader>().to<CatalogsTaxonomyLoader>()

        install(ProductTaxonomyPredictorModule)
        install(CatalogsTaxonomyActionsModule)

        install(object : HibernateModule() {
            override fun configureHibernate() {
                bindListener<DeleteAttributeValueHibernateListener>(
                    EventType.POST_UPDATE,
                )
            }
        })

        install(
            TaskConfiguration.builder<GptTagStorageTask>()
                .at(TaskExecutionStrategy.WORKER_LEADER)
                .withCronSchedule("45 1 * * *")
                .recoveryMethod(RecoveryMethod.NEXT_SCHEDULED_RUN)
                .maxTimeSinceLastSuccessfulRun(Duration.ofDays(2))
                .buildModule(),
        )

        install(
            TaskConfiguration.builder<ThemeHubStorageTask>()
                .at(TaskExecutionStrategy.WORKER_LEADER)
                .withCronSchedule("45 1 * * 1")
                .recoveryMethod(RecoveryMethod.NEXT_SCHEDULED_RUN)
                .maxTimeSinceLastSuccessfulRun(Duration.ofDays(14))
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<ImportProductTaxonomyAttributeValueJob>()
                .queueName("import-product-taxonomy-attribute-values")
                .jobPriority(JobPriority.LOW)
                .maxAttempts(3)
                .handlerClass<ImportProductTaxonomyAttributeValueJobHandler>()
                .defaultConsumerCount(1)
                .messageDelayMillis(500)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<MatchNameAndUpdateProductAttributeValuesJob>()
                .queueName("update-product-attribute-values-by-name")
                .jobPriority(JobPriority.LOW)
                .maxAttempts(3)
                .handlerClass<MatchNameAndUpdateProductAttributeValuesJobHandler>()
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<OfflineTaxonomyCorrectionJob>()
                .queueName("offline-taxonomy-correction")
                .maximumAgeOfOldestJob(Duration.ofHours(1))
                .handlerClass<OfflineTaxonomyCorrectionJobHandler>()
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<DeleteProductAttributeValueJob>()
                .queueName("delete-product-attribute-value")
                .jobPriority(JobPriority.LOW)
                .maxAttempts(3)
                .handlerClass<DeleteProductAttributeValueJobHandler>()
                .defaultConsumerCount(1)
                .messageDelayMillis(500)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<DeleteProductAttributeValueByIdsChunkJob>()
                .queueName("delete-product-attribute-value-by-ids-chunk")
                .jobPriority(JobPriority.LOW)
                .maxAttempts(3)
                .handlerClass<DeleteProductAttributeValueByIdsChunkJobHandler>()
                .defaultConsumerCount(1)
                .messageDelayMillis(500)
                .buildModule(),
        )

        install(FirehoseRecorderModule<GptTagRegenerateRecord, GptTagRegenerateRecorder>())

        install(BackfillModule.create<BrandProductsRemoveGptAttributesBackfill>())
        install(BackfillModule.create<BackfillTaxonomyTypeLlavaPredictionJobs>())
        install(BackfillModule.create<BackfillBookAdultLlmFallbackJobs>())
        install(LlavaTaxonomyReplayS3BackfillModule)
    }
}
