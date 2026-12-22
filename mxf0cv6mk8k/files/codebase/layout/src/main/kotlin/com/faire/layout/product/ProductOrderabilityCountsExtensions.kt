package com.faire.layout.product

import com.faire.proto.data.ProductOrderabilityCounts

internal fun ProductOrderabilityCounts?.isPreorderOnly(): Boolean {
    return this?.preorderableOptionsCount != 0L && this?.immediatelyOrderableOptionsCount == 0L
}
