package com.faire.catalogs.post_transaction_work.kafka_pilot

import com.faire.core.event.BatchEventConsumerModule
import com.faire.core.misk.inject.KAbstractModule
import com.faire.tasks.RecoveryMethod
import com.faire.tasks.TaskConfiguration
import com.faire.tasks.TaskExecutionStrategy
import java.time.Duration

class PtwKafkaShadowModule(
    private val runJobs: Boolean,
) : KAbstractModule() {
    override fun configure() {
        install(BatchEventConsumerModule.create<PtwShadowAlphaConsumer>())
        install(BatchEventConsumerModule.create<PtwShadowBetaConsumer>())
        if (runJobs) {
            install(
                TaskConfiguration.builder<PtwKafkaCanaryTask>()
                    .at(TaskExecutionStrategy.PRIMARY_REGION_WORKER_LEADER)
                    .withFixedRate(Duration.ofMinutes(2))
                    .maxTimeSinceLastSuccessfulRun(Duration.ofMinutes(10))
                    .recoveryMethod(RecoveryMethod.NEXT_SCHEDULED_RUN)
                    .buildModule(),
            )
        }
    }
}
