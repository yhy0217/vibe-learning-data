package com.faire.core.event

import com.faire.backfila.client.RunningInBackfillIndicator
import com.faire.core.env.AwsRegion
import com.faire.core.env.ConfigVars
import com.faire.core.env.CoreConfigKey
import com.faire.core.env.Env
import com.faire.core.env.ServiceName
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.LoggingMdc
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.metrics.MetricsClient
import com.faire.persistence.Transactor
import com.faire.vendor.datadog.DatadogApi
import com.google.common.cache.CacheBuilder
import com.google.common.cache.CacheLoader
import com.google.common.cache.LoadingCache
import com.google.gson.Gson
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import okio.ByteString.Companion.encodeUtf8
import org.joda.time.DateTime
import java.time.Duration
import java.util.concurrent.TimeUnit

private val logger = Logger.getLogger(ProductArea.EVENTS)
private val slowLogger = SlowLogger(logger)

private val MAX_BACKFILL_THROTTLE_DELAY_PER_EVENT = Duration.ofSeconds(5)
private const val METRIC_BACKFILL_THROTTLE_DELAY = "faire.event.publisher.backfill_throttle_delay"

@Singleton
internal class RealEventPublisher @Inject constructor(
    private val clock: Clock,
    private val configVars: ConfigVars,
    private val datadogApi: DatadogApi,
    private val env: Env,
    private val eventBus: EventBus,
    private val eventStreams: MutableMap<Class<out Event>, StreamName>,
    private val gson: Gson,
    private val metricsClient: MetricsClient,
    private val jobPublisher: JobPublisher,
    private val serviceName: ServiceName,
    private val transactor: Transactor,
    private val eventFilterManager: EventFilterManager,
    private val awsRegionProvider: Provider<AwsRegion>,
    private val migratingEventHelper: MigratingEventHelper,
    private val eventPublishingEventWrapperComputer: EventPublishingEventWrapperComputer,
) : EventPublisher {
    private val consumerDurationCache: LoadingCache<StreamName, Duration> by lazy {
        CacheBuilder.newBuilder()
            .expireAfterWrite(1, TimeUnit.MINUTES)
            .build(
                CacheLoader.from { streamName ->
                    longestAverageConsumingDurationForStream(streamName) ?: Duration.ZERO
                },
            )
    }

    override fun <E : Event> publishAsync(event: E) = publishInternal(
        event = event,
        doAsync = true,
    )

    override fun <E : Event> publish(event: E) = publishInternal(
        event = event,
        doAsync = false,
    )

    private fun <E : Event> publishInternal(event: E, doAsync: Boolean) {
        val streamName = checkNotNull(eventStreams[event.javaClass]) {
            "Event type ${event.javaClass.simpleName} not configured. " +
                "Did you forget to install a `EventPublisherModule.create<${event.javaClass.simpleName}>()`?"
        }

        if (!shouldPublish(event)) return

        val now = clock.currentDateTime()

        val eventWrapper = EventWrapper(
            event = migratingEventHelper.copyWithEmittingService(event),
            published_at = now,
            dispatched_at = now,
            root_operation_id = LoggingMdc.rootOperationId(),
            root_operation_type = LoggingMdc.rootOperationType(),
            publisher = serviceName.serviceName,
            publisher_region = awsRegionProvider.get().region,
            publisher_environment = env.name,
        )

        val transaction = transactor.joinReadOnly()
        if (transaction?.writable() == true) {
            // No need to publish a job in a backfill, it is already async and retryable.
            if (RunningInBackfillIndicator.inBackfill()
                || configVars.getBoolean(CoreConfigKey.PUBLISH_EVENTS_IN_POST_COMMIT_INSTEAD_OF_JOB)
            ) {
                transaction.addPostCommitTask {
                    eventBus.maybePublishAsync(
                        streamName,
                        eventWrapper,
                        doAsync,
                    )
                }
            } else {
                // Publish a job transactionally so that it can publish the event only if this transaction commits.
                publishEventJob(streamName, eventWrapper)
            }
        } else {
            eventBus.maybePublishAsync(
                streamName,
                eventWrapper,
                doAsync,
            )
        }

        if (shouldThrottleBackfill()) {
            if (transaction != null) {
                transaction.addPostCommitTask { sleepToThrottleBackfill(streamName, numEvents = 1) }
            } else {
                sleepToThrottleBackfill(streamName, numEvents = 1)
            }
        }
    }

    private fun <E : Event> publishEventJob(
        streamName: StreamName,
        eventWrapper: EventWrapper<E>,
    ) {
        jobPublisher.publish(
            PublishEventJob(
                streamName,
                gson.toJson(eventWrapper).encodeUtf8().base64(),
            ),
        )
    }

    override fun <E : Event> publishBatchAsync(
        events: List<E>,
        publishedAt: DateTime,
    ) = publishBatchInternal(
        events = events,
        publishedAt = publishedAt,
        doAsync = true,
    )

    override fun <E : Event> publishBatch(
        events: List<E>,
        publishedAt: DateTime,
    ) = publishBatchInternal(
        events = events,
        publishedAt = publishedAt,
        doAsync = false,
    )

    private fun <E : Event> publishBatchInternal(
        events: List<E>,
        publishedAt: DateTime,
        doAsync: Boolean,
    ) {
        check(!transactor.inTransaction()) { "publishBatch makes RPCs and cannot be called in a transaction" }

        val publishableEvents = events.filter { shouldPublish(it) }
        if (publishableEvents.isEmpty()) return

        val computedWrappers = eventPublishingEventWrapperComputer.computeWrappers(publishableEvents, publishedAt)

        eventBus.maybePublishBatchAsync(
            streamName = computedWrappers.streamName,
            eventWrappers = computedWrappers.eventWrappers,
            doAsync = doAsync,
        )

        if (shouldThrottleBackfill()) {
            sleepToThrottleBackfill(computedWrappers.streamName, events.size)
        }
    }

    private fun shouldPublish(event: Event): Boolean {
        return eventFilterManager.shouldPublishEvent(event)
    }

    // Backfills are low priority. Add delay if a consumer is backlogged to allow it to catch up.
    private fun shouldThrottleBackfill(): Boolean {
        return RunningInBackfillIndicator.inBackfill() &&
            configVars.getBoolean(CoreConfigKey.THROTTLE_BACKFILL_EVENT_PUBLISHES)
    }

    private fun sleepToThrottleBackfill(streamName: StreamName, numEvents: Int) {
        // Delay by about as long as it takes to consume an event, on average, in the slowest consumer.
        // This gives the consumer enough time to consume this event without creating a backlog.
        val sleepAmount = consumerDurationCache[streamName].coerceAtMost(MAX_BACKFILL_THROTTLE_DELAY_PER_EVENT)
        clock.sleepInterruptibly(sleepAmount.toMillis() * numEvents)
        metricsClient.addDistributionMeasureV2(
            metricName = METRIC_BACKFILL_THROTTLE_DELAY,
            value = sleepAmount.toMillis().toDouble(),
        )
    }

    private fun longestAverageConsumingDurationForStream(streamName: StreamName): Duration? {
        val now = clock.currentInstant()

        try {
            val response = datadogApi.metricData(
                fromUnixTime = now.minus(Duration.ofMinutes(5)).epochSecond,
                toUnixTime = now.epochSecond,
                query = "avg:faire.event.consumer.process_event.duration" +
                    "{env:${env.name},streamname:${streamName.streamName}} by {service}",
            ).execute().body()!!

            // Select the highest average processing duration between all services for this event.
            val maxDuration = response.series.mapNotNull { series ->
                series.pointlist
                    .mapNotNull { (_, value) -> value }
                    .maxOrNull()
            }.maxOrNull()

            if (maxDuration == null) {
                slowLogger.warn(
                    key = "backfill-throttle-no-consumer-duration-${streamName.streamName}",
                    messageSupplier = { "No consumer duration found; backfill event publishes are not throttled" },
                    metadataSupplier = { CustomLogDetails.metadata("streamName" to streamName.streamName) },
                )
            }
            return maxDuration?.let { Duration.ofMillis(it.toLong()) }
        } catch (e: Exception) {
            logger.warn(e, "Failed to retrieve consuming durations")
            return null
        }
    }
}
