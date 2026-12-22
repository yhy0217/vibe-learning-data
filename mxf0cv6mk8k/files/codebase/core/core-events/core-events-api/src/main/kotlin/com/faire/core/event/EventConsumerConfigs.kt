package com.faire.core.event

import com.faire.common.mapToSet
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.priority.Priority
import com.google.inject.TypeLiteral
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.jetbrains.annotations.VisibleForTesting

private val logger = Logger.getLogger(ProductArea.EVENTS)

/**
 * A helper class to get the [EventConsumerConfig] installed for a given [EventConsumer] or [BatchEventConsumer].
 *
 * This class is also responsible for validating consumer configs and resolving any conflicts.
 *
 * Historically, we assumed all consumers for the same stream should have the same config, and we were
 * picking a random config from the consumers.
 *
 * But this assumption is false and error-prone for the following reasons:
 * 1. Developers may not know about the existing configs and simply create a different one.
 * 2. We are adding consumer-specific configs.
 *
 * All conflict resolutions should be implemented and documented here.
 */
@Singleton
class EventConsumerConfigs @Inject internal constructor(
    @ForEventDispatchers configToConsumers:
    MutableMap<EventConsumerConfig, Set<EventConsumerProvider<EventConsumer<*>>>>,
) {
    private val consumerToConfig: MutableMap<TypeLiteral<out EventConsumer<*>>, EventConsumerConfig> =
        configToConsumers.entries
            .asSequence()
            .flatMap { (config, consumers) ->
                consumers.asSequence().map { it.consumerTypeLiteral to config }
            }
            .toMap(mutableMapOf())

    fun getEventClass(consumers: Collection<EventConsumerProvider<EventConsumer<*>>>): Class<out Event> {
        return getEventClass(consumers.map { it.consumerTypeLiteral })
    }

    // TODO: Deprecate eventClass in EventConsumerConfig. We shouldn't use configs to find an event class.
    @VisibleForTesting
    internal fun getEventClass(consumers: Collection<TypeLiteral<EventConsumer<*>>>): Class<out Event> {
        val eventClasses = getAll(consumers).mapToSet { it.eventClass }
        check(eventClasses.size == 1) {
            logger.error(
                "Failed to get a single event class for consumers.",
                mapOf(
                    "eventClasses" to eventClasses.toList(),
                    "consumers" to consumers.mapToSet { it::class }.toList(),
                    "numberOfEventClasses" to eventClasses.size,
                    "numberOfConsumers" to consumers.size,
                ),
            )
            "Found multiple event classes $eventClasses for consumers: ${consumers.mapToSet { it::class }}."
        }

        return eventClasses.single()
    }

    // TODO: Deprecate isExternalEventStream in EventConsumerConfig.
    //  We shouldn't use configs to find if a stream is an external event stream.
    fun isExternalEventStream(consumers: Collection<EventConsumerProvider<EventConsumer<*>>>): Boolean {
        return isExternalEventStream(consumers.map { it.consumerTypeLiteral })
    }

    @VisibleForTesting
    internal fun isExternalEventStream(consumers: Collection<TypeLiteral<EventConsumer<*>>>): Boolean {
        val isExternalEventStreams = getAll(consumers).mapToSet { it.isExternalEventStream }
        check(isExternalEventStreams.size == 1) {
            """
        Found multiple isExternalEventStreams $isExternalEventStreams for 
        consumers: ${consumers.mapToSet { it::class }}.
            """.trimIndent()
        }

        return isExternalEventStreams.single()
    }

    fun getEncoding(consumers: Collection<EventConsumerProvider<EventConsumer<*>>>): EventEncoding {
        return getEncoding(consumers.map { it.consumerTypeLiteral })
    }

    internal fun getEncoding(consumers: Collection<TypeLiteral<EventConsumer<*>>>): EventEncoding {
        val encodings = getAll(consumers).mapToSet { it.encoding }
        check(encodings.size == 1) {
            """
        Found multiple encodings $encodings for
        consumers: ${consumers.mapToSet { it::class }}.
            """.trimIndent()
        }

        return encodings.single()
    }

    fun getBatchSize(consumers: Collection<EventConsumerProvider<EventConsumer<*>>>): Int? {
        return getBatchSize(consumers.map { it.consumerTypeLiteral })
    }

    @VisibleForTesting
    internal fun getBatchSize(consumers: Collection<TypeLiteral<EventConsumer<*>>>): Int? {
        val batchSizes = getAll(consumers).mapToSet { it.batchSize }
        if (batchSizes.size > 1) {
            logger.warn(
                """
        Found multiple batchSizes for consumers: ${consumers.mapToSet { it::class }}.
        Will pick the minimum non-null value in $batchSizes.
                """.trimIndent(),
            )
        }

        return batchSizes.filterNotNull().minOrNull()
    }

    fun getPriority(consumers: Collection<EventConsumerProvider<EventConsumer<*>>>): Priority {
        return getPriority(consumers.map { it.consumerTypeLiteral })
    }

    @VisibleForTesting
    internal fun getPriority(consumers: Collection<TypeLiteral<EventConsumer<*>>>): Priority {
        // P0 = Highest priority
        return getAll(consumers).minOf { it.priority }
    }

    /**
     * Gets the product area for the consumers with the highest number of tags.
     */
    fun getMostCommonProductArea(consumers: Collection<EventConsumerProvider<EventConsumer<*>>>): ProductArea {
        return getMostCommonProductArea(consumers.map { it.consumerTypeLiteral })
    }

    @VisibleForTesting
    internal fun getMostCommonProductArea(consumers: Collection<TypeLiteral<EventConsumer<*>>>): ProductArea {
        val productAreaAndCounts = getAll(consumers).groupBy { it.productArea }.mapValues { (_, configs) -> configs.size }

        val sortedProductArea = productAreaAndCounts.entries
            .sortedWith(
                compareBy<Map.Entry<ProductArea, Int>> { (_, count) -> count }
                    .thenBy { (area, _) -> area.name },
            )

        val firstProductArea = sortedProductArea.first().key
        return if (productAreaAndCounts.size > 1) {
            // In order to avoid incorrect attribution, we do some special handling for the case where `EVENTS` is tagged. If
            // there is another product area tagged with equal counts as `EVENTS`, we prefer that product area.
            val secondEntry = sortedProductArea[1]

            if (firstProductArea == ProductArea.EVENTS && secondEntry.value == sortedProductArea.first().value) {
                secondEntry.key
            } else {
                firstProductArea
            }
        } else {
            firstProductArea
        }
    }

    /**
     * Gets the product area for the consumers with the highest number of tags.
     */
    fun getAllProductAreas(
        consumers: Collection<EventConsumerProvider<EventConsumer<*>>>,
    ): Map<EventConsumerProvider<EventConsumer<*>>, ProductArea> {
        val byConsumer = getAllProductAreas(consumers.map { it.consumerTypeLiteral })
        return consumers.associateWith { byConsumer.getValue(it.consumerTypeLiteral) }
    }

    @VisibleForTesting
    internal fun getAllProductAreas(
        consumers: Collection<TypeLiteral<EventConsumer<*>>>,
    ): Map<TypeLiteral<EventConsumer<*>>, ProductArea> {
        return consumers.zip(getAll(consumers)).associate { (consumer, config) ->
            consumer to config.productArea
        }
    }

    fun <C> get(
        consumer: EventConsumerProvider<C>,
    ): EventConsumerConfig where C : EventConsumer<Event> {
        return get(consumer.consumerTypeLiteral)
    }

    fun get(consumer: TypeLiteral<out EventConsumer<*>>): EventConsumerConfig {
        return checkNotNull(consumerToConfig[consumer]) {
            "No config found for consumer $consumer, please make sure it's a singleton"
        }
    }

    fun getAll(consumers: Collection<EventConsumerProvider<EventConsumer<*>>>): List<EventConsumerConfig> {
        return consumers.map { get(it) }
    }

    @VisibleForTesting
    internal fun getAll(consumers: Collection<TypeLiteral<EventConsumer<*>>>): List<EventConsumerConfig> {
        return consumers.map { get(it) }
    }

    // This method should only be used for testing purposes.
    @VisibleForTesting
    fun overrideConfig(consumer: TypeLiteral<out EventConsumer<*>>, config: EventConsumerConfig) {
        consumerToConfig[consumer] = config
    }
}
