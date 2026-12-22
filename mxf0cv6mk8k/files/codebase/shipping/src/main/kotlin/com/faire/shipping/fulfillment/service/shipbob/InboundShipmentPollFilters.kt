package com.faire.shipping.fulfillment.service.shipbob

import com.faire.proto.shipping.InboundShipmentStatus.Status
import com.faire.vendor.shipbob.models.ShipbobReceivingStatus

internal object InboundShipmentPollFilters {
    val NON_TERMINAL_FAIRE_STATUSES: Set<Status> = Status.entries.filterNot { it.isTerminalForPoll }.toSet()

    val NON_TERMINAL_VENDOR_STATUSES: List<String> = ShipbobReceivingStatus.entries.asSequence()
        .filterNot { it.isTerminal }
        .map { it.vendorValue }
        .toList()

    const val MAX_NON_TERMINAL_ROWS_PER_POLL_RUN: Int = 5000

    private val Status.isTerminalForPoll: Boolean
        get() = when (this) {
            Status.DRAFT,
            Status.FAILED,
            Status.COMPLETED_WITHOUT_DISCREPANCIES,
            Status.COMPLETED_WITH_DISCREPANCIES,
            Status.CANCELLED,
            -> true
            Status.STATUS_UNKNOWN,
            Status.SUBMITTED,
            Status.AWAITING,
            Status.ARRIVED,
            Status.RECEIVING,
            -> false
        }
}
