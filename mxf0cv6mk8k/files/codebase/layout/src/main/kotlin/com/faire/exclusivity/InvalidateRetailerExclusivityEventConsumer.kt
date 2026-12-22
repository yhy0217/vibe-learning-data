package com.faire.exclusivity

import com.faire.common.mapToSet
import com.faire.core.event.BatchEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.retailers.RetailerZipCodeProtector
import jakarta.inject.Inject
import jakarta.inject.Singleton

/** Invalidates the exclusivity blocked brands cache for retailers */
@Singleton
@TagProductArea(ProductArea.EXCLUSIVITY)
class InvalidateRetailerExclusivityEventConsumer @Inject internal constructor(
    private val retailerZipCodeProtector: RetailerZipCodeProtector,
) : BatchEventConsumer<InvalidateRetailerExclusivityEvent> {
    override fun consumeBatch(events: List<InvalidateRetailerExclusivityEvent>) {
        retailerZipCodeProtector.invalidateCachesForRetailers(events.mapToSet { it.retailerToken })
    }
}
