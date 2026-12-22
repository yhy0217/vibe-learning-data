package com.faire.shipments.metrics

/**
 * Bounded parcel-count buckets for SWF metrics. Keeps Datadog cardinality low while still
 * surfacing multi-parcel latency regressions, including finer granularity around 7–15 parcels
 * where timeouts are most common.
 */
enum class ParcelCountBucket {
    ZERO,
    ONE,
    TWO_TO_SIX,
    SEVEN_TO_ELEVEN,
    TWELVE_TO_FIFTEEN,
    SIXTEEN_PLUS,
    ;

    companion object {
        fun from(parcelCount: Int): ParcelCountBucket {
            return when {
                parcelCount <= 0 -> ZERO
                parcelCount == 1 -> ONE
                parcelCount <= 6 -> TWO_TO_SIX
                parcelCount <= 11 -> SEVEN_TO_ELEVEN
                parcelCount <= 15 -> TWELVE_TO_FIFTEEN
                else -> SIXTEEN_PLUS
            }
        }
    }
}
