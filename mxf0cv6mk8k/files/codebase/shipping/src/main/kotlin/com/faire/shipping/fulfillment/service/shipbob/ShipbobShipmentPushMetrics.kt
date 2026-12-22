package com.faire.shipping.fulfillment.service.shipbob

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.LongGaugeMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit
import com.faire.shipping.fulfillment.persistence.entities.FulfillmentShipmentPushExclusionReason

internal object ShipbobShipmentPushMetrics {

    enum class PushOutcome {
        PAUSED,
        NO_FULFILLMENT_ORDER,
        NOTHING_TO_PUSH,
        WAITING_FOR_BILLING,
        WAITING_FOR_SHIPBOB,
        SAVED_NEW_BOXES,
        CREATED,
        EXCLUDED,
        UNREADABLE_VENDOR_ORDER,
    }

    enum class WebhookBoxResult(val alerts: Boolean) {
        SAVED(alerts = false),
        ALREADY_KNOWN(alerts = false),
        DROPPED_CANCELLED(alerts = false),
        DROPPED_EXCEPTION(alerts = false),
        DROPPED_NULL_ID(alerts = true),
    }

    object WebhookBox : LongCounterMetric<WebhookBox>(
        MetricDefinition(
            name = "faire.shipping.shipbob.shipment_push.webhook_box",
            description = "What the ShipBob shipped webhook did with each box it received.",
            unit = MetricUnit.EVENT,
            productArea = ProductArea.FULFILLED_BY_FAIRE,
            labels = listOf(Labels.RESULT, Labels.ALERTS),
        ),
    ) {
        object Labels : MetricLabels<WebhookBox>() {
            val RESULT = enumLabel<WebhookBoxResult>("result", "What the webhook did with the box")
            val ALERTS = booleanLabel("alerts", "Whether the result should page")
        }
    }

    object PushRun : LongCounterMetric<PushRun>(
        MetricDefinition(
            name = "faire.shipping.shipbob.shipment_push.run",
            description = "Outcome of each ShipBob push job run, one count per fulfillment request.",
            unit = MetricUnit.EVENT,
            productArea = ProductArea.FULFILLED_BY_FAIRE,
            labels = listOf(Labels.OUTCOME),
        ),
    ) {
        object Labels : MetricLabels<PushRun>() {
            val OUTCOME = enumLabel<PushOutcome>("outcome", "What the push job did for the fulfillment request")
        }
    }

    object BoxExcluded : LongCounterMetric<BoxExcluded>(
        MetricDefinition(
            name = "faire.shipping.shipbob.shipment_push.box_excluded",
            description = "ShipBob boxes the push job excluded from retries, one count per box.",
            unit = MetricUnit.EVENT,
            productArea = ProductArea.FULFILLED_BY_FAIRE,
            labels = listOf(Labels.REASON, Labels.ALERTS),
        ),
    ) {
        object Labels : MetricLabels<BoxExcluded>() {
            val REASON = enumLabel<FulfillmentShipmentPushExclusionReason>("reason", "Why the box was excluded")
            val ALERTS = booleanLabel("alerts", "Whether the exclusion reason should page")
        }
    }

    object OldestPushableBoxAge : LongGaugeMetric<OldestPushableBoxAge>(
        MetricDefinition(
            name = "faire.shipping.shipbob.shipment_push.oldest_pushable_box_age",
            description = "Seconds since the oldest pushable ShipBob box still waiting to be created was saved, " +
                "or 0 when none is waiting. Recorded by the push sweeper.",
            unit = MetricUnit.SECOND,
            productArea = ProductArea.FULFILLED_BY_FAIRE,
            labels = listOf(),
        ),
    )

    enum class BacklogKind {
        PUSHABLE,
        PENDING_DELIVERY,
    }

    object BacklogBoxes : LongGaugeMetric<BacklogBoxes>(
        MetricDefinition(
            name = "faire.shipping.shipbob.shipment_push.backlog_boxes",
            description = "ShipBob boxes the push sweeper found waiting on its last run: saved boxes still to be " +
                "created, and linked boxes with a delivery still to forward.",
            unit = MetricUnit.ITEM,
            productArea = ProductArea.FULFILLED_BY_FAIRE,
            labels = listOf(Labels.KIND),
        ),
    ) {
        object Labels : MetricLabels<BacklogBoxes>() {
            val KIND = enumLabel<BacklogKind>("kind", "Whether the box waits to be created or to forward its delivery")
        }
    }

    fun recordRun(outcome: PushOutcome) {
        PushRun.increment(PushRun.Labels.OUTCOME withValue outcome)
    }

    fun recordExcluded(reason: FulfillmentShipmentPushExclusionReason, count: Int) {
        BoxExcluded.record(
            count,
            BoxExcluded.Labels.REASON withValue reason,
            BoxExcluded.Labels.ALERTS withValue reason.alerts,
        )
    }

    fun recordWebhookBoxes(result: WebhookBoxResult, count: Int) {
        if (count == 0) {
            return
        }
        WebhookBox.record(
            count,
            WebhookBox.Labels.RESULT withValue result,
            WebhookBox.Labels.ALERTS withValue result.alerts,
        )
    }

    fun recordOldestPushableBoxAge(seconds: Long) {
        OldestPushableBoxAge.record(seconds)
    }

    fun recordBacklogBoxes(kind: BacklogKind, count: Int) {
        BacklogBoxes.record(count, BacklogBoxes.Labels.KIND withValue kind)
    }
}
