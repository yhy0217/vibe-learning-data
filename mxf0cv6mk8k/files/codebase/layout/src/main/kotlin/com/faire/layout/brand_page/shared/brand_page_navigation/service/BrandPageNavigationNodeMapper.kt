package com.faire.layout.brand_page.shared.brand_page_navigation.service

import com.faire.layout.services.BrandPageNavigationNode
import com.faire.layout.services.BrandPageNavigationNode.NodeType.PRODUCT_RESULTS
import com.faire.layout.services.BrandPageNavigationNode.NodeType.SDUI
import com.faire.proto.data.BrandPageCategoryNavigationNode

/**
 * Maps the search service's brand-page nav nodes (from the GetBrandPageCategoryNavigationData RPC)
 * into the layout-facing [BrandPageNavigationNode] contract.
 *
 * Each node includes its full child subtree inline, on both desktop and mobile.
 *
 * [renderAsShortcut] is set on the mapped (top-level) node; descendants are always false. Callers pass true for
 * shortcut-eligible top-level nodes (ATS C2 and Preorder seasons).
 */
internal object BrandPageNavigationNodeMapper {
    fun toNode(
        source: BrandPageCategoryNavigationNode,
        renderAsShortcut: Boolean,
        useSduiNodeType: Boolean,
    ): BrandPageNavigationNode {
        return BrandPageNavigationNode(
            key = source.filterKey,
            displayName = source.displayName,
            nodeType = if (useSduiNodeType) SDUI else PRODUCT_RESULTS,
            isFilterable = true,
            resultCountText = source.productCount?.toString(),
            renderAsShortcut = renderAsShortcut,
            children = source.children.map { toNode(it, renderAsShortcut = false, useSduiNodeType = useSduiNodeType) },
        )
    }
}
