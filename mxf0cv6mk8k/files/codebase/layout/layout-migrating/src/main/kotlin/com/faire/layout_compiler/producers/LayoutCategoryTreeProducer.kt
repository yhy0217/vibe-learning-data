package com.faire.layout_compiler.producers

import com.faire.category.CategoryTree
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class LayoutCategoryTreeProducer @Inject constructor() : Producer {
    @Produces
    fun produces(
        context: LayoutCompilerContext,
    ): CategoryTree {
        return context.categoryTree
    }
}
