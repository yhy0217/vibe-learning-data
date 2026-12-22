package com.faire.catalogs.bulk_products.service

import com.faire.proto.measurements.DistanceUnit

/**
 * Returns a boolean when a distance unit is considered a standard [DistanceUnit] that can
 * be used in bulk product uploads.
 *
 * If false, then the distance unit shouldn't be used on import or export of bulk products spreadsheets
 */
internal fun DistanceUnit.isStandardForBulkProductUpload(): Boolean {
    return when (this) {
        DistanceUnit.CENTIMETERS, DistanceUnit.INCHES -> true
        DistanceUnit.FEETS,
        DistanceUnit.MILLIMETERS,
        DistanceUnit.METERS,
        DistanceUnit.YEARDS,
        DistanceUnit.DISTANCE_UNIT_UNKNOWN,
        -> false
    }
}
