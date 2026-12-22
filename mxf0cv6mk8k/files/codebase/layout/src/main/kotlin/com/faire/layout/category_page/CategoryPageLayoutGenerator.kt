package com.faire.layout.category_page

/**
 * Interface for generating layout elements for the retailer homepage.
 */
internal interface CategoryPageLayoutGenerator {
    fun generateLayoutElements(
        identifier: String,
        recommenderClassesToRefresh: Set<String>? = null,
        isAsyncGeneration: Boolean = true,
    )
}
