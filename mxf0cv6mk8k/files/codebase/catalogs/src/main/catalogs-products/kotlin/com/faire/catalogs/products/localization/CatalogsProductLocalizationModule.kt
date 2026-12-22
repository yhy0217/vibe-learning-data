package com.faire.catalogs.products.localization

import com.faire.catalogs.products.localization.jobs.DynamoKickStartProductLocalizationJob
import com.faire.catalogs.products.localization.jobs.KickStartProductLocalizationJob
import com.faire.catalogs.products.localization.service.KickStartDynamoProductLocalizationLifecycleStateChangeListener
import com.faire.catalogs.products.localization.service.KickStartProductLocalizationLifecycleStateChangeListener
import com.faire.catalogs.products.service.CatalogsProductLifecycleStateChangeListener
import com.faire.core.jobqueue.DeduperJobPreprocessor
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.jobqueue.amazonsqs.JobPriority
import com.faire.core.misk.inject.KAbstractModule
import com.faire.product.localization.ProductLocalizationModule
import com.faire.taxonomy.localization.TaxonomyLocalizationModule
import java.time.Duration

internal object CatalogsProductLocalizationModule : KAbstractModule() {
    override fun configure() {
        install(ProductLocalizationModule)
        install(TaxonomyLocalizationModule)

        install(
            AmazonSqsQueueConfig.builder<KickStartProductLocalizationJob>()
                .queueName("product-kick-start-localization-on-publish")
                .jobPriority(JobPriority.NORMAL)
                .jobsPendingPublishPreprocessor<DeduperJobPreprocessor<KickStartProductLocalizationJob>>()
                .maximumAgeOfOldestJob(Duration.ofMinutes(10))
                .handlerClass<KickStartProductLocalizationJobHandler>()
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig.builder<DynamoKickStartProductLocalizationJob>()
                .queueName("product-kick-start-dynamo-localization")
                .jobPriority(JobPriority.NORMAL)
                .jobsPendingPublishPreprocessor<DeduperJobPreprocessor<DynamoKickStartProductLocalizationJob>>()
                .maximumAgeOfOldestJob(Duration.ofMinutes(10))
                .handlerClass<DynamoKickStartProductLocalizationJobHandler>()
                .buildModule(),
        )

        bindSet<CatalogsProductLifecycleStateChangeListener> {
            to<KickStartProductLocalizationLifecycleStateChangeListener>()
            to<KickStartDynamoProductLocalizationLifecycleStateChangeListener>()
        }
    }
}
