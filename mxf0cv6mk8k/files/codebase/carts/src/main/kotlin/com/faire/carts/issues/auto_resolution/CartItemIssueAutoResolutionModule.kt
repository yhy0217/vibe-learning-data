package com.faire.carts.issues.auto_resolution

import com.faire.carts.persistence.CrdbConstants
import com.faire.common.DateTimes
import com.faire.common.TokenType.BRAND_CART
import com.faire.core.env.ContainerType
import com.faire.core.env.Env
import com.faire.core.inject.typeLiteral
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.jobqueue.amazonsqs.JobPriority
import com.faire.core.misk.inject.KAbstractModule
import com.faire.syncjobs.SteadySyncModule
import com.faire.syncjobs.context.TokenScopingContext
import com.faire.tasks.RecoveryMethod
import com.faire.tasks.TaskConfiguration
import com.faire.tasks.TaskExecutionStrategy
import com.google.inject.Provides
import jakarta.inject.Named
import jakarta.inject.Singleton
import java.time.Duration

internal class CartItemIssueAutoResolutionModule(private val containerType: ContainerType) : KAbstractModule() {
    override fun configure() {
        bind(typeLiteral<TokenScopingContext<BRAND_CART>>()).to<BrandCartScoping>()

        install(SteadySyncModule(containerType = containerType))

        install(
            TaskConfiguration
                .builder<DeleteOldCartItemIssueResolutionsTask>()
                .at(TaskExecutionStrategy.WORKER_LEADER)
                .withCronSchedule("0 1 * * *", DateTimes.PACIFIC_TIMEZONE) // Runs daily at 1am
                .maxTimeSinceLastSuccessfulRun(Duration.ofDays(7))
                .recoveryMethod(RecoveryMethod.NEXT_SCHEDULED_RUN)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<DeleteOldCartItemIssueResolutionsJob>()
                .queueName("delete-old-cart-item-issue-resolutions")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<DeleteOldCartItemIssueResolutionsJobHandler>()
                .defaultConsumerCount(4)
                .buildModule(),
        )

        install(
            TaskConfiguration.builder<AutoResolutionTask>()
                .at(TaskExecutionStrategy.WORKER_LEADER)
                .maxTimeSinceLastSuccessfulRun(Duration.ofMinutes(2))
                .recoveryMethod(RecoveryMethod.NEXT_SCHEDULED_RUN)
                .withDelay(AutoResolutionSyncConfig.taskRunDelay)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<CreateAutoResolutionTicketsJob>()
                .queueName("create-auto-resolution-tickets")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<CreateAutoResolutionTicketsJobHandler>()
                .defaultConsumerCount(4)
                .buildModule(),
        )
    }

    @Singleton
    @Provides
    @Named("delete-old-cart-item-issue-resolutions-batch-size")
    internal fun provideDeleteOldCartItemIssueResolutionsBatchSize(env: Env): Int {
        return if (env.isTest) 1 else CrdbConstants.IN_CLAUSE_CHUNK_SIZE
    }

    @Singleton
    @Provides
    @Named("auto-resolution-ticket-creation-batch-size")
    internal fun provideAutoResolutionTicketCreationBatchSize(env: Env): Int {
        return if (env.isTest) 1 else 50
    }
}
