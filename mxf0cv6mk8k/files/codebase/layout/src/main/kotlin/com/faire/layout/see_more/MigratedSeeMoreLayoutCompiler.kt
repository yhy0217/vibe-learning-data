package com.faire.layout.see_more

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.ResponsiveValue
import com.faire.layout.see_more.recommenders.SeeMorePopularWithStoresLikeYoursSduiProducerRecommender
import com.faire.layout.see_more.recommenders.SeeMoreRecentlyViewedSduiProducerRecommender
import com.faire.layout.see_more.recommenders.SeeMoreStoresLikeYoursMatchesYourStyleSduiProducerRecommender
import com.faire.layout.see_more.recommenders.SeeMoreStoresLikeYoursPopularNearYouSduiProducerRecommender
import com.faire.layout.see_more.recommenders.SeeMoreStoresLikeYoursTopReorderedSduiProducerRecommender
import com.faire.layout_compiler.ComponentSpacingFiller
import com.faire.layout_compiler.LayoutCompiler
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.page_template.PageTemplate
import com.faire.layout_compiler.page_template.PageTemplate.Companion.NUM_COMPONENTS_REQUIRED_FOR_INTERACTIVITY
import com.faire.layout_compiler.page_template.RecommenderSource
import com.faire.layout_compiler.page_template.pageTemplate
import com.faire.proto.data.Component
import com.faire.proto.data.DisplayPageType
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.SeeMoreLayoutRequest
import com.faire.proto.data.SeeMoreRecommenderType
import com.faire.proto.data.SeeMoreRecommenderType.POPULAR_WITH_STORES_LIKE_YOURS
import com.faire.proto.data.SeeMoreRecommenderType.PRODUCTS_YOU_MIGHT_KNOW
import com.faire.proto.data.SeeMoreRecommenderType.RECENTLY_VIEWED
import com.faire.proto.data.SeeMoreRecommenderType.STORES_LIKE_YOURS_POPULAR_NEAR_YOU
import com.faire.proto.data.SeeMoreRecommenderType.STORES_LIKE_YOURS_TOP_REORDERED
import com.faire.proto.data.Spacing
import com.faire.scope.LegacyRenderingConfig
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val DEFAULT_SPACING = ResponsiveSpacing(mobileAndAbove = Spacing.R, tabletAndAbove = Spacing.L)

class MigratedSeeMoreRecommenderSource(seeMoreRecommenderType: SeeMoreRecommenderType?) : RecommenderSource() {
    val all = source {
        if (seeMoreRecommenderType == RECENTLY_VIEWED) {
            recommender<SeeMoreRecentlyViewedSduiProducerRecommender>()
        }
        if (seeMoreRecommenderType == POPULAR_WITH_STORES_LIKE_YOURS) {
            recommender<SeeMorePopularWithStoresLikeYoursSduiProducerRecommender>()
        }
        if (seeMoreRecommenderType == STORES_LIKE_YOURS_TOP_REORDERED) {
            recommender<SeeMoreStoresLikeYoursTopReorderedSduiProducerRecommender>()
        }
        if (seeMoreRecommenderType == STORES_LIKE_YOURS_POPULAR_NEAR_YOU) {
            recommender<SeeMoreStoresLikeYoursPopularNearYouSduiProducerRecommender>()
        }
        if (seeMoreRecommenderType == PRODUCTS_YOU_MIGHT_KNOW) {
            recommender<SeeMoreStoresLikeYoursMatchesYourStyleSduiProducerRecommender>()
        }
    }
}

/**
 * Layout compiler for the "see more" page which expands existing layout elements into a grid of products
 */
@Singleton
@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
class MigratedSeeMoreLayoutCompiler @Inject internal constructor() : LayoutCompiler<SeeMoreLayoutRequest>(
    displayPage = LayoutElement.DisplayPage.SEE_MORE_PAGE,
    displayPageType = DisplayPageType.SEE_MORE_PAGE,
    badgeRenderingConfig = { LegacyRenderingConfig.DISCOVER },
) {

    override fun setAdditionalContext(
        context: LayoutCompilerContext,
        request: SeeMoreLayoutRequest?,
    ): LayoutCompilerContext {
        return context
            .setDefaultContainerTileLimit(100)
    }

    override fun getPageTemplate(context: LayoutCompilerContext): PageTemplate {
        val request = context.request as? SeeMoreLayoutRequest
        val source = MigratedSeeMoreRecommenderSource(request?.seeMoreRecommenderType)

        return pageTemplate(source) { recs, _ ->
            stackSection(
                isRequiredForInteractivity = true,
                style = null,
                rowSpacing = ResponsiveValue.uniform(Spacing.R),
            ) {
                numComponentsRequiredForInteractivity = NUM_COMPONENTS_REQUIRED_FOR_INTERACTIVITY
                componentGroup(recs.all)
            }
        }
    }

    override val componentStyleAdjustments: (List<Component>) -> Map<Int, Component.ComponentStyle?> = { components ->
        components.indices.associateWith { i ->
            ComponentSpacingFiller.fillIfUnset(components[i], DEFAULT_SPACING)
        }
    }
}
