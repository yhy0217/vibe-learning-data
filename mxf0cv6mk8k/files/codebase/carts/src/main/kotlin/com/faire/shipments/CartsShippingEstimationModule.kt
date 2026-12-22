package com.faire.shipments

import com.faire.carts.loaders.CartsCartShippingEstimateServiceDataLoader
import com.faire.carts.loaders.CartsFreeShippingServiceDataLoader
import com.faire.common.DateTimes
import com.faire.core.event.BatchEventConsumerModule
import com.faire.core.event.EventPublisherModule
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.misk.inject.KAbstractModule
import com.faire.shipments.cost_prediction.CartShippingEstimateService
import com.faire.shipments.cost_prediction.GuaranteedShippingCostEstimator
import com.faire.shipments.cost_prediction.RealCartShippingEstimateService
import com.faire.shipments.cost_prediction.RealGuaranteedShippingCostEstimator
import com.faire.tasks.RecoveryMethod
import com.faire.tasks.TaskConfiguration
import com.faire.tasks.TaskExecutionStrategy
import java.time.Duration

object CartsShippingEstimationModule : KAbstractModule() {
    override fun configure() {
        bind<CartShippingEstimateService>().to<RealCartShippingEstimateService>()
        bind<CartShippingEstimateService.DataLoader>().to<CartsCartShippingEstimateServiceDataLoader>()
        bind<FreeShippingService.DataLoader>().to<CartsFreeShippingServiceDataLoader>()
        bind<GuaranteedShippingCostEstimator>().to<RealGuaranteedShippingCostEstimator>()
        bind<GuaranteedShippingCostEstimator.DataLoader>().to<CartsGuaranteedShippingCostEstimatorDataLoader>()

        install(EventPublisherModule.create<CalculateCartShippingEstimateEvent>())
        install(BatchEventConsumerModule.create<CalculateCartShippingEstimateEventConsumer>())

        install(
            TaskConfiguration
                .builder<RecalculateStaleShippingCostEstimatesTask>()
                .at(TaskExecutionStrategy.WORKER_LEADER)
                .withCronSchedule("0 */3 * * *", DateTimes.PACIFIC_TIMEZONE) // Runs every 3 hours
                .maxTimeSinceLastSuccessfulRun(Duration.ofDays(2))
                .recoveryMethod(RecoveryMethod.NEXT_SCHEDULED_RUN)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<CalculateCartShippingCostEstimationJob>()
                .queueName("calculate-cart-shipping-cost-estimation-job")
                .handlerClass<CartsCalculateCartShippingCostEstimationJobHandler>()
                .defaultConsumerCount(20)
                .buildModule(),
        )
    }
}
