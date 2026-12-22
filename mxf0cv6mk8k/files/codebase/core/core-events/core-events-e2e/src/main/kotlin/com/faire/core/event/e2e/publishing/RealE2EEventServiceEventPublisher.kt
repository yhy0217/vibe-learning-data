package com.faire.core.event.e2e.publishing

import com.faire.core.env.ConfigVars
import com.faire.core.env.ServiceName
import com.faire.core.event.EventBackfillClient
import com.faire.core.event.EventBackfillClientFactory
import com.faire.core.event.EventWrapper
import com.faire.core.event.PostEventsRequest
import com.faire.core.event.StreamName
import com.faire.core.event.e2e.E2EEventBusConfigKey
import com.faire.core.event.e2e.E2EEventBusConfigKey.E2E_ENABLE_ASYNC_EVENT_WAITING
import com.faire.core.event.e2e.E2EEventBusConfigKey.E2E_EVENT_BUS_PUBLISH_TIMEOUT_MILLIS
import com.faire.core.event.e2e.E2EEventConsumptionFutureCollector
import com.faire.core.event.e2e.InternalE2EEventsClient
import com.faire.core.event.e2e.publishing.E2EEventPublishingPublishedCountMetric.BACKEND_SERVICE_URL
import com.faire.core.http.safeExecute
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.inject.ActionScoper
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.resilience.Resilience
import com.google.gson.Gson
import com.google.inject.Provider
import com.squareup.wire.GrpcException
import com.squareup.wire.GrpcStatus
import io.github.resilience4j.core.IntervalFunction
import io.github.resilience4j.retry.RetryConfig
import jakarta.inject.Inject
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.io.IOException
import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutorService

private val logger = Logger.getLogger(ProductArea.E2E)

/**
 * Executes event publication to different services via the [EventBackfillClient] interface. This executes publishes in
 * parallel and awaits their consumption via [E2EEventConsumptionFutureCollector].
 *
 * If in an [misk.scope.ActionScope], futures are *not* immediately awaited, but will be provided to
 * [actionScopedE2EEventConsumptionFutureCollectorProvider] for later awaiting.
 */
internal class RealE2EEventServiceEventPublisher @Inject constructor(
    private val gson: Gson,
    private val resilience: Resilience,
    private val internalE2EEventsClient: InternalE2EEventsClient,
    private val eventBackfillClientFactory: EventBackfillClientFactory,
    @ForE2EEventServicePublisher private val executorService: ExecutorService,
    private val actionScoper: ActionScoper,
    private val actionScopedE2EEventConsumptionFutureCollectorProvider:
    ActionScopedOptional<E2EEventConsumptionFutureCollector>,
    private val outOfScopeE2EEventConsumptionFutureCollectorProvider: Provider<E2EEventConsumptionFutureCollector>,
    private val configVars: ConfigVars,
    private val serviceName: ServiceName,
) : E2EEventServiceEventPublisher {
    private val serviceUrls by lazy {
        // Exclude yourself from list of service urls
        configVars.getServiceUrls()
            .filter { serviceName.serviceName !in it.host }
    }

    private val publishTimeout = Duration.ofMillis(configVars.getLong(E2E_EVENT_BUS_PUBLISH_TIMEOUT_MILLIS))

    private val retriableGrpcStatuses = setOf(GrpcStatus.DEADLINE_EXCEEDED, GrpcStatus.RESOURCE_EXHAUSTED)

    private val grpcRetryConfig = RetryConfig.custom<Any>()
        .maxAttempts(2)
        .intervalFunction(IntervalFunction.ofExponentialRandomBackoff(100))
        .failAfterMaxAttempts(true)
        .retryOnException { th ->
            when (th) {
                is GrpcException -> th.grpcStatus in retriableGrpcStatuses
                is IOException -> true
                else -> false
            }
        }
        .build()

    // lazy is required to ensure that clients are setup correctly.
    private val clientsByServiceUrl by lazy {
        serviceUrls.associateWith { serviceUrl ->
            eventBackfillClientFactory.createByUrl(serviceUrl.toString())
        }
    }

    override fun publishEvents(streamName: StreamName, eventWrappers: List<EventWrapper<*>>) {
        if (eventWrappers.isEmpty()) return

        logger.info(
            "Publishing events for [$streamName]",
            mapOf(
                "faire.events.stream_name" to streamName,
                "faire.events.count" to eventWrappers.size,
                "faire.events.wrappers" to eventWrappers,
            ),
        )

        E2EEventPublishingBatchSizeMetric.record(
            value = eventWrappers.size.toLong(),
            E2EEventPublishingBatchSizeMetric.Labels.STREAM_NAME.withValue(streamName.streamName),
        )

        val eventJsons = eventWrappers.map { gson.toJson(it) }
        val request = PostEventsRequest(
            streamName.streamName,
            eventJsons,
        )

        // Call services in parallel to improve event consumption latency.
        val futures = serviceUrls.map { serviceUrl ->
            CompletableFuture.supplyAsync<Unit>(
                {
                    val client = clientsByServiceUrl.getValue(serviceUrl)

                    E2EEventPublishingDelayMetric.trackExecutionTime(
                        serviceUrl = serviceUrl,
                        streamName = streamName,
                    ) {
                        resilience.retry(grpcRetryConfig).execute("PostEvents $serviceUrl") {
                            client.PostEvents().safeExecute(
                                request = request,
                                timeout = null,
                                defaultResponse = { _, th ->
                                    E2EEventPublishingPublishedCountMetric.record(serviceUrl, streamName, success = false)

                                    throw th
                                },
                            )

                            E2EEventPublishingPublishedCountMetric.record(serviceUrl, streamName, success = true)
                        }
                    }
                },
                executorService,
            ).exceptionally { th ->
                logger.warn(
                    throwable = th,
                    message = "Failed to dispatch [$streamName] event to [$serviceUrl]",
                    metadata = mapOf("faire.stream.name" to streamName, "faire.serviceUrl" to serviceUrl),
                )
            }
        } + CompletableFuture.supplyAsync(
            {
                E2EEventPublishingDelayMetric.trackBackendExecutionTime(streamName) {
                    // Backend monolith requires a different interface.
                    try {
                        internalE2EEventsClient.postEvents(request)

                        E2EEventPublishingPublishedCountMetric.recordBackend(streamName, success = true)
                    } catch (th: Throwable) {
                        E2EEventPublishingPublishedCountMetric.recordBackend(streamName, success = false)

                        throw th
                    }
                }
            },
            executorService,
        ).exceptionally { th ->
            logger.warn(
                throwable = th,
                message = "Failed to dispatch [$streamName] event to [backend]",
                metadata = mapOf("faire.stream.name" to streamName, "faire.serviceUrl" to "backend"),
            )
        }

        if (configVars.getBoolean(E2E_ENABLE_ASYNC_EVENT_WAITING) && actionScoper.inScope()) {
            val collector = actionScopedE2EEventConsumptionFutureCollectorProvider.getOrThrow()
            collector.addEventPublishFutures(streamName, futures)
        } else {
            // If we are not in an action scope, we immediately join the events to ensure consistency.
            val immediateCollector = outOfScopeE2EEventConsumptionFutureCollectorProvider.get()
            immediateCollector.addEventPublishFutures(streamName, futures)
            immediateCollector.joinAll(publishTimeout)
        }
    }
}

internal fun ConfigVars.getServiceUrls(): List<HttpUrl> {
    return getString(E2EEventBusConfigKey.E2E_EVENT_BUS_SERVICE_URLS)
        .split(",")
        .filter { it.isNotBlank() }
        .map { it.toHttpUrl() }
}

private fun E2EEventPublishingPublishedCountMetric.record(
    serviceUrl: HttpUrl,
    streamName: StreamName,
    success: Boolean,
): Unit = record(
    value = 1,
    E2EEventPublishingPublishedCountMetric.Labels.SERVICE_URL withValue serviceUrl.toString(),
    E2EEventPublishingPublishedCountMetric.Labels.STREAM_NAME withValue streamName.streamName,
    E2EEventPublishingPublishedCountMetric.Labels.SUCCESS withValue success,
)

private fun E2EEventPublishingPublishedCountMetric.recordBackend(
    streamName: StreamName,
    success: Boolean,
): Unit = record(BACKEND_SERVICE_URL.toHttpUrl(), streamName, success)

private fun E2EEventPublishingDelayMetric.trackExecutionTime(
    serviceUrl: HttpUrl,
    streamName: StreamName,
    block: () -> Unit,
): Unit = trackExecutionTime(
    labels = listOf(
        E2EEventPublishingDelayMetric.Labels.SERVICE_URL withValue serviceUrl.toString(),
        E2EEventPublishingDelayMetric.Labels.STREAM_NAME withValue streamName.streamName,
    ),
    block = block,
)

private fun E2EEventPublishingDelayMetric.trackBackendExecutionTime(
    streamName: StreamName,
    block: () -> Unit,
): Unit = trackExecutionTime(
    serviceUrl = BACKEND_SERVICE_URL.toHttpUrl(),
    streamName = streamName,
    block = block,
)
