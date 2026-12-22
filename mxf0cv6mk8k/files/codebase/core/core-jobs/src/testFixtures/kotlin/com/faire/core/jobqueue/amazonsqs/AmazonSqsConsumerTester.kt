package com.faire.core.jobqueue.amazonsqs

import com.faire.core.jobqueue.JobHandlerProvider
import com.faire.core.jobqueue.MqJob
import com.faire.core.time.Clock
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class AmazonSqsConsumerTester @Inject internal constructor(
    private val consumerFactory: AmazonSqsConsumer.Factory,
    private val amazonSqsInitializer: AmazonSqsInitializer,
    private val clock: Clock,
) {
    fun createQueues() {
        amazonSqsInitializer.createQueues("test", "test")
    }

    fun handleNextPublishedJob(
        config: AmazonSqsQueueConfig<*>,
        handlerProvider: JobHandlerProvider<MqJob>,
    ): Int {
        val consumer = consumerFactory.get(config, handlerProvider)
        consumer.batchSize = AmazonSqsConsumer.MAX_BATCH_SIZE
        val messages = consumer.receiveMessages()
        for (message in messages) {
            consumer.handleMessage(message, clock.createStopwatch())
        }
        return messages.size
    }
}
