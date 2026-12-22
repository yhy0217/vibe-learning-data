package com.faire.layout.thematic_idea_page

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.ResponsiveValue
import com.faire.layout.recommendations.sdui.RelatedThematicIdeasSduiProducerRecommender
import com.faire.layout.recommendations.sdui.ThematicIdeaProductGridHeaderSduiProducerRecommender
import com.faire.layout.recommendations.sdui.ThematicIdeaProductGridSduiProducerRecommender
import com.faire.layout_compiler.LayoutCompiler
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.page_template.PageTemplate
import com.faire.layout_compiler.page_template.RecommenderSource
import com.faire.layout_compiler.page_template.pageTemplate
import com.faire.proto.data.DisplayPageType
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.Spacing
import com.faire.proto.data.ThematicIdeaPageLayoutRequest
import com.faire.scope.LegacyRenderingConfig
import jakarta.inject.Inject
import jakarta.inject.Singleton

class ThematicIdeaPageRecommenderSource(ideaToken: String?) : RecommenderSource() {
    val all = source {
        recommender<ThematicIdeaProductGridHeaderSduiProducerRecommender>()
        recommender<ThematicIdeaProductGridSduiProducerRecommender>()
        recommender<RelatedThematicIdeasSduiProducerRecommender>()
    }
}

/**
 * Layout compiler for the thematic idea detail page.
 */
@Singleton
@TagProductArea(ProductArea.RECOMMENDATIONS_INFRASTRUCTURE)
class ThematicIdeaPageLayoutCompiler @Inject internal constructor() : LayoutCompiler<ThematicIdeaPageLayoutRequest>(
    displayPage = LayoutElement.DisplayPage.THEMATIC_IDEA_PAGE,
    displayPageType = DisplayPageType.THEMATIC_IDEA_DETAILS_PAGE,
    badgeRenderingConfig = { LegacyRenderingConfig.DISCOVER },
    viewInstanceIdentifier = { it?.ideaToken },
) {
    override fun getPageTemplate(context: LayoutCompilerContext): PageTemplate {
        val request = context.request as? ThematicIdeaPageLayoutRequest
        val source = ThematicIdeaPageRecommenderSource(request?.ideaToken)

        return pageTemplate(source) { recs, _ ->
            stackSection(
                isRequiredForInteractivity = false,
                style = null,
                rowSpacing = ResponsiveValue.uniform(Spacing.SPACING_NONE),
            ) {
                componentGroup(recs.all)
            }
        }
    }
}
