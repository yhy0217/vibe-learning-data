package com.faire.core.event

/**
 * Small wrapper around collections of [singleEventConsumerProviders] and [batchEventConsumerProviders] making
 * operations easier to write and read.
 */
class EventStreamConsumerProviders private constructor(
    val streamName: StreamName,
    val singleEventConsumerProviders: Set<EventConsumerProvider<SingleEventConsumer<Event>>>,
    val batchEventConsumerProviders: Set<EventConsumerProvider<BatchEventConsumer<Event>>>,
    allConsumers: Set<EventConsumerProvider<EventConsumer<Event>>>,
    private val eventConsumerConfigs: EventConsumerConfigs,
) : Set<EventConsumerProvider<EventConsumer<Event>>> by allConsumers {

    fun getSingleEventConsumers(): List<SingleEventConsumer<Event>> = singleEventConsumerProviders.map { it.get() }

    fun getBatchEventConsumers(): List<BatchEventConsumer<Event>> = batchEventConsumerProviders.map { it.get() }

    /**
     * Returns a filtered EventStreamConsumerProviders containing only consumers configured with the specified strategy.
     */
    fun filterByConsumptionStrategy(strategy: EventConsumptionStrategy): EventStreamConsumerProviders? {
        return copyFiltered(
            singleEventConsumerProviders.filter { eventConsumerConfigs.get(it).eventConsumptionStrategy == strategy },
            batchEventConsumerProviders.filter { eventConsumerConfigs.get(it).eventConsumptionStrategy == strategy },
        )
    }

    /**
     * Returns a filtered EventStreamConsumerProviders containing only consumers configured for [cluster].
     */
    fun filterByKafkaCluster(cluster: KafkaCluster): EventStreamConsumerProviders? {
        return copyFiltered(
            singleEventConsumerProviders.filter { eventConsumerConfigs.get(it).kafkaCluster == cluster },
            batchEventConsumerProviders.filter { eventConsumerConfigs.get(it).kafkaCluster == cluster },
        )
    }

    private fun copyFiltered(
        filteredSingleConsumers: List<EventConsumerProvider<SingleEventConsumer<Event>>>,
        filteredBatchConsumers: List<EventConsumerProvider<BatchEventConsumer<Event>>>,
    ): EventStreamConsumerProviders? {
        val filteredProviders = EventStreamConsumerProviders(
            streamName = streamName,
            singleEventConsumerProviders = filteredSingleConsumers.toSet(),
            batchEventConsumerProviders = filteredBatchConsumers.toSet(),
            eventConsumerConfigs = eventConsumerConfigs,
        )

        // An empty instance can break things downstream. By returning null instead, we force callers to explicitly filter
        // out streams without any consumers for the given strategy / cluster.
        return filteredProviders.takeUnless { it.isEmpty() }
    }

    @Suppress("UNCHECKED_CAST")
    internal constructor(
        streamName: StreamName,
        singleEventConsumerProviders: Set<EventConsumerProvider<SingleEventConsumer<Event>>>,
        batchEventConsumerProviders: Set<EventConsumerProvider<BatchEventConsumer<Event>>>,
        eventConsumerConfigs: EventConsumerConfigs,
    ) : this(
        streamName = streamName,
        singleEventConsumerProviders = singleEventConsumerProviders,
        batchEventConsumerProviders = batchEventConsumerProviders,
        allConsumers = (singleEventConsumerProviders as Set<EventConsumerProvider<EventConsumer<Event>>>) +
            (batchEventConsumerProviders as Set<EventConsumerProvider<EventConsumer<Event>>>),
        eventConsumerConfigs = eventConsumerConfigs,
    )

    companion object {
        internal fun empty(
            streamName: StreamName,
            eventConsumerConfigs: EventConsumerConfigs,
        ): EventStreamConsumerProviders {
            return EventStreamConsumerProviders(streamName, setOf(), setOf(), eventConsumerConfigs)
        }
    }
}
