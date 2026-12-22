package com.faire.core.event

import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.invariant.Invariant
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.EVENTS)

/**
 * Assigns [GerCerVersionedEntityEvent.performCerReplication] from the value the publisher recorded on
 * [EntityDescriptor], for both the job handler and the direct post-commit publishing path.
 *
 * Only a [CerGerPublishableEntity] can be asked to carry the flag, so an event that cannot hold it means the entity's
 * contract and its event type disagree: record an invariant violation and publish the event without the flag.
 */
@Singleton
class CerGerReplicationFlagAssigner @Inject internal constructor(
    invariantFactory: Invariant.Factory,
) {
    private val invariant = invariantFactory.create(logger)

    fun assign(event: Event, performCerReplication: Boolean?, entityClassName: String?) {
        if (performCerReplication == null) {
            return
        }
        if (event !is GerCerVersionedEntityEvent) {
            invariant.recordInvariantViolationWithKey(
                key = FLAG_UNSUPPORTED_EVENT_KEY,
                message = "performCerReplication was requested for $entityClassName but its event " +
                    "${event::class.qualifiedName} is not a GerCerVersionedEntityEvent",
            )
            return
        }
        event.performCerReplication = performCerReplication
    }

    internal companion object {
        internal const val FLAG_UNSUPPORTED_EVENT_KEY =
            "cer_ger_replication_flag.unsupported_event"
    }
}
