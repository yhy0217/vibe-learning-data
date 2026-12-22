package com.faire.layout

import com.faire.proto.data.Component

/**
 * True when this component is a search brand component header
 * (componentName starts with "search_brand_component_" and ends with "header").
 */
fun Component.isSearchBrandComponentHeader(): Boolean {
    val name = loggingData?.componentName ?: return false
    return name.startsWith("search_brand_component_") && name.endsWith("header")
}
