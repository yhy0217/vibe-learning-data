package com.faire.core.event

import com.faire.common.Randoms
import com.faire.core.env.ConfigVars
import com.faire.core.event.metrics.InMemoryRetryAttemptCounter
import com.faire.core.event.metrics.InMemoryRetryAttemptDurationMetric
import com.faire.core.event.metrics.InMemoryRetryDeserializationFailuresDroppedCounter
import com.faire.core.event.metrics.InMemoryRetryNoConsumersFoundCounter
import com.faire.core.event.metrics.InMemoryRetryRejectedCounter
import com.faire.core.event.metrics.InMemoryRetrySubmittedCounter
import com.faire.core.executors.FaireExecutors
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import java.time.Duration
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.min
import kotlin.math.pow

private val logger = Logger.getLogger(ProductArea.EVENTS)

/**
 * In-memory retry strategy for per-pod event consumers where retries must happen on the same pod.
 * Uses exponential backoff with jitter to schedule failed event consumption attempts for retry.
 *
 * This strategy handles temporary failures by scheduling retry attempts on a dedicated
 * scheduled executor service. It uses exponential backoff with configurable jitter to
 * avoid thundering herd problems. The strategy tracks pending tasks to prevent memory
 * exhaustion and drops retry attempts when capacity limits are exceeded.
 */
class InMemoryRetryStrategy private constructor(
    private val streamName: StreamName,
    private val scheduledRetryExecutor: ScheduledExecutorService,
    private val eventRetryExecutor: EventRetryExecutor,
    private val randoms: Randoms,
    private val configVars: ConfigVars,
) : EventRetryStrategy {

    private val pendingTasks = AtomicInteger(0)
    private val maxRetryAttempts = configVars.getInt(EventConfigKey.IN_MEMORY_EVENT_RETRY_MAX_ATTEMPTS)
    private val initialDelay = Duration.ofSeconds(
        configVars.getLong(EventConfigKey.IN_MEMORY_EVENT_RETRY_INITIAL_DELAY_SECONDS),
    )
    private val maxDelay = Duration.ofSeconds(
        configVars.getLong(EventConfigKey.IN_MEMORY_EVENT_RETRY_MAX_DELAY_SECONDS),
    )
    private val backoffMultiplier = configVars.getDouble(EventConfigKey.IN_MEMORY_EVENT_RETRY_BACKOFF_MULTIPLIER)
    private val jitterFactor = configVars.getDouble(EventConfigKey.IN_MEMORY_EVENT_RETRY_JITTER_FACTOR)
    private val maxPendingTasksPerStream = configVars.getInt(EventConfigKey.IN_MEMORY_EVENT_RETRY_MAX_PENDING_TASKS)

    override fun retryForDeserializationFailure(
        eventWrapperBase64: String,
        headers: Map<String, ByteArray>,
    ) {
        // Unlike with SQS retries where a future deployment may fix the deserialization issue, this would just
        // fail continuously, so we just drop the event.
        InMemoryRetryDeserializationFailuresDroppedCounter.increment(
            InMemoryRetryDeserializationFailuresDroppedCounter.Labels.STREAM_NAME withValue streamName.toString(),
        )
    }

    override fun <E : Event> retryForConsumptionFailure(
        eventWrapper: EventWrapper<E>,
        consumerName: String,
    ) {
        if (isPendingTasksAtCapacity(consumerName)) return

        scheduleRetryWithErrorHandling(
            eventWrapper = eventWrapper,
            consumerName = consumerName,
            attempt = 1,
        )

        InMemoryRetrySubmittedCounter.increment(
            InMemoryRetrySubmittedCounter.Labels.STREAM_NAME withValue streamName.toString(),
            InMemoryRetrySubmittedCounter.Labels.CONSUMER_NAME withValue consumerName,
        )
    }

    /**
     * Execute the retry by delegating to EventRetryExecutor.
     */
    private fun <E : Event> executeRetry(
        eventWrapper: EventWrapper<E>,
        consumerName: String,
        attempt: Int,
    ) {
        val consumers = eventRetryExecutor.resolveConsumers(streamName, consumerName)

        if (consumers.isEmpty()) {
            InMemoryRetryNoConsumersFoundCounter.increment(
                InMemoryRetryNoConsumersFoundCounter.Labels.STREAM_NAME withValue streamName.toString(),
                InMemoryRetryNoConsumersFoundCounter.Labels.CONSUMER_NAME withValue consumerName,
            )
            return
        }

        val success = InMemoryRetryAttemptDurationMetric.trackExecutionTime(
            labels = listOf(
                InMemoryRetryAttemptDurationMetric.Labels.STREAM_NAME withValue streamName.toString(),
                InMemoryRetryAttemptDurationMetric.Labels.CONSUMER_NAME withValue consumerName,
            ),
        ) {
            eventRetryExecutor.executeConsumers(
                consumers = consumers,
                eventWrapper = eventWrapper,
                streamName = streamName,
                consumerName = consumerName,
            )
        }

        InMemoryRetryAttemptCounter.increment(
            InMemoryRetryAttemptCounter.Labels.STREAM_NAME withValue streamName.toString(),
            InMemoryRetryAttemptCounter.Labels.CONSUMER_NAME withValue consumerName,
            InMemoryRetryAttemptCounter.Labels.SUCCESS withValue success,
        )

        if (success) {
            return
        }

        // Schedule next attempt if we haven't exceeded max attempts
        if (attempt < maxRetryAttempts) {
            if (isPendingTasksAtCapacity(consumerName)) return

            scheduleRetryWithErrorHandling(
                eventWrapper = eventWrapper,
                consumerName = consumerName,
                attempt = attempt + 1,
            )
        }
    }

    /**
     * Calculate exponential backoff delay with jitter.
     */
    private fun calculateDelay(attempt: Int): Duration {
        val baseDelayMs = initialDelay.toMillis() * backoffMultiplier.pow(attempt - 1).toLong()
        val jitterRange = baseDelayMs * jitterFactor
        val jitter = randoms.nextDoubleBetween(-jitterRange, jitterRange)
        val delayWithJitterMs = (baseDelayMs + jitter).toLong()
        val finalDelayMs = min(delayWithJitterMs, maxDelay.toMillis())
        return Duration.ofMillis(finalDelayMs)
    }

    private fun isPendingTasksAtCapacity(consumerName: String): Boolean {
        val currentPendingCount = pendingTasks.get()
        if (currentPendingCount >= maxPendingTasksPerStream) {
            logger.error(
                "Max pending retry tasks reached for stream $streamName, consumer $consumerName. Dropping retry.",
                mapOf(
                    "streamName" to streamName.toString(),
                    "consumerName" to consumerName,
                    "maxPendingTasks" to maxPendingTasksPerStream,
                    "currentPendingTasks" to currentPendingCount,
                ),
            )
            incrementRejectionCounter(consumerName)
            return true
        }
        return false
    }

    private fun <E : Event> scheduleRetryWithErrorHandling(
        eventWrapper: EventWrapper<E>,
        consumerName: String,
        attempt: Int,
    ) {
        val delay = calculateDelay(attempt)
        try {
            pendingTasks.incrementAndGet()
            scheduledRetryExecutor.schedule(
                {
                    try {
                        executeRetry(eventWrapper, consumerName, attempt)
                    } finally {
                        pendingTasks.decrementAndGet()
                    }
                },
                delay.toMillis(),
                TimeUnit.MILLISECONDS,
            )
        } catch (e: RejectedExecutionException) {
            pendingTasks.decrementAndGet()
            incrementRejectionCounter(consumerName)
            logger.error(
                e,
                "Retry task rejected for stream $streamName, consumer $consumerName",
                mapOf(
                    "streamName" to streamName.toString(),
                    "consumerName" to consumerName,
                    "attempt" to attempt,
                ),
            )
        }
    }

    private fun incrementRejectionCounter(consumerName: String) {
        InMemoryRetryRejectedCounter.increment(
            InMemoryRetryRejectedCounter.Labels.STREAM_NAME withValue streamName.toString(),
            InMemoryRetryRejectedCounter.Labels.CONSUMER_NAME withValue consumerName,
        )
    }

    class Factory internal constructor(
        private val faireExecutors: FaireExecutors,
        private val eventRetryExecutor: EventRetryExecutor,
        private val randoms: Randoms,
        private val configVars: ConfigVars,
    ) : EventRetryStrategy.Factory {
        override fun create(
            streamName: StreamName,
            streamId: String,
        ): EventRetryStrategy {
            // Create a dedicated executor per stream so that one stream's retries don't starve the others
            val scheduledRetryExecutor = faireExecutors.newScheduledThreadPool(
                executorServiceName = "InMemoryEventRetry-$streamId",
                threadPoolSize = configVars.getInt(EventConfigKey.IN_MEMORY_EVENT_RETRY_THREAD_POOL_SIZE),
                // TODO (stuart.squires): find a way to reduce cardinality and re-enable this
                disableMetrics = true,
            )

            return InMemoryRetryStrategy(
                streamName = streamName,
                scheduledRetryExecutor = scheduledRetryExecutor,
                eventRetryExecutor = eventRetryExecutor,
                randoms = randoms,
                configVars = configVars,
            )
        }
    }
}
