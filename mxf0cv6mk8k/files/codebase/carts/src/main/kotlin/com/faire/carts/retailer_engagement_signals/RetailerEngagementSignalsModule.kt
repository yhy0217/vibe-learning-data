package com.faire.carts.retailer_engagement_signals

import com.faire.comms_planner.braze.eventsender.BrazeEventConfiguration
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.jobqueue.amazonsqs.JobPriority
import com.faire.core.misk.inject.KAbstractModule
import com.faire.tasks.RecoveryMethod
import com.faire.tasks.TaskConfiguration
import com.faire.tasks.TaskExecutionStrategy
import com.faire.vendor.braze.BrazeEventName
import java.time.Duration

internal object RetailerEngagementSignalsModule : KAbstractModule() {
    override fun configure() {
        install(
            TaskConfiguration.builder<SendRetailerEngagementSignalBrazeEventsTask>()
                .at(TaskExecutionStrategy.WORKER_LEADER)
                .withCronSchedule("20 * * * *")
                .maxTimeSinceLastSuccessfulRun(Duration.ofHours(4))
                .recoveryMethod(RecoveryMethod.NEXT_SCHEDULED_RUN)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig.builder<SendRetailerEngagementSignalBrazeEventsJob>()
                .queueName("retailer-engagement-signal-braze-events")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<SendRetailerEngagementSignalBrazeEventsJobHandler>()
                .maximumAgeOfOldestJob(Duration.ofHours(1))
                .buildModule(),
        )

        install(
            BrazeEventConfiguration
                .builder<ProductViewEngagementEventParameters>()
                .eventName(BrazeEventName.PRODUCT_VIEW_ENGAGEMENT_CART_REMINDER)
                .senderClass<ProductViewEngagementBrazeEventSender>()
                .buildModule(),
        )

        install(
            BrazeEventConfiguration
                .builder<BrandViewEngagementEventParameters>()
                .eventName(BrazeEventName.BRAND_VIEW_ENGAGEMENT_CART_REMINDER)
                .senderClass<BrandViewEngagementBrazeEventSender>()
                .buildModule(),
        )

        install(
            BrazeEventConfiguration
                .builder<BrandSearchEngagementEventParameters>()
                .eventName(BrazeEventName.BRAND_SEARCH_ENGAGEMENT_CART_REMINDER)
                .senderClass<BrandSearchEngagementBrazeEventSender>()
                .buildModule(),
        )
    }
}
