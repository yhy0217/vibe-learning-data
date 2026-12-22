package com.faire.layout.server_driven_ui_page_composers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.events.ImpressionsRecorder

@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal object BrandCatNavImpressionPathBuilder {
    fun build(navigationPath: String): String {
        return buildString {
            append("/api/v2/search/brands/category/")
            if (navigationPath.isNotEmpty()) {
                append(navigationPath.lowercase().replace(" ", "-"))
            }
            if (length >= ImpressionsRecorder.MAX_PATH_LENGTH) {
                setLength(ImpressionsRecorder.MAX_PATH_LENGTH - 1)
            }
        }
    }
}
