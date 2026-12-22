@file:TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)

package com.faire.layout.stores_like_yours

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.OnClickEventNames
import com.faire.layout_compiler.ComponentProducerRecommender
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.TileBatch
import com.faire.producers.api.Produces
import com.faire.proto.data.Component
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class StoresLikeYoursHubTopStockedCategoriesProducerRecommender @Inject constructor(
    private val storesLikeYoursModuleData: StoresLikeYoursModuleData,
    private val topStockedCategoriesFetcher: DynamoTopStockedCategoriesFetcher,
    private val categoryResolver: StoresLikeYoursCategoryResolver,
    private val categoryGridBuilder: StoresLikeYoursHubCategoryGridBuilder,
) : ComponentProducerRecommender<StoresLikeYoursHubCategoriesData>() {
    @Produces
    fun produces(context: LayoutCompilerContext): RecommenderData? {
        return produced(context) {
            val sessionData = storesLikeYoursModuleData.treatedRetailer(context) ?: return@produced null

            val candidates = topStockedCategoriesFetcher.topStockedCategories(sessionData.retailerToken)
                as? StoresLikeYoursModuleResult.Available
                ?: return@produced null
            val categories = candidates.data.asSequence()
                .mapNotNull { categoryResolver.resolve(context.navigationTree, it) }
                .take(StoresLikeYoursHubCategoryGridBuilder.MAX_CATEGORIES)
                .toList()
            if (categories.isEmpty()) return@produced null
            StoresLikeYoursHubCategoriesData(categories = categories)
        }
    }

    override fun convert(
        context: LayoutCompilerContext,
        data: StoresLikeYoursHubCategoriesData,
        batch: TileBatch,
    ): List<Component> {
        return categoryGridBuilder.build(context, data.categories)
    }
}

internal data class StoresLikeYoursHubCategoriesData(
    override val recommenderClassName: String? = null,
    val categories: List<StoresLikeYoursCategory>,
) : RecommenderData {
    override val identifier: String? = null
    override val onClickEventName: String? = OnClickEventNames.STORES_LIKE_YOURS_HUB_TOP_STOCKED_CATEGORIES
    override val type: ComponentType? = null
}
