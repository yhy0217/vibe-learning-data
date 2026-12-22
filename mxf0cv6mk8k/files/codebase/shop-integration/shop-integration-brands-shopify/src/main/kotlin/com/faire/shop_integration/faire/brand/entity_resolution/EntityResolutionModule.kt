package com.faire.shop_integration.faire.brand.entity_resolution

import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.jobqueue.amazonsqs.JobPriority
import com.faire.core.misk.inject.KAbstractModule
import misk.web.WebActionModule
import java.time.Duration

internal class EntityResolutionModule : KAbstractModule() {
    override fun configure() {
        install(WebActionModule.create<UpdateEntityResolutionPendingLinksAction>())
        install(
            AmazonSqsQueueConfig
                .builder<EntityResolutionRunFinishedJob>()
                .queueName("entity-resolution-run-finished")
                .handlerClass<EntityResolutionRunFinishedJobHandler>()
                .jobPriority(JobPriority.NORMAL)
                .maximumAgeOfOldestJob(Duration.ofMinutes(10))
                .buildModule(),
        )
        install(
            AmazonSqsQueueConfig
                .builder<LinkOrImportEntityResolutionMatchesJob>()
                .queueName("link-or-import-entity-resolution-matches")
                .handlerClass<LinkOrImportEntityResolutionMatchesJobHandler>()
                .jobPriority(JobPriority.NORMAL)
                .maximumAgeOfOldestJob(Duration.ofMinutes(10))
                .buildModule(),
        )
        install(
            AmazonSqsQueueConfig
                .builder<CreateEntityResolutionRequestJob>()
                .queueName("entity-resolution-create-request")
                .handlerClass<CreateEntityResolutionRequestJobHandler>()
                .jobPriority(JobPriority.NORMAL)
                .maximumAgeOfOldestJob(Duration.ofMinutes(10))
                .buildModule(),
        )
        install(
            AmazonSqsQueueConfig
                .builder<NotifyBrandOfEntityResolutionResultsJob>()
                .queueName("entity-resolution-notify-brand")
                .handlerClass<NotifyBrandOfEntityResolutionResultsJobHandler>()
                .jobPriority(JobPriority.NORMAL)
                .maximumAgeOfOldestJob(Duration.ofMinutes(10))
                .buildModule(),
        )
    }
}
