package com.faire.catalogs.products.inventory_signals.service

private const val SAMPLE_BUCKETS = 10_000

/**
 * Deterministic hash sample on the option token id. [String.hashCode] is specified by Java, so the
 * cohort is identical across JVMs, restarts, and deploys. [Int.mod] is floorMod; [Math.abs] of
 * [Int.MIN_VALUE] is still negative and would skew the cohort.
 */
internal object ForecastDosShadowSampler {
    fun isSampled(optionTokenId: String, sampleRate: Double): Boolean {
        // Saturate rather than reject: the rate is a live setting, and this gate runs on the
        // inventory-signal recompute path, where a bad override must cost shadow rows and nothing else.
        if (sampleRate <= 0.0) return false
        if (sampleRate >= 1.0) return true

        return optionTokenId.hashCode().mod(SAMPLE_BUCKETS) < (sampleRate * SAMPLE_BUCKETS).toInt()
    }
}
