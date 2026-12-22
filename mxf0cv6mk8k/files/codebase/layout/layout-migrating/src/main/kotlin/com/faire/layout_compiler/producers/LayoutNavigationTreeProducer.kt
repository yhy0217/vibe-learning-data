package com.faire.layout_compiler.producers

import com.faire.category.CategoryTree
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.LayoutElement
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class LayoutNavigationTreeProducer @Inject constructor() : Producer {
    @Produces
    fun produces(
        context: LayoutCompilerContext,
    ): NavigationTree {
        return if (context.displayPage == LayoutElement.DisplayPage.BRAND_PAGE) {
            // We don't need the category tree on this page so we can avoid loading it
            NavigationTree(tree = null)
        } else {
            NavigationTree(tree = context.navigationTree)
        }
    }

    data class NavigationTree(
        val tree: CategoryTree?,
    )
}
