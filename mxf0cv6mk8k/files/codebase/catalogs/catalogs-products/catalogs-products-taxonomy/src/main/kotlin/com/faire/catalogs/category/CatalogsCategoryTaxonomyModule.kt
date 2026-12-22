package com.faire.catalogs.category

import com.faire.backfila.client.BackfillModule
import com.faire.catalogs.category.endpoint.ProductCategoryTreeActionsModule
import com.faire.catalogs.category.events.UpdateProductCategoriesForTaxonomyTypesEventConsumer
import com.faire.catalogs.category.jobs.UpdateBrandCategoriesJob
import com.faire.catalogs.category.jobs.UpdateCategoryTreeNodeProductsJob
import com.faire.catalogs.category.task.UpdateBrandCategoriesJobsTask
import com.faire.catalogs.products.TaxonomyUpdateModule
import com.faire.catalogs.products.events.UpdateProductTaxonomyTypeEventConsumer
import com.faire.catalogs.taxonomy.CatalogsTaxonomyModule
import com.faire.core.event.BatchEventConsumerModule
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.jobqueue.amazonsqs.JobPriority
import com.faire.core.misk.inject.KAbstractModule
import com.faire.tasks.RecoveryMethod
import com.faire.tasks.TaskConfiguration
import com.faire.tasks.TaskExecutionStrategy
import java.time.Duration

object CatalogsCategoryTaxonomyModule : KAbstractModule() {
    override fun configure() {
        install(ProductCategoryTreeActionsModule)
        install(TaxonomyUpdateModule)
        install(CatalogsTaxonomyModule)

        install(
            AmazonSqsQueueConfig
                .builder<UpdateCategoryTreeNodeProductsJob>()
                .queueName("update-category-products")
                .jobPriority(JobPriority.NORMAL)
                .consumersPerWorker(3)
                .handlerClass<UpdateCategoryTreeNodeProductsJobHandler>()
                .buildModule(),
        )

        install(
            TaskConfiguration
                .builder<UpdateBrandCategoriesJobsTask>()
                .at(TaskExecutionStrategy.WORKER_LEADER)
                .withCronSchedule("0 9 * * *")
                .recoveryMethod(RecoveryMethod.NEXT_SCHEDULED_RUN)
                .maxTimeSinceLastSuccessfulRun(Duration.ofDays(3))
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<UpdateBrandCategoriesJob>()
                .queueName("catalogs-update-brand-categories")
                .jobPriority(JobPriority.LOW)
                .maxAttempts(3)
                .handlerClass<UpdateBrandCategoriesJobHandler>()
                .defaultConsumerCount(5)
                .buildModule(),
        )

        bind<UpdateProductCategoriesForTaxonomyTypesEventConsumer.DataLoader>()
            .to<CatalogsUpdateProductCategoriesForTaxonomyTypesEventConsumerDataLoader>()

        install(BackfillModule.create<CatalogsBackfillCategoryTreeNodeProducts>())

        install(BatchEventConsumerModule.create<UpdateProductTaxonomyTypeEventConsumer>())
        install(BatchEventConsumerModule.create<UpdateProductCategoriesForTaxonomyTypesEventConsumer>())
    }
}
