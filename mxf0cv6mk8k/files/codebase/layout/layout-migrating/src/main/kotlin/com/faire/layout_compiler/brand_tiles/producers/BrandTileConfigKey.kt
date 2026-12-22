package com.faire.layout_compiler.brand_tiles.producers

import com.faire.core.env.ConfigKey
import com.faire.core.env.ConfigKeyData

enum class BrandTileConfigKey(
    private val defaultValue: String?,
    testValue: String? = defaultValue,
) : ConfigKey by ConfigKeyData(defaultValue, testValue) {
    FILTERED_OUT_BRAND_PERCENTAGE_THRESHOLD_DEFAULT("60.0", "100.0"),
    FILTERED_OUT_BRAND_PERCENTAGE_THRESHOLD_SEARCH_SURFACES("1.0", "100.0"),
}
