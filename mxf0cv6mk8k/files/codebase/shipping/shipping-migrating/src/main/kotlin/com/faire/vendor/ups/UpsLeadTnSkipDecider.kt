package com.faire.vendor.ups

import org.joda.time.DateTime

/**
 * Pure decision logic for whether a queued LeadTN tracking code should be uploaded to UPS.
 * Kept as an `internal object` operating over plain data ([ShipmentSnapshot]) so the rule is
 * unit-testable in isolation from Hibernate, the SFTP client, and the transactor.
 */
internal object UpsLeadTnSkipDecider {
    /**
     * Just enough of a shipment to make the skip decision: the multi-parcel flag and a
     * single recency timestamp. Callers project from `DbShippingShipmentView` (using
     * `trackingCodeUpdatedAt` if set, else `createdAt`).
     */
    data class ShipmentSnapshot(
        val trackingCodeHasAssociatedShipments: Boolean?,
        val recencyKey: DateTime,
    )

    sealed interface Decision {
        /** Upload to UPS as usual. */
        object Upload : Decision

        /** Don't upload — the most recent matching shipment is known to be single-parcel. */
        object Skip : Decision

        /**
         * No matching shipment exists for this tracking code at all. Upload anyway (the row
         * deserves its UPS lookup) but callers should treat this as a bug worth surfacing —
         * the queue row was created from a real shipment.
         */
        object NoMatchingShipment : Decision
    }

    /**
     * `findByTrackingCode` can return multiple shipments because carriers recycle tracking
     * codes within the 6-month lookup window. The shipment our queue row was created for is
     * the most recently bound one, so we look only at *that* shipment's flag. Skipping is
     * destructive (the row moves to SKIPPED), so the rule errs on the side of uploading.
     */
    fun decide(matchingShipments: Collection<ShipmentSnapshot>): Decision {
        val mostRecent = matchingShipments.maxByOrNull { it.recencyKey }
            ?: return Decision.NoMatchingShipment
        return if (mostRecent.trackingCodeHasAssociatedShipments == false) {
            Decision.Skip
        } else {
            Decision.Upload
        }
    }
}
