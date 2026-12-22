package com.faire.layout.category_page.grid

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.category_page.grid.qualifiers.CategoryPageGridPageSize
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class CategoryPageGridPageSizeProducer @Inject constructor() : Producer {
    @Produces
    @CategoryPageGridPageSize
    fun produces(context: LayoutCompilerContext): Long {
        return requireNotNull(context.pageSize) { "Category grid compiles require a page size" }.toLong()
    }
}
