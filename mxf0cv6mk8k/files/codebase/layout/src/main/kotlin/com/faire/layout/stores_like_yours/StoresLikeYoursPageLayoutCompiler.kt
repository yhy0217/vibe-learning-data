package com.faire.layout.stores_like_yours

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.ResponsiveValue
import com.faire.layout_compiler.LayoutCompiler
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.page_template.PageTemplate
import com.faire.layout_compiler.page_template.pageTemplate
import com.faire.proto.data.DisplayPageType
import com.faire.proto.data.LayoutElement.DisplayPage
import com.faire.proto.data.Spacing
import com.faire.proto.data.StoresLikeYoursPageLayoutRequest
import com.faire.scope.LegacyRenderingConfig
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
class StoresLikeYoursPageLayoutCompiler @Inject internal constructor() :
    LayoutCompiler<StoresLikeYoursPageLayoutRequest>(
        displayPage = DisplayPage.STORES_LIKE_YOURS_PAGE,
        displayPageType = DisplayPageType.STORES_LIKE_YOURS_PAGE,
        badgeRenderingConfig = { LegacyRenderingConfig.DISCOVER },
    ) {
    override fun getPageTemplate(context: LayoutCompilerContext): PageTemplate {
        return pageTemplate(StoresLikeYoursPageRecommenderSource) { recs, _ ->
            stackSection(
                isRequiredForInteractivity = false,
                style = null,
                rowSpacing = ResponsiveValue.uniform(Spacing.L),
            ) {
                componentGroup(recs.modules)
            }
        }
    }
}
