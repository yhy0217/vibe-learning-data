package com.faire.core.event

import com.faire.common.toDateTime
import com.faire.core.event.EventMetricLabels.TAG_IS_KAFKA
import com.faire.core.event.EventMetricLabels.TAG_SHARD
import com.faire.core.event.EventMetricLabels.TAG_STREAM_NAME
import com.faire.core.event.StreamEventDispatcher.EventStreamSource
import com.faire.core.event.StreamEventDispatcher.StreamRecord
import com.faire.core.event.metrics.BackfillSplitCapFallbackMetric
import com.faire.core.event.metrics.EventConsumerBatchSizeBytesMetric
import com.faire.core.event.metrics.EventConsumerBatchSizeMetric
import com.faire.core.event.metrics.EventConsumerDelaySinceArrivalToKinesisMetric
import com.faire.core.event.metrics.EventConsumerDelaySincePublishMetric
import com.faire.core.event.metrics.EventConsumerLabelScope
import com.faire.core.event.metrics.EventConsumerLabelScope.Labels
import com.faire.core.event.metrics.EventConsumerPayloadDeserializeDurationMetric
import com.faire.core.event.metrics.EventConsumerPayloadSizeBytesMetric
import com.faire.core.event.metrics.EventConsumerProcessBatchDurationMetric
import com.faire.core.event.metrics.EventConsumerProcessEventDurationMetric
import com.faire.core.event.metrics.EventConsumerProcessEventHitsMetric
import com.faire.core.event.metrics.EventDispatchDecisionsMetric
import com.faire.core.inject.ActionScoper
import com.faire.core.inject.seedMapEntry
import com.faire.core.logging.Logger
import com.faire.core.logging.LoggingMdc
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.patchLoggingContext
import com.faire.core.logging.proto.ProductArea
import com.faire.core.logging.setProductArea
import com.faire.core.observability.metrics.toMetricLabels
import com.faire.core.observability.metrics.withLabels
import com.faire.core.session.RequestInformation
import com.faire.core.time.Clock
import com.faire.core.tracing.setError
import com.faire.core.tracing.trace
import com.faire.deadline.DeadlineProvider
import com.faire.kafka.schema.serializer.KafkaWireDeserializer
import com.faire.ratelimit.InMemoryRateLimiterFactory
import com.faire.ratelimit.RateLimitConfiguration
import com.faire.settings.Settings
import com.google.gson.Gson
import com.google.inject.Key
import com.google.inject.Provider
import com.google.inject.assistedinject.Assisted
import com.squareup.wire.Message
import com.squareup.wire.ProtoAdapter
import io.opentracing.Tracer
import jakarta.inject.Inject
import okio.ByteString.Companion.toByteString
import java.lang.reflect.ParameterizedType
import java.util.Collections
import java.util.IdentityHashMap
import java.util.Optional

private const val PUBLISHER_KEY = "publisher"
private const val PUBLISHED_AT_KEY = "published_at"
private const val DELAY_SINCE_PUBLISH_KEY = "delay_since_publish_ms"
private const val DELAY_SINCE_ARRIVAL_TO_KINESIS_KEY = "delay_since_arrival_to_kinesis_ms"
private const val HEADER_PUBLISHED_AT_MILLIS = "published_at_ms"
private const val HEADER_DISPATCHED_AT_MILLIS = "dispatched_at_ms"
private const val HEADER_ROOT_OPERATION_ID = "root_operation_id"
private const val HEADER_ROOT_OPERATION_TYPE = "root_operation_type"
private const val HEADER_PUBLISHER = "publisher"
private const val HEADER_PUBLISHER_REGION = "publisher_region"
private const val HEADER_PUBLISHER_ENVIRONMENT = "publisher_environment"

private val logger = Logger.getLogger(ProductArea.EVENTS)
private val slowLogger = SlowLogger(logger)

internal class RealStreamEventDispatcher @Inject constructor(
    private val clock: Clock,
    private val gson: Gson,
    private val tracer: Tracer,
    private val deadlineProvider: DeadlineProvider,
    private val actionScoper: ActionScoper,
    private val consumerConfigs: EventConsumerConfigs,
    inMemoryRateLimiterFactory: InMemoryRateLimiterFactory,
    multiRegionEventConsumerHelperFactory: MultiRegionEventConsumerHelper.Factory,
    private val publisherEnvironmentDispatchFilter: PublisherEnvironmentDispatchFilter,
    eventConsumptionMetricsDirectorFactory: EventConsumptionMetricsDirector.Factory,
    batchEventStreamConsumerDirectorFactory: BatchEventStreamConsumerDirector.Factory,
    private val settingsProvider: Provider<Settings>,
    @Assisted private val consumerProviders: EventStreamConsumerProviders,
    @Assisted("streamId") private val streamId: String,
    @Assisted("logId") private val logId: String,
    @Assisted private val retryHandler: EventRetryStrategy,
) : StreamEventDispatcher {

    private val logDelayedRateLimiter = inMemoryRateLimiterFactory.create(RateLimitConfiguration.LOG_EVENT_CONSUMER_DELAY)

    /**
     * Check [EventConsumerConfigs] for how we check and resolve conflicts between different consumer configs.
     */
    private val streamName = consumerProviders.streamName
    private val eventClass = consumerConfigs.getEventClass(consumerProviders)
    private val isExternalEventStream = consumerConfigs.isExternalEventStream(consumerProviders)
    private val encoding = consumerConfigs.getEncoding(consumerProviders)
    private val priority = consumerConfigs.getPriority(consumerProviders)
    private val commonProductArea = consumerConfigs.getMostCommonProductArea(consumerProviders)
    private val productAreasByConsumer = consumerConfigs.getAllProductAreas(consumerProviders)

    private val multiRegionEventConsumerHelper = multiRegionEventConsumerHelperFactory.create(streamName)
    private val eventConsumptionMetricsDirector = eventConsumptionMetricsDirectorFactory.create(
        consumerProviders = consumerProviders,
        streamId = streamId,
    )
    private val batchEventStreamConsumerDirector = batchEventStreamConsumerDirectorFactory.create(
        consumerProviders = consumerProviders,
        multiRegionEventConsumerHelper = multiRegionEventConsumerHelper,
        eventConsumptionMetricsDirector = eventConsumptionMetricsDirector,
        retryHandler = retryHandler,
    )

    /** A type like EventWrapper<MyEvent> for deserializing */
    private val eventWrapperType = eventClass.kotlin.eventWrapperType()
    private val protoType = (
        eventClass.genericInterfaces.find { interfaceType ->
            interfaceType is ParameterizedType &&
                (interfaceType.rawType as? Class<*>) == ProtoEvent::class.java
        } as? ParameterizedType
        )?.actualTypeArguments?.singleOrNull()

    init {
        if (consumerProviders.isEmpty()) {
            logger.warn("No event consumers registered for $streamName")
        }
    }

    override fun dispatchRecords(
        records: List<StreamRecord>,
        source: EventStreamSource,
    ) {
        val isKafka = source == EventStreamSource.KAFKA
        val logMetadata = mapOf(
            TAG_IS_KAFKA to isKafka.toString(),
        )

        withLabels<EventConsumerLabelScope>(
            listOf(
                Labels.STREAM_NAME withValue streamName.streamName,
                Labels.IS_KAFKA withValue isKafka,
                Labels.PRIORITY withValue priority,
                *commonProductArea.toMetricLabels(),
            ),
        ) {
            EventConsumerBatchSizeBytesMetric.record(records.sumOf { it.data.remaining() })

            // Create a base action scope.
            val actionScopeSeed: Map<Key<*>, Any?> = mapOf(
                seedMapEntry(Optional.empty<RequestInformation>()),
            )

            actionScoper.with(actionScopeSeed) {
                EventConsumerBatchSizeMetric.record(records.size)
                EventConsumerProcessBatchDurationMetric.trackExecutionTime {
                    processBatch(records, logMetadata)
                }
            }
        }
    }

    private fun processBatch(
        records: List<StreamRecord>,
        logMetadata: Map<String, String>,
    ) {
        val wrappers = records.mapNotNull { record ->
            val rawRecordBytes = record.data.duplicate().let { byteBuffer ->
                val bytes = ByteArray(byteBuffer.remaining())
                byteBuffer.get(bytes)
                bytes
            }
            val data = rawRecordBytes.toByteString().utf8()

            val metricEncoding = deserializeMetricEncoding()
            val streamNameLabel = streamName.streamName
            val deserializeLabels = listOf(
                EventConsumerPayloadDeserializeDurationMetric.Labels.ENCODING withValue metricEncoding,
                EventConsumerPayloadDeserializeDurationMetric.Labels.STREAM_NAME withValue streamNameLabel,
            )
            val sizeLabels = listOf(
                EventConsumerPayloadSizeBytesMetric.Labels.ENCODING withValue metricEncoding,
                EventConsumerPayloadSizeBytesMetric.Labels.STREAM_NAME withValue streamNameLabel,
            )

            val wrapper = try {
                val timedDeserialize = clock.timeAction {
                    when {
                        isExternalEventStream -> {
                            val event = gson.fromJson(data, eventClass)
                            val publisherAwareExternalEvent = event as? PublisherAwareExternalEvent

                            EventWrapper<Event>(
                                event = event,
                                published_at = clock.currentDateTime(),
                                dispatched_at = clock.currentDateTime(),
                                root_operation_id = null,
                                root_operation_type = null,
                                publisher = publisherAwareExternalEvent?.publisher(),
                                publisher_region = publisherAwareExternalEvent?.publisherRegion(),
                            )
                        }

                        encoding == EventEncoding.PROTO -> deserializeProtoEvent(rawRecordBytes, record.headers)

                        else -> gson.fromJson(data, eventWrapperType)
                    }
                }
                EventConsumerPayloadDeserializeDurationMetric.record(
                    timedDeserialize.duration.toMillis(),
                    *deserializeLabels.toTypedArray(),
                )
                timedDeserialize.result
            } catch (e: Exception) {
                logger.error(
                    throwable = e,
                    message = "Failed to deserialize event from $logId of type ${eventClass.simpleName} from: $data",
                    metadata = logMetadata,
                )

                // Publish a retry job. Although this isn't a transient error, optimistically engs will notice the problem and
                // deploy a fix, so we can recover the event.
                retryHandler.retryForDeserializationFailure(
                    eventWrapperBase64 = rawRecordBytes.toByteString().base64(),
                    headers = record.headers,
                )

                return@mapNotNull null
            }

            EventConsumerPayloadSizeBytesMetric.record(
                rawRecordBytes.size,
                *sizeLabels.toTypedArray(),
            )

            val delaySincePublish = clock.currentTimeMillis() - wrapper.published_at.millis
            val delaySinceArrivalToKinesis = clock.currentTimeMillis() - record.approximateArrivalTimestamp.toEpochMilli()

            // The remaining required labels are being set in the context by the caller.
            withLabels<EventConsumerLabelScope>(
                listOf(
                    Labels.PUBLISHER withValue wrapper.publisher,
                    Labels.EXTERNAL withValue isExternalEventStream,
                ),
            ) {
                EventConsumerDelaySincePublishMetric.record(delaySincePublish)
                EventConsumerDelaySinceArrivalToKinesisMetric.record(delaySinceArrivalToKinesis)
            }

            // Ratelimit logs because when there is a backlog we would log on every event.
            if (delaySincePublish > 60_000L && logDelayedRateLimiter.tryAcquire(logId)) {
                logger.info(
                    message = "Event took over 60s to receive after publish!",
                    metadata = logMetadata + mapOf(
                        TAG_STREAM_NAME to streamName.streamName,
                        TAG_SHARD to streamId,
                        LoggingMdc.ROOT_OPERATION_ID_KEY to (wrapper.root_operation_id ?: ""),
                        PUBLISHER_KEY to (wrapper.publisher ?: ""),
                        PUBLISHED_AT_KEY to wrapper.published_at,
                        DELAY_SINCE_PUBLISH_KEY to delaySincePublish,
                        DELAY_SINCE_ARRIVAL_TO_KINESIS_KEY to delaySinceArrivalToKinesis,
                    ),
                )
            }

            wrapper
        }

        // We consume batches from the same publisher and region, in order to have the same metric and logging tags.
        // This is a bit of a compromise, since it's obviously more efficient to consume the entire batch at once.
        // However, in many realistic cases all events will come from the same publisher and region.
        val settings = settingsProvider.get()
        val splitMode = resolveBackfillSplitMode(settings)
        val maxCallsPerChunk = if (splitMode == BackfillSplitMode.ENABLED_CAPPED) {
            settings.get(EventSettings.BACKFILL_SPLIT_MAX_CALLS_PER_CHUNK)
        } else {
            null
        }
        val recordSplitShadowMetrics = consumerProviders.batchEventConsumerProviders.isNotEmpty() &&
            settings.get(EventSettings.BACKFILL_SPLIT_SHADOW_METRICS_ENABLED)
        val wrappersByPublisher = wrappers.groupBy { it.publisher.orEmpty() to it.publisher_region.orEmpty() }

        for ((publisherInfo, wrappersForPublisher) in wrappersByPublisher) {
            val (publisher, publisherRegion) = publisherInfo

            // For consuming metrics with multiple consumers on each event, we consider consumers as all or nothing.
            // This makes it easy to match up publish and consume counts when looking at dashboards.
            // If any batched consumer failed, we failed to consume all the events.
            // Otherwise, any events where at least one consumer failed is a failed event.
            var successCount = consumeSingle(
                consumerProviders = consumerProviders.singleEventConsumerProviders,
                publisher = publisher,
                publisherRegion = publisherRegion,
                wrappers = wrappersForPublisher,
                logMetadata = logMetadata,
            )

            if (recordSplitShadowMetrics) {
                try {
                    val dispatchable by lazy {
                        dispatchableToAnyBatchConsumer(wrappersForPublisher, consumerProviders.batchEventConsumerProviders)
                    }
                    BackfillSplitShadowMetrics.record(streamName.streamName, wrappersForPublisher) { call ->
                        call.filter { it in dispatchable }
                    }
                } catch (e: Exception) {
                    slowLogger.warn(
                        key = "backfill-split-shadow-metrics-failure",
                        throwable = e,
                        messageSupplier = { "Failed to record backfill split shadow metrics" },
                        metadataSupplier = { logMetadata },
                    )
                }
            }
            val splitCalls by lazy {
                partitionBackfillCalls(wrappersForPublisher, maxCallsPerChunk)
            }
            val stopwatch = clock.createStopwatch()
            for (consumerProvider in consumerProviders.batchEventConsumerProviders) {
                val consumerPolicy = consumerConfigs.get(consumerProvider).backfillChunkSplitPolicy
                val batchCalls = if (
                    splitMode != BackfillSplitMode.DISABLED &&
                    consumerPolicy == BackfillChunkSplitPolicy.SPLIT
                ) {
                    splitCalls
                } else {
                    listOf(wrappersForPublisher)
                }
                for (callWrappers in batchCalls) {
                    val dispatchableWrappers = getDispatchableEventWrappers(callWrappers, consumerProvider)
                    val success = batchEventStreamConsumerDirector
                        .consumeBatch(
                            consumerProvider = consumerProvider,
                            publisher = publisher,
                            publisherRegion = publisherRegion,
                            wrappers = dispatchableWrappers,
                            logMetadata = logMetadata,
                        )
                    if (!success) {
                        successCount = 0
                    }
                }
            }
            val totalBatchTime = stopwatch.elapsed()

            withLabels<EventConsumerLabelScope>(
                listOf(
                    Labels.PUBLISHER withValue publisher,
                    Labels.EXTERNAL withValue isExternalEventStream,
                    Labels.PUBLISHER_REGION withValue publisherRegion,
                ),
            ) {
                // If we didn't do any batch consumption, then we don't need to record the metric since it's not an
                // accurate representation of how long it actually took to process the event.
                if (consumerProviders.batchEventConsumerProviders.isNotEmpty()) {
                    EventConsumerProcessEventDurationMetric.record(
                        // Can't tell how long each event took in batched consumers, so use the average.
                        totalBatchTime.toMillis() / wrappersForPublisher.size,
                    )
                }

                EventConsumerProcessEventHitsMetric.record(
                    successCount,
                    EventConsumerProcessEventHitsMetric.Labels.STATUS withValue EventMetricLabels.Status.Success,
                )

                if (successCount != wrappersForPublisher.size) {
                    EventConsumerProcessEventHitsMetric.record(
                        wrappersForPublisher.size - successCount,
                        EventConsumerProcessEventHitsMetric.Labels.STATUS withValue EventMetricLabels.Status.Failed,
                    )
                }
            }
        }
    }

    /**
     * Calls all per-event consumers and returns how many events were successfully consumed by all consumers.
     */
    private fun consumeSingle(
        consumerProviders: Set<EventConsumerProvider<SingleEventConsumer<Event>>>,
        publisher: String,
        publisherRegion: String,
        wrappers: List<EventWrapper<Event>>,
        logMetadata: Map<String, String>,
    ): Int {
        var successes = 0

        val orderedWrappers = wrappers.sortedBy { it.dispatched_at }

        // If there are no single consumers, then we don't need to do any work here.
        // To maintain this method's contract, we return the count _as if_ we had processed them.
        if (consumerProviders.isEmpty()) {
            return orderedWrappers.size
        }

        for (wrapper in orderedWrappers) {
            // This metric reports how long it takes this service to process this event, as in all consumers.
            EventConsumerProcessEventDurationMetric.trackExecutionTime(
                listOf(
                    Labels.PUBLISHER withValue publisher,
                    Labels.PUBLISHER_REGION withValue publisherRegion,
                    Labels.EXTERNAL withValue isExternalEventStream,
                ),
            ) {
                var success = true
                val eventDataToString = wrapper.event.toString()
                for (consumerProvider in consumerProviders) {
                    val consumerName = consumerProvider.consumerType.name
                    val productArea = productAreasByConsumer.getValue(consumerProvider as EventConsumerProvider<EventConsumer<*>>)
                    val eventWrapperToConsume = getDispatchableEventWrappers(listOf(wrapper), consumerProvider).firstOrNull()
                        ?: continue

                    multiRegionEventConsumerHelper.maybeSleepWhenConsumingOtherRegionEvent(eventWrapperToConsume)

                    val consumer = consumerProvider.get()

                    eventConsumptionMetricsDirector.enterEventProcessSpan(
                        wrappers = listOf(wrapper),
                        publisher = publisher,
                        publisherRegion = publisherRegion,
                        consumerName = consumerName,
                        logMetadata = logMetadata,
                    ) { span ->
                        try {
                            tracer.trace(EventMetricLabels.OPERATION_CONSUME, consumerName) { operationSpan ->
                                operationSpan.setProductArea(productArea)
                                LoggingMdc.patchLoggingContext(productArea)
                                deadlineProvider.set(clock.currentInstant().plus(StreamEventDispatcher.EVENT_CONSUMER_DEADLINE))
                                consumer.consume(eventWrapperToConsume.event)
                            }
                        } catch (th: Throwable) {
                            // The stream won't redeliver this record, so we need to enqueue a job to retry this event consumer.
                            logger.error(
                                throwable = th,
                                message = "Consumer failed to consume event, will retry in job: $eventDataToString",
                                metadata = logMetadata,
                            )
                            retryHandler.retryForConsumptionFailure(
                                eventWrapper = wrapper,
                                consumerName = consumerName,
                            )
                            span.setError(th)
                            success = false
                        } finally {
                            deadlineProvider.remove()
                        }
                    }
                }

                if (success) {
                    successes++
                }
            }
        }

        return successes
    }

    private fun deserializeMetricEncoding(): EventEncoding {
        return when {
            isExternalEventStream -> EventEncoding.JSON
            encoding == EventEncoding.PROTO -> EventEncoding.PROTO
            else -> EventEncoding.JSON
        }
    }

    private fun dispatchableToAnyBatchConsumer(
        wrappers: List<EventWrapper<Event>>,
        batchConsumerProviders: Set<EventConsumerProvider<BatchEventConsumer<Event>>>,
    ): Set<EventWrapper<Event>> {
        val environmentFiltered = publisherEnvironmentDispatchFilter.dispatchableInCurrentEnvironment(wrappers)
        return batchConsumerProviders.flatMapTo(Collections.newSetFromMap(IdentityHashMap())) {
            multiRegionEventConsumerHelper.filterEventWrappersForMultiRegion(environmentFiltered, it)
        }
    }

    private fun getDispatchableEventWrappers(
        wrappers: Collection<EventWrapper<Event>>,
        consumerProvider: EventConsumerProvider<*>,
    ): List<EventWrapper<Event>> {
        val environmentFilteredWrappers = publisherEnvironmentDispatchFilter.dispatchableInCurrentEnvironment(wrappers)
        val filteredWrappers = multiRegionEventConsumerHelper.filterEventWrappersForMultiRegion(
            wrappers = environmentFilteredWrappers,
            consumerProvider = consumerProvider,
        )

        EventDispatchDecisionsMetric.record(
            filteredWrappers.size,
            EventDispatchDecisionsMetric.Labels.STREAM_NAME withValue streamName.streamName,
            EventDispatchDecisionsMetric.Labels.DISPATCH_DECISION withValue DispatchDecision.DISPATCH,
            EventDispatchDecisionsMetric.Labels.CONSUMER withValue consumerProvider.consumerType.kotlin,
        )

        EventDispatchDecisionsMetric.record(
            wrappers.size - environmentFilteredWrappers.size,
            EventDispatchDecisionsMetric.Labels.STREAM_NAME withValue streamName.streamName,
            EventDispatchDecisionsMetric.Labels.DISPATCH_DECISION withValue DispatchDecision.REJECT_PUBLISHER_ENVIRONMENT,
            EventDispatchDecisionsMetric.Labels.CONSUMER withValue consumerProvider.consumerType.kotlin,
        )

        EventDispatchDecisionsMetric.record(
            environmentFilteredWrappers.size - filteredWrappers.size,
            EventDispatchDecisionsMetric.Labels.STREAM_NAME withValue streamName.streamName,
            EventDispatchDecisionsMetric.Labels.DISPATCH_DECISION withValue DispatchDecision.REJECT_MULTI_REGION_STRATEGY,
            EventDispatchDecisionsMetric.Labels.CONSUMER withValue consumerProvider.consumerType.kotlin,
        )

        return filteredWrappers
    }

    private fun resolveBackfillSplitMode(settings: Settings): BackfillSplitMode {
        val excludedStreams = settings.get(EventSettings.BACKFILL_CHUNK_SPLIT_EXCLUDED_STREAMS)
        if ("*" in excludedStreams || streamName.streamName in excludedStreams) {
            return BackfillSplitMode.DISABLED
        }
        if (settings.get(EventSettings.ENABLE_BACKFILL_CHUNK_SPLIT)) {
            return BackfillSplitMode.ENABLED_CAPPED
        }
        val legacyEnabledStreams = settings.get(EventSettings.SPLIT_BACKFILL_EVENTS_INTO_SEPARATE_CHUNK)
        return if ("*" in legacyEnabledStreams || streamName.streamName in legacyEnabledStreams) {
            BackfillSplitMode.LEGACY_UNCAPPED
        } else {
            BackfillSplitMode.DISABLED
        }
    }

    private fun partitionBackfillCalls(
        wrappers: List<EventWrapper<Event>>,
        maxCallsPerChunk: Int?,
    ): List<List<EventWrapper<Event>>> {
        if (wrappers.none { BackfillChunkPartitioner.backfillRun(it) != null }) {
            return listOf(wrappers)
        }
        val grouped = BackfillChunkPartitioner.grouped(wrappers)
        if (maxCallsPerChunk != null && grouped.size > 1 && grouped.size > maxCallsPerChunk) {
            BackfillSplitCapFallbackMetric.increment(
                BackfillSplitCapFallbackMetric.Labels.STREAM_NAME withValue streamName.streamName,
            )
            return listOf(wrappers)
        }
        return grouped
    }

    private enum class BackfillSplitMode {
        DISABLED,
        LEGACY_UNCAPPED,
        ENABLED_CAPPED,
    }

    private fun deserializeProtoEvent(
        confluentEncodedBytes: ByteArray,
        headers: Map<String, ByteArray>,
    ): EventWrapper<Event> {
        val protoEventType = checkNotNull(protoType) {
            "Unable to infer ProtoEvent type for ${eventClass.name}"
        }
        val protoClass = when (protoEventType) {
            is ParameterizedType -> protoEventType.rawType as? Class<*>
            is Class<*> -> protoEventType
            else -> null
        }
        requireNotNull(protoClass) { "Unable to infer proto class for ${eventClass.name}" }

        val adapterField = protoClass.getDeclaredField("ADAPTER")
        adapterField.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        val adapter = adapterField.get(null) as ProtoAdapter<Message<*, *>>
        val wirePayload = KafkaWireDeserializer.deserialize(confluentEncodedBytes)
        val proto = adapter.decode(wirePayload)

        val constructor = eventClass.constructors.singleOrNull()
            ?: error("Proto event ${eventClass.name} must declare a single constructor")
        val event = constructor.newInstance(proto) as Event

        return EventWrapper(
            event = event,
            published_at = headers[HEADER_PUBLISHED_AT_MILLIS]
                ?.toString(Charsets.UTF_8)
                ?.toLongOrNull()
                ?.toDateTime()
                ?: clock.currentDateTime(),
            dispatched_at = headers[HEADER_DISPATCHED_AT_MILLIS]
                ?.toString(Charsets.UTF_8)
                ?.toLongOrNull()
                ?.toDateTime()
                ?: clock.currentDateTime(),
            root_operation_id = headers[HEADER_ROOT_OPERATION_ID]?.toString(Charsets.UTF_8),
            root_operation_type = headers[HEADER_ROOT_OPERATION_TYPE]?.toString(Charsets.UTF_8),
            publisher = headers[HEADER_PUBLISHER]?.toString(Charsets.UTF_8),
            publisher_region = headers[HEADER_PUBLISHER_REGION]?.toString(Charsets.UTF_8),
            publisher_environment = headers[HEADER_PUBLISHER_ENVIRONMENT]?.toString(Charsets.UTF_8),
        )
    }

    internal enum class DispatchDecision {
        DISPATCH,
        REJECT_MULTI_REGION_STRATEGY,
        REJECT_PUBLISHER_ENVIRONMENT,
        REJECT_UNKNOWN_REASON,
    }
}
