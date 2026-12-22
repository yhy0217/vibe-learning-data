package com.faire.core.event

import com.faire.core.env.AwsRegion
import com.faire.core.env.ServiceName
import com.faire.core.inject.typeLiteral
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.google.inject.Binder
import com.google.inject.Key
import com.google.inject.TypeLiteral
import com.google.inject.multibindings.MapBinder
import com.google.inject.multibindings.Multibinder
import com.squareup.moshi.Types
import java.lang.reflect.ParameterizedType

/**
 * Base class adding common functionality for implementing event consumer modules.
 */
sealed class BaseEventConsumerModule<C : EventConsumer<*>>(
    val consumerTypeLiteral: TypeLiteral<C>,
    private val batchSize: Int?,
    val multiRegionStrategy: MultiRegionStrategy?,
    val eventConsumptionStrategy: EventConsumptionStrategy,
    val priority: Priority?,
    val productArea: ProductArea?,
    private val serviceName: ServiceName? = null,
    private val awsRegion: AwsRegion? = null,
    private val backfillChunkSplitPolicy: BackfillChunkSplitPolicy? = null,
    consumerIdOverride: EventConsumerId? = null,
) : KAbstractModule() {
    val consumerId: EventConsumerId? = consumerIdOverride ?: EventConsumerIdDeriver.derive(consumerTypeLiteral)

    private val eventClass: Class<out Event>
    private val encoding: EventEncoding
    protected val streamName: StreamName

    init {
        val typedClass = consumerTypeLiteral.getSupertype(EventConsumer::class.java).type as ParameterizedType

        @Suppress("UNCHECKED_CAST")
        eventClass = (Types.getRawType(typedClass.actualTypeArguments.single()) as Class<out Event>)

        encoding = if (ProtoEvent::class.java.isAssignableFrom(eventClass)) {
            EventEncoding.PROTO
        } else {
            EventEncoding.JSON
        }
        val baseStreamName = eventStreamName(eventClass, serviceName, awsRegion)
        require(!baseStreamName.streamName.startsWith("proto_")) {
            "Event @EventStreamName '${baseStreamName.streamName}' must not start with 'proto_'. " +
                "The 'proto_' prefix is reserved for use by the event infrastructure."
        }
        streamName = if (encoding == EventEncoding.PROTO) {
            StreamName("proto_${baseStreamName.streamName}")
        } else {
            baseStreamName
        }
    }

    override fun configure() {
        install(EventEmptyMapBindingsModule)

        configureOther()

        // this allows us to test event consumer configs
        newSetBinder<BaseEventConsumerModule<*>>().addBinding().toInstance(this)

        // PER_POD consumers use InMemoryRetryStrategy and are not eligible for per-consumer retry queues.
        // Consumers whose derived ID exceeds MAX_LENGTH are also excluded until they get an explicit ID.
        if (eventConsumptionStrategy == EventConsumptionStrategy.PER_SERVICE && consumerId != null) {
            Multibinder.newSetBinder(binder(), String::class.java, ForPerConsumerQueues::class.java)
                .addBinding().toInstance(consumerId.value)
        }
    }

    protected abstract fun configureOther()

    internal inline fun <reified C : EventConsumer<*>> getEventConsumerProvider(): EventConsumerProvider<C> {
        @Suppress("UNCHECKED_CAST")
        return EventConsumerProvider(
            consumerTypeLiteral = consumerTypeLiteral as TypeLiteral<C>,
            provider = getProvider(Key.get(consumerTypeLiteral)),
        )
    }

    private fun eventConsumerConfig(): EventConsumerConfig {
        val overrideMultiRegionStrategy = multiRegionStrategy
            ?: consumerTypeLiteral.rawType.getAnnotation(DefaultMultiRegionStrategy::class.java)?.strategy

        val consumerRawType = consumerTypeLiteral.rawType
        val resolvedBackfillChunkSplitPolicy = when {
            eventConsumptionStrategy == EventConsumptionStrategy.PER_POD -> BackfillChunkSplitPolicy.DO_NOT_SPLIT
            backfillChunkSplitPolicy != null -> backfillChunkSplitPolicy
            else -> consumerRawType.getAnnotation(DefaultBackfillChunkSplitPolicy::class.java)?.policy
                ?: BackfillChunkSplitPolicy.SPLIT
        }

        return EventConsumerConfig(
            streamName = streamName,
            eventClass = eventClass,
            consumerId = consumerId,
            isExternalEventStream = isExternalEventStream(eventClass),
            batchSize = batchSize,
            overrideMultiRegionStrategy = overrideMultiRegionStrategy,
            eventConsumptionStrategy = eventConsumptionStrategy,
            encoding = encoding,
            priority = priority
                ?: getAnnotationValue<EndpointPriority, _>(consumerRawType) { it.priority }
                ?: Priority.DEFAULT,
            productArea = productArea
                ?: checkNotNull(getAnnotationValue<TagProductArea, _>(consumerRawType) { it.area }) {
                    buildString {
                        append("Event consumer ${consumerTypeLiteral.rawType.name} must have product area attribution. ")
                            .appendLine("To tag the product area:")
                        appendLine("1.\t(Recommended) Tag the consumer with `@${TagProductArea::class.simpleName}`")
                        appendLine("2.\tSpecify the product area in the `EventConsumerModule.create(...)` call")
                    }
                },
            kafkaCluster = KafkaClusterResolver.resolve(eventClass),
            backfillChunkSplitPolicy = resolvedBackfillChunkSplitPolicy,
        )
    }

    protected fun bindProviderForEventConfigs(eventConsumerProvider: EventConsumerProvider<out EventConsumer<*>>) {
        val config = eventConsumerConfig()

        val configToConsumersBinder = mapBinderForEventConfigs(binder())

        @Suppress("UNCHECKED_CAST")
        configToConsumersBinder.addBinding(config)
            .toInstance(eventConsumerProvider as EventConsumerProvider<EventConsumer<*>>)
    }

    private inline fun <reified AnnotationType : Annotation, ReturnType> getAnnotationValue(
        consumerType: Class<*>,
        crossinline valueExtractor: (AnnotationType) -> ReturnType,
    ): ReturnType? {
        val consumeMethods = consumerType.methods.asSequence()
            .filter { method ->
                // check batch first as most are batch.
                method.name == BatchEventConsumer<*>::consumeBatch.name ||
                    method.name == SingleEventConsumer<*>::consume.name
            }
            .mapNotNull { it.getAnnotation(AnnotationType::class.java) }
            .mapNotNull { valueExtractor(it) }

        val methodAnnotation = consumeMethods.firstOrNull()

        return methodAnnotation
            ?: consumerType.getDeclaredAnnotation(AnnotationType::class.java)?.let(valueExtractor)
    }

    companion object {
        internal inline fun <reified C : EventConsumer<*>> mapBinderForStreamName(
            binder: Binder,
        ): MapBinder<StreamName, EventConsumerProvider<C>> {
            return MapBinder.newMapBinder(
                binder,
                typeLiteral<StreamName>(),
                typeLiteral<EventConsumerProvider<C>>(),
                ForEventDispatchers::class.java,
            ).permitDuplicates()
        }

        internal fun mapBinderForEventConfigs(
            binder: Binder,
        ): MapBinder<EventConsumerConfig, EventConsumerProvider<EventConsumer<*>>> {
            return MapBinder.newMapBinder(
                binder,
                typeLiteral<EventConsumerConfig>(),
                typeLiteral<EventConsumerProvider<EventConsumer<*>>>(),
                ForEventDispatchers::class.java,
            ).permitDuplicates()
        }
    }
}
