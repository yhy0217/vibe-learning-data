package com.faire.layout.brand_page.shared.brand_page_navigation.service

import com.faire.layout.services.BrandPageNavigationNode

/**
 * Orders the brand-page navigation Featured section. All Products and Previously Ordered always lead and About always
 * trails; Collections precedes the remaining special categories on web and follows them on the mobile apps.
 */
internal object BrandPageFeaturedNodesOrderer {
    fun order(
        specialNodes: List<BrandPageNavigationNode>,
        previouslyOrderedNode: BrandPageNavigationNode?,
        collectionsNode: BrandPageNavigationNode?,
        aboutNode: BrandPageNavigationNode?,
        isMobileApp: Boolean,
    ): List<BrandPageNavigationNode> {
        val allProductsNode = specialNodes.take(1)
        val otherSpecialNodes = specialNodes.drop(1)
        val middleNodes = if (isMobileApp) {
            otherSpecialNodes + listOfNotNull(collectionsNode)
        } else {
            listOfNotNull(collectionsNode) + otherSpecialNodes
        }
        return allProductsNode + listOfNotNull(previouslyOrderedNode) + middleNodes + listOfNotNull(aboutNode)
    }
}
