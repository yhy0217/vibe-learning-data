package com.faire.carts.issues

import com.faire.carts.CartSetting.MAX_CART_ITEM_ISSUE_EVENT_RETRIES
import com.faire.carts.metrics.CartItemIssueDbCostMetric
import com.faire.carts.metrics.CartItemIssueDbCostStage
import com.faire.carts.metrics.CartItemIssueMetricAttribution
import com.faire.carts.metrics.CartItemIssuePipelineMetric
import com.faire.carts.metrics.CartItemIssuePipelineStage
import com.faire.carts.replication.EnsureProductReplicationToCartsService
import com.faire.common.Token
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.mapNotNullToSet
import com.faire.common.nullIfEmpty
import com.faire.core.common.isTransient
import com.faire.core.env.ConfigKey
import com.faire.core.event.BatchEventConsumer
import com.faire.core.event.EventPublisher
import com.faire.core.inject.ActionScoper
import com.faire.core.logging.Logger
import com.faire.core.logging.LoggingContext
import com.faire.core.logging.LoggingMdc
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.seedMap
import com.faire.core.time.Clock
import com.faire.metrics.MetricsClient
import com.faire.metrics.SafeMetricLabel
import com.faire.persistence.Transactor
import com.faire.persistence.utils.isThrowableCauseDbContention
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Qualifier
import jakarta.inject.Singleton
import org.hibernate.ObjectNotFoundException
import org.joda.time.Hours
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService

@Qualifier
@Retention(AnnotationRetention.RUNTIME)
internal annotation class ForCartItemIssuesEventConsumer

private val logger = Logger.getLogger(ProductArea.CART)

@TagProductArea(ProductArea.CART)
@Singleton
internal class RecalculateCartItemIssuesEventBatchConsumer @Inject constructor(
    private val cartItemIssuesService: CartItemIssuesService,
    @ForCartItemIssuesEventConsumer private val executorService: ExecutorService,
    private val transactor: Transactor,
    private val settings: Settings,
    private val eventPublisher: EventPublisher,
    private val metricsClient: MetricsClient,
    private val clock: Clock,
    private val actionScoper: ActionScoper,
    private val ensureProductReplicationToCartsService: EnsureProductReplicationToCartsService,
    private val dbTiming: CartItemIssueDbTiming,
) : BatchEventConsumer<RecalculateCartItemIssuesEvent> {
    override fun consumeBatch(events: List<RecalculateCartItemIssuesEvent>) {
        // check if close to max batch size - indicates slowly processed events

        val uniqueEvents = events.distinctBy { it.cartItemToken }
        val duplicateCount = events.size - uniqueEvents.size
        val batchedEvents = uniqueEvents.groupBy { it.cartToken.id + (it.additionalBatchKey) }
        val originsByItem = events.groupBy { it.cartItemToken }.mapValues { (_, itemEvents) ->
            CartItemIssueAttribution.combine(itemEvents.flatMap { it.origins() })
        }

        metricsClient.increaseCounter(
            identifier = DUPLICATES_IGNORED,
            value = duplicateCount,
        )

        logger.info("Filtered out $duplicateCount duplicate cartItem events.")
        logger.info("Refreshing issues for ${uniqueEvents.size} cartItems in ${batchedEvents.size} batches")

        // Potential improvement: Preload all related info, convert to ItemForValidation?
        // stretch goal: consider including all options for related openSizing and prepack items

        // save the current logging context to pass to each child thread
        val mdcContext = LoggingMdc.saveLoggingContext()

        // begin a thread per cart batch
        val eventBatchFutures = batchedEvents.values.associateBy { cartItemEvents ->
            executorService.submit(recalculateIssuesForCart(cartItemEvents, originsByItem, mdcContext))
        }

        val failedEvents = mutableListOf<RecalculateCartItemIssuesEvent>()
        val transientFailedEvents = mutableListOf<RecalculateCartItemIssuesEvent>()
        for ((future, recalculateIssuesEvents) in eventBatchFutures) {
            try {
                future.get()
            } catch (ee: ExecutionException) {
                val cartToken = recalculateIssuesEvents.first().cartToken
                val exceptionIsDbContention = ee.cause?.let { isThrowableCauseDbContention(it) } == true
                val exceptionIsTransient = ee.cause?.let { isTransient(it) } == true
                logger.warn(
                    throwable = ee.cause ?: ee,
                    message = "Creating cartItemIssues failed (transient=$exceptionIsTransient)" +
                        "(causeIsDbContention=$exceptionIsDbContention)" +
                        " for batch $cartToken, with events: $recalculateIssuesEvents.)",
                )

                // if failure was due to contention on a large batch, split into 2 batches and treat as transient
                // hopefully the shorter transaction time will reduce chances of contention
                if (exceptionIsDbContention && recalculateIssuesEvents.size > MIN_SPLITTABLE_BATCH_SIZE) {
                    val midpoint = recalculateIssuesEvents.size / 2
                    val splitBatch1 = recalculateIssuesEvents.slice(0 until midpoint)
                    val splitBatch2 = recalculateIssuesEvents.slice(midpoint until recalculateIssuesEvents.size)

                    val baseKey = recalculateIssuesEvents.first().hashCode().toString()
                    transientFailedEvents.addAll(
                        splitBatch1.map {
                            it.copy(additionalBatchKey = (it.additionalBatchKey.nullIfEmpty() ?: baseKey) + "1")
                        },
                    )
                    transientFailedEvents.addAll(
                        splitBatch2.map {
                            it.copy(additionalBatchKey = (it.additionalBatchKey.nullIfEmpty() ?: baseKey) + "2")
                        },
                    )
                } else if (exceptionIsTransient) {
                    transientFailedEvents.addAll(recalculateIssuesEvents)
                } else {
                    failedEvents.addAll(recalculateIssuesEvents)
                }
            }
        }

        val (maxRetriedEvents, failedEventsToRequeue) = failedEvents.partition {
            it.retryCount >= settings.get(MAX_CART_ITEM_ISSUE_EVENT_RETRIES)
        }

        val requeableEvents = (transientFailedEvents + failedEventsToRequeue.map { it.copy(retryCount = it.retryCount + 1) })
            .map { it.copy(attribution = originsByItem.getValue(it.cartItemToken)) }
        val currentTime = clock.currentDateTime()
        val (eventsToRequeue, timedOutEvents) = requeableEvents.partition { event ->
            if (event.originalCreationTime == null) {
                true
            } else {
                Hours.hoursBetween(event.originalCreationTime, currentTime).hours < EVENT_EXPIRY_DURATION_HOURS
            }
        }

        if (eventsToRequeue.isNotEmpty()) {
            logger.warn("Requeuing events: $eventsToRequeue")
            metricsClient.increaseCounter(
                identifier = EVENTS_RETRIED,
                value = eventsToRequeue.count(),
            )
            eventPublisher.publishBatch(
                events = eventsToRequeue,
                publishedAt = clock.currentDateTime(),
            )
        }
        if (maxRetriedEvents.isNotEmpty()) {
            logger.error("Max retries reached for events: $maxRetriedEvents")
            metricsClient.increaseCounter(
                identifier = EVENTS_FAILED,
                value = maxRetriedEvents.count(),
                labels = listOf(MAX_RETRIES_ERROR_LABEL),
            )
        }
        if (timedOutEvents.isNotEmpty()) {
            logger.error("Timeout reached for events: $timedOutEvents")
            metricsClient.increaseCounter(
                identifier = EVENTS_FAILED,
                value = timedOutEvents.count(),
                labels = listOf(TIMEOUT_ERROR_LABEL),
            )
        }

        logger.info("RecalculateCartItemIssuesEventBatchConsumer finished")
    }

    private fun recalculateIssuesForCart(
        cartItemEvents: List<RecalculateCartItemIssuesEvent>,
        originsByItem: Map<Token<CART_ITEM>, List<CartItemIssueAttribution>>,
        mdcContext: LoggingContext,
    ): Runnable {
        // It would be nice if there was a faireExecutor that let us just pass the seedmap but there isn't one right now
        return Runnable {
            val localeKey = cartItemEvents.maxByOrNull { it.localeSourceVersion }!!.localeKey
            val seedMap = localeKey.seedMap()
            actionScoper.with(seedMap) {
                LoggingMdc.withSavedLoggingContext(mdcContext) {
                    val attribution = CartItemIssueMetricAttribution(
                        cartItemEvents.flatMap { originsByItem.getValue(it.cartItemToken) },
                    )
                    CartItemIssuePipelineMetric.record(CartItemIssuePipelineStage.RECALCULATION_BATCH, 1, attribution)
                    try {
                        refreshInPrimary(cartItemEvents, attribution)
                    } catch (e: Exception) {
                        if (e is ObjectNotFoundException || e is NoSuchElementException) {
                            // sync missing product option if any exist
                            val cartItemTokens = cartItemEvents.mapNotNullToSet { it.cartItemToken }
                            ensureProductReplicationToCartsService.checkAndForceProductsReplicationFromCartItems(cartItemTokens)
                            refreshInPrimary(cartItemEvents, attribution)
                        } else {
                            throw e
                        }
                    }
                }
            }
        }
    }

    private fun refreshInPrimary(
        cartItemEvents: List<RecalculateCartItemIssuesEvent>,
        attribution: CartItemIssueMetricAttribution,
    ) {
        val counts = dbTiming.measure(
            record = { queryNanos, transactionNanos ->
                CartItemIssueDbCostMetric.record(CartItemIssueDbCostStage.RECALCULATION_QUERY, queryNanos, attribution)
                CartItemIssueDbCostMetric.record(CartItemIssueDbCostStage.RECALCULATION_TRANSACTION, transactionNanos, attribution)
            },
            recordSubStages = { subStageNanos ->
                for ((stage, nanos) in subStageNanos) {
                    CartItemIssueDbCostMetric.record(stage, nanos, attribution)
                }
            },
        ) {
            transactor.callPrimary { session ->
                val attemptCounts = CartItemIssueRecalculationCounts()
                cartItemIssuesService.forceRefreshIssuesForCartItems(
                    session = session,
                    cartItems = cartItemEvents.map { it.toCartItemForCartItemIssuesService() },
                    counts = attemptCounts,
                )
                attemptCounts
            }
        }
        CartItemIssuePipelineMetric.record(CartItemIssuePipelineStage.PROCESSED_ITEM, cartItemEvents.size, attribution)
        counts.record(attribution)
    }

    private fun RecalculateCartItemIssuesEvent.toCartItemForCartItemIssuesService(): CartItemForCartItemIssuesService {
        return CartItemForCartItemIssuesService(
            token = cartItemToken,
            cartToken = cartToken,
            cartItemVersion = triggeringEntityVersion,
        )
    }

    companion object {
        const val MIN_SPLITTABLE_BATCH_SIZE = 100
        const val DUPLICATES_IGNORED = "faire.carts.batch_item_issues_job.duplicates_ignored"
        const val EVENTS_RETRIED = "faire.carts.batch_item_issues_job.events_retried"
        const val EVENTS_FAILED = "faire.carts.batch_item_issues_job.events_max_retries"
        private const val EVENT_EXPIRY_DURATION_HOURS = 24
        val MAX_RETRIES_ERROR_LABEL = SafeMetricLabel(
            labelName = "reason",
            labelValue = FailureReasonMetricLabelValue.MAX_RETRIES,
        )
        val TIMEOUT_ERROR_LABEL = SafeMetricLabel(
            labelName = "reason",
            labelValue = FailureReasonMetricLabelValue.TIMEOUT,
        )
        private enum class FailureReasonMetricLabelValue {
            MAX_RETRIES,
            TIMEOUT,
        }
    }
}

internal enum class CartItemIssuesEventConsumerConfigKey(private val defaultValue: String) : ConfigKey {
    CART_ITEM_ISSUE_BATCH_EVENT_CONSUMER_THREAD_POOL_SIZE("10"),
    CART_ITEM_ISSUE_BATCH_EVENT_CONSUMER_MAX_THREAD_QUEUE_SIZE("64000"),
    ;
    override fun getDefaultValue(): String? = defaultValue
}
