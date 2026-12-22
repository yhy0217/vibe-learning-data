package com.faire.core.event

import com.faire.core.logging.proto.ProductArea

/**
 * Test implementation of EventRetryExecutor that tracks consumer calls for verification.
 */
class FakeEventRetryExecutor : EventRetryExecutor {

    private val registeredConsumers = mutableMapOf<StreamName, MutableList<TestConsumer>>()
    private val consumerRegistry = mutableMapOf<ConsumerKey, TestConsumer>()
    val consumerCalls = mutableListOf<ConsumerCall>()
    var executeConsumersCalls = 0

    fun registerConsumer(streamName: StreamName, consumerName: String, consumer: TestConsumer) {
        val updatedConsumer = consumer.copy(name = consumerName)
        registeredConsumers.getOrPut(streamName) { mutableListOf() }.add(updatedConsumer)
        consumerRegistry[ConsumerKey(streamName, consumerName)] = consumer
    }

    override fun resolveConsumers(
        streamName: StreamName,
        consumerName: String?,
    ): List<EventRetryExecutor.ConsumerAdapter> {
        val consumers = registeredConsumers[streamName] ?: return listOf()

        val filteredConsumers = if (consumerName != null) {
            consumers.filter { it.name == consumerName }
        } else {
            consumers
        }

        return filteredConsumers.map { testConsumer ->
            val originalConsumer = consumerRegistry[ConsumerKey(streamName, testConsumer.name)] ?: testConsumer
            EventRetryExecutor.ConsumerAdapter(
                resource = testConsumer.name,
                area = ProductArea.EVENTS,
                consume = { event ->
                    consumerCalls.add(ConsumerCall(testConsumer.name, event))
                    originalConsumer.consume()
                },
            )
        }
    }

    override fun <E : Event> executeConsumers(
        consumers: List<EventRetryExecutor.ConsumerAdapter>,
        eventWrapper: EventWrapper<E>,
        streamName: StreamName,
        consumerName: String?,
    ): Boolean {
        executeConsumersCalls++
        var allSucceeded = true

        for (consumer in consumers) {
            try {
                consumer.consume(eventWrapper.event)
            } catch (e: Exception) {
                allSucceeded = false
                break
            }
        }

        return allSucceeded
    }

    data class ConsumerCall(
        val consumerName: String,
        val event: Event,
    )
}

/**
 * Test event consumer that can be configured to succeed or fail.
 */
data class ConsumerKey(
    val streamName: StreamName,
    val consumerName: String,
)

data class TestConsumer(
    val name: String,
    val shouldFail: Boolean = false,
    val failureException: Exception = RuntimeException("Test failure"),
) {
    var callCount = 0
        private set

    fun consume() {
        callCount++
        if (shouldFail) {
            throw failureException
        }
    }
}
