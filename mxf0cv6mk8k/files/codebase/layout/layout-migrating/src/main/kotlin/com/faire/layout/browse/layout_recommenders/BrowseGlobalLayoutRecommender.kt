package com.faire.layout.browse.layout_recommenders

import com.faire.browse.util.BrowseExperienceChecker
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.browse.utils.BrowseConfigFetcher
import com.faire.layout.browse.utils.BrowseLayoutRefiner
import com.faire.layout_compiler.GlobalLayoutRecommender
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.getRecommenderByContext
import com.faire.proto.data.LayoutElement
import jakarta.inject.Inject

/**
 * Recommender for global layout elements on browse pages.
 */
@TagProductArea(ProductArea.BROWSE_INFRASTRUCTURE)
abstract class BrowseGlobalLayoutRecommender : GlobalLayoutRecommender() {
    @Inject
    private lateinit var browseConfigFetcher: BrowseConfigFetcher

    @Inject
    private lateinit var browseExperienceChecker: BrowseExperienceChecker

    @Inject
    private lateinit var browseLayoutRefiner: BrowseLayoutRefiner

    override fun updateOrRemoveElement(
        context: LayoutCompilerContext,
        layoutElement: LayoutElement,
    ): LayoutElement? {
        val pathIdentifier = context.secondaryIdentifier ?: return null
        if (!browseExperienceChecker.isEligible(context.navigationTree, pathIdentifier)) return null

        val componentConfiguration = browseConfigFetcher.getComponentConfig(
            retailerToken = context.retailerTokenOptional,
            browseIdentifier = pathIdentifier,
            componentIdentifier = layoutElement.getRecommenderByContext(context)!!.getRecommenderClassName(),
        ) ?: return null

        val browseElement = updateOrRemoveBrowseLayout(context, layoutElement) ?: return null

        return browseLayoutRefiner.finalizeLayoutElement(
            layoutElement = browseElement,
            pathIdentifier = pathIdentifier,
            componentConfiguration = componentConfiguration,
        )
    }

    abstract fun updateOrRemoveBrowseLayout(
        context: LayoutCompilerContext,
        layoutElement: LayoutElement,
    ): LayoutElement?
}
