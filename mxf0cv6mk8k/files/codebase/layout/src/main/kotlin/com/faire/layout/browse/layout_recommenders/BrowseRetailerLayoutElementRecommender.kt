package com.faire.layout.browse.layout_recommenders

import com.faire.browse.algotorial.NavigationTreeNodeAlgotorialTriggerCache
import com.faire.browse.algotorial.structures.AlgotorialPage
import com.faire.browse.algotorial.structures.trigger.AlgotorialTriggerEnum
import com.faire.browse.algotorial.structures.trigger.SettingCriteria
import com.faire.browse.util.BrowseExperienceChecker
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.layout.browse.utils.BrowseConfigFetcher
import com.faire.layout.browse.utils.BrowseLayoutRefiner
import com.faire.layout_compiler.IdentifierBasedLayoutRecommender
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.getRecommenderByContext
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.proto.data.LayoutElement
import com.faire.settings.Settings
import jakarta.inject.Inject

/**
 * Browse retailer layout element recommender
 */
internal abstract class BrowseRetailerLayoutElementRecommender : IdentifierBasedLayoutRecommender() {

    @Inject
    private lateinit var browseConfigFetcher: BrowseConfigFetcher

    @Inject
    private lateinit var browseExperienceChecker: BrowseExperienceChecker

    @Inject
    private lateinit var browseLayoutRefiner: BrowseLayoutRefiner

    @Inject
    private lateinit var algotorialPages: Map<AlgotorialTriggerEnum, AlgotorialPage>

    @Inject
    private lateinit var navigationTreeNodeAlgotorialTriggerCache: NavigationTreeNodeAlgotorialTriggerCache

    @Inject
    private lateinit var settings: Settings

    final override fun recommend(context: LayoutCalculatorContext, identifier: String?): List<LayoutElement> {
        val algotorialTriggers =
            navigationTreeNodeAlgotorialTriggerCache.getAllNavigationTreeNodeAlgotorialTriggers()

        return algotorialTriggers.flatMap { (pathIdentifier, algotorialTriggerKeys) ->
            // Recommend only 1 layout element for the same path identifier, since only 1 algotorial page should be triggered
            // for the same retailer - path identifier combination
            val algotorialTriggerToUse = algotorialTriggerKeys.firstNotNullOf { algotorialTriggerKey ->
                val algotorialTriggerEnum = AlgotorialTriggerEnum.entries.single {
                    it.algotorialTriggerKey == algotorialTriggerKey
                }

                if (algotorialTriggerEnum.settingCriteriaList.all { matchesSettingCriteria(context.retailerToken, it) }) {
                    algotorialPages[algotorialTriggerEnum]
                } else {
                    null
                }
            }

            val registeredComponents = algotorialTriggerToUse.algotorialComponents

            // Skip the browse page if the recommender class is not registered for it.
            if (registeredComponents.none { it.recommenderClassName == this.getRecommenderClassName() }) {
                listOf()
            } else {
                recommendBrowseLayout(context.retailerToken.toString(), pathIdentifier)
            }
        }
    }

    final override fun updateOrRemoveElement(
        context: LayoutCompilerContext,
        layoutElement: LayoutElement,
    ): LayoutElement? {
        val pathIdentifier = context.secondaryIdentifier ?: return null
        if (!browseExperienceChecker.isEligible(context.navigationTree, pathIdentifier)) return null

        val componentConfiguration = browseConfigFetcher.getComponentConfig(
            retailerToken = context.retailerToken,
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

    abstract fun recommendBrowseLayout(retailerToken: String, browseIdentifier: String): List<LayoutElement>

    abstract fun updateOrRemoveBrowseLayout(
        context: LayoutCompilerContext,
        layoutElement: LayoutElement,
    ): LayoutElement?

    private fun matchesSettingCriteria(
        retailerToken: Token<RETAILER>?,
        settingCriteria: SettingCriteria,
    ): Boolean {
        return retailerToken?.let { settings.get(it, settingCriteria.setting) } == settingCriteria.expectedValue
    }
}
