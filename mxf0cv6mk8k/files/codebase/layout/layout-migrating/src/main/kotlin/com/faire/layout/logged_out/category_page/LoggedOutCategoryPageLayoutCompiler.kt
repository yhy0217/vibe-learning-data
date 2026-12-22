package com.faire.layout.logged_out.category_page

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.ResponsiveValue
import com.faire.layout_compiler.LayoutCompiler
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.page_template.PageTemplate
import com.faire.layout_compiler.page_template.pageTemplate
import com.faire.proto.data.CategoryPageLayoutRequest
import com.faire.proto.data.DisplayPageType
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.SectionStyle
import com.faire.proto.data.Spacing
import com.faire.scope.LegacyRenderingConfig
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.LOGGED_OUT_RETAILERS)
class LoggedOutCategoryPageLayoutCompiler @Inject internal constructor() : LayoutCompiler<CategoryPageLayoutRequest>(
    displayPage = LayoutElement.DisplayPage.LOGGED_OUT_CATEGORY_PAGE,
    displayPageType = DisplayPageType.CATEGORY_PAGE,
    regenerateSyncIfEmpty = false,
    badgeRenderingConfig = { _ ->
        LegacyRenderingConfig.DISCOVER
    },
) {
    override fun getPageTemplate(context: LayoutCompilerContext): PageTemplate {
        return pageTemplate(LoggedOutCategoryPageRecommenderSource) { recs, _ ->
            stackSection(
                isRequiredForInteractivity = true,
                style = SectionStyle(),
                rowSpacing = ResponsiveValue.uniform(Spacing.R),
            ) {
                componentGroup(recs.all)
            }
        }
    }
}
