package com.faire.shop_integration.authentication.shopify.impersonation.audit

import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.shop_integration.authentication.shopify.impersonation.ImpersonationContext
import jakarta.inject.Inject
import jakarta.inject.Singleton
import com.faire.shop_integration.proto.ShopifyImpersonationEvent as ShopifyImpersonationEventProto

private const val RESULT_FAILURE_MESSAGE = "Failed to record a Shopify impersonation WRITE_RESULT event"

private val logger = Logger.getLogger(ProductArea.FAIRESYNC_INTEGRATION_SHOPIFY)

/**
 * Emits the `WRITE_INTENT` / `WRITE_RESULT` pair for one impersonated mutation. Both records carry the token's `jti`,
 * which is the only thing that relates them: Firehose preserves neither ordering nor file affinity, so the query side
 * pairs on that key rather than on arrival order.
 */
@Singleton
@TagProductArea(ProductArea.FAIRESYNC_INTEGRATION_SHOPIFY)
internal class ShopifyImpersonationWriteAuditRecorder @Inject constructor(
    private val eventRecorder: ShopifyImpersonationEventRecorder,
    private val clock: Clock,
) {
    fun requireIntentRecorded(context: ImpersonationContext, actionName: String) {
        eventRecorder.recordOrDeny(
            event(
                context = context,
                actionName = actionName,
                eventType = ShopifyImpersonationEventProto.EventType.WRITE_INTENT,
                outcome = null,
            ),
        )
    }

    /** Best effort by design: the mutation has already run, so a failed result emit must not fail the request. */
    fun recordResult(context: ImpersonationContext, actionName: String, outcome: Outcome) {
        runCatching {
            eventRecorder.record(
                event(
                    context = context,
                    actionName = actionName,
                    eventType = ShopifyImpersonationEventProto.EventType.WRITE_RESULT,
                    outcome = outcome.name,
                ),
            )
        }.onFailure {
            logger.error(
                throwable = it,
                message = RESULT_FAILURE_MESSAGE,
                metadata = CustomLogDetails.metadata("sid" to context.sid, "jti" to context.jti),
            )
        }
    }

    private fun event(
        context: ImpersonationContext,
        actionName: String,
        eventType: ShopifyImpersonationEventProto.EventType,
        outcome: String?,
    ): ShopifyImpersonationEvent {
        return ShopifyImpersonationEvent(
            sid = context.sid,
            eventType = eventType,
            writeMode = context.writeMode,
            actorToken = context.actor.id,
            brandToken = context.brandToken.id,
            posLinkId = context.posLinkId,
            jti = context.jti,
            detail = actionName,
            outcome = outcome,
            occurredAt = clock.currentInstant(),
        )
    }

    enum class Outcome {
        SUCCEEDED,
        FAILED,
    }
}
