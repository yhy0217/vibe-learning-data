package com.faire.layout_compiler

import com.faire.api.ApiException
import com.faire.api.GatewayTimeoutException
import com.faire.api.LoadSheddingException
import com.faire.api.ServiceUnavailableException
import com.faire.api.SiteIsOverloadedException
import com.faire.api.TooManyRequestsException
import com.faire.api.common.toApiException
import com.faire.core.common.isTransient
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.withLabelsFrom
import com.google.common.base.Throwables
import com.squareup.wire.GrpcException

private const val FAILURE_LOGGER_NAME = "com.faire.layout_compiler.RecommenderFailureIsolator"

private val logger = Logger.getLogger(ProductArea.RETAILER_LAYOUT_ELEMENTS)

/**
 * The recommender lifecycle steps that [RecommenderFailureIsolator] can isolate. [CONVERT] covers
 * both the modern [ComponentRecommender.convert] and the legacy [LayoutElementRecommender.convertToComponent].
 * [PRODUCER_COLLECTOR] covers a `ComponentProducerRecommender` node failing at the `@Collector` that
 * merges the producer graph's output, outside the per-recommender isolation its own `produced { }`
 * call already provides. [RECOMMENDER_DATA_DESERIALIZE] is a read-time step rather than an execution
 * step: it isolates a single stored [RecommenderData] entry for a still-registered class failing to
 * deserialize (e.g. malformed JSON). This is distinct from [UnknownRecommenderDataClassMetric], which
 * separately and more cheaply (metric-only, no throw) counts entries whose class isn't registered at
 * all — that case is expected and common (renamed/removed recommenders), whereas a known class failing
 * to deserialize is not expected. [RECOMMENDER_DATA_DESERIALIZE] parses already-fetched, in-memory JSON
 * rather than making any further RPC/DB call, so [RecommenderFailureIsolator] never treats its failures
 * as transient infra: a malformed-JSON [java.io.IOException] here means corrupted stored data, not a
 * network blip, even though the same exception type would be transient from an RPC client. [PRODUCE] covers a
 * plain producer, which is not a recommender, reading the data its recommenders share.
 */
enum class RecommenderStep {
    GENERATE,
    UPDATE,
    FINAL_ADJUSTMENT,
    CONVERT,
    PRODUCER_COLLECTOR,
    RECOMMENDER_DATA_DESERIALIZE,
    RENDER_PRODUCT_TILES,
    PRODUCE,
}

/**
 * Runs a single recommender step in isolation so that one recommender throwing only drops that
 * recommender's own output — every other recommender participating in the same offline
 * generation run or layout compile still completes normally.
 *
 * The failure is attributed to a [ProductArea] so alerts reach the owning team: an explicit
 * `productArea` passed to [runOrNull] when given, else the [recommender]'s own product area when one is
 * available, else [ComponentRecommender.DEFAULT_PRODUCT_AREA]. An explicit `productArea` also tags the
 * failure log line, which otherwise logs under [ProductArea.RETAILER_LAYOUT_ELEMENTS].
 */
object RecommenderFailureIsolator {
    fun <T> runOrNull(
        recommenderClassName: String?,
        step: RecommenderStep,
        recommender: ComponentRecommender<*, *>? = null,
        productArea: ProductArea? = null,
        block: () -> T,
    ): T? {
        return try {
            block()
        } catch (e: Exception) {
            recordFailure(recommenderClassName, step, recommender, productArea, e)
            null
        }
    }

    private fun recordFailure(
        recommenderClassName: String?,
        step: RecommenderStep,
        recommender: ComponentRecommender<*, *>?,
        productArea: ProductArea?,
        e: Exception,
    ) {
        val resolvedProductArea = productArea
            ?: recommender?.getRecommenderProductArea()
            ?: ComponentRecommender.DEFAULT_PRODUCT_AREA
        val failureLogger = productArea?.let { Logger.getLogger(FAILURE_LOGGER_NAME, it) } ?: logger
        val name = recommenderClassName ?: "unknown recommender"

        if (step != RecommenderStep.RECOMMENDER_DATA_DESERIALIZE && isTransientInfraFailure(e)) {
            failureLogger.warn(e) {
                "$step failed for $name due to a transient infra failure, dropping it: ${e.message}"
            }
            return
        }

        failureLogger.error(e) {
            "$step failed for $name, dropping it: ${e.message}"
        }
        RecommenderFailureMetric.withLabelsFrom(resolvedProductArea).increment(
            RecommenderFailureMetric.Labels.STEP withValue step,
            RecommenderFailureMetric.Labels.RECOMMENDER_CLASS_NAME withValue (recommenderClassName ?: "unknown"),
        )
    }

    private fun isTransientInfraFailure(e: Throwable): Boolean {
        if (isTransient(e)) {
            return true
        }

        return Throwables.getCausalChain(e).any { candidate ->
            val apiException = (candidate as? GrpcException)?.toApiException() ?: candidate as? ApiException
            val statusCode = apiException?.error?.statusCode
            statusCode != null && statusCode in OVERLOAD_STATUS_CODES
        }
    }

    private val OVERLOAD_STATUS_CODES = setOf(
        LoadSheddingException.STATUS_CODE,
        ServiceUnavailableException.STATUS_CODE,
        SiteIsOverloadedException.STATUS_CODE,
        TooManyRequestsException.STATUS_CODE,
        GatewayTimeoutException.STATUS_CODE,
    )
}
