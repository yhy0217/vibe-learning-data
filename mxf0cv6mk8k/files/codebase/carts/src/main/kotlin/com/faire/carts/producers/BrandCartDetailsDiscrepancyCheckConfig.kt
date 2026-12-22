package com.faire.carts.producers

internal sealed interface BrandCartDetailsDiscrepancyCheckConfig {
    data object Disabled : BrandCartDetailsDiscrepancyCheckConfig
    data class Enabled(val source: String, val logDiscrepancies: Boolean) : BrandCartDetailsDiscrepancyCheckConfig
}
