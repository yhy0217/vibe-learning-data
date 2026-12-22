package com.faire.core.jobqueue.amazonsqs

import com.faire.core.jobqueue.amazonsqs.metrics.RootWorkloadMessageHandlerHitsMetric.ParentOperationType
import com.faire.core.logging.LoggingMdc
import com.faire.core.logging.RootWorkloadAttribution

private const val OPT_EVENT_PROCESS = "event.process"

internal data class MessageHandlerBackfillAttribution(
    val root: RootWorkloadAttribution,
    val parentOperationType: ParentOperationType,
)

internal object MessageHandlerBackfillAttributionResolver {
    fun resolve(
        rootOperationType: String?,
        rootOperationId: String?,
        parentOperationType: String?,
    ): MessageHandlerBackfillAttribution? {
        val root = RootWorkloadAttribution.resolve(rootOperationType, rootOperationId) ?: return null
        return MessageHandlerBackfillAttribution(
            root = root,
            parentOperationType = normalizeParentOperationType(parentOperationType),
        )
    }

    private fun normalizeParentOperationType(parentOperationType: String?): ParentOperationType =
        when (parentOperationType?.trim()) {
            LoggingMdc.OPT_BACKFILL -> ParentOperationType.BACKFILL
            OPT_EVENT_PROCESS -> ParentOperationType.EVENT_PROCESS
            AmazonSqsConsumer.OPT_MESSAGE_HANDLER -> ParentOperationType.MESSAGE_HANDLER
            LoggingMdc.OPT_HTTP -> ParentOperationType.HTTP_HANDLER
            LoggingMdc.OPT_GRPC -> ParentOperationType.GRPC_HANDLER
            else -> ParentOperationType.OTHER
        }
}
