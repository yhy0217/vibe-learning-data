package com.faire.layout

import com.faire.core.env.ConfigKey
import com.faire.core.env.ConfigKeyData

enum class LayoutConfigKey(
    private val defaultValue: String?,
    testValue: String? = defaultValue,
) : ConfigKey by ConfigKeyData(defaultValue, testValue) {
    FILTERED_OUT_PERCENTAGE_THRESHOLD_DEFAULT("60.0", "100.0"),
    FILTERED_OUT_PERCENTAGE_THRESHOLD_SEARCH_SURFACES("1.0", "100.0"),
    LAYOUT_TILE_ENRICHMENT_THREAD_POOL_SIZE("64"),
    LAYOUT_TILE_RENDERING_THREAD_POOL_SIZE("16"),
}
