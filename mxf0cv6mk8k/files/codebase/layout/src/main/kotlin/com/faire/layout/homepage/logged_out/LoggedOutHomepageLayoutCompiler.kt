package com.faire.layout.homepage.logged_out

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.ResponsiveValue
import com.faire.layout_compiler.LayoutCompiler
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.page_template.PageTemplate
import com.faire.layout_compiler.page_template.pageTemplate
import com.faire.proto.data.DisplayPageType
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LoggedOutHomepageLayoutRequest
import com.faire.proto.data.SectionStyle
import com.faire.proto.data.Spacing
import com.faire.scope.LegacyRenderingConfig
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.SEO)
class LoggedOutHomepageLayoutCompiler @Inject internal constructor() : LayoutCompiler<LoggedOutHomepageLayoutRequest>(
    displayPage = LayoutElement.DisplayPage.LOGGED_OUT_HOMEPAGE,
    displayPageType = DisplayPageType.HOMEPAGE,
    regenerateSyncIfEmpty = false,
    badgeRenderingConfig = { _ ->
        LegacyRenderingConfig.DISCOVER
    },
) {
    override fun getPageTemplate(context: LayoutCompilerContext): PageTemplate {
        return pageTemplate(LoggedOutHomepageRecommenderSource) { recs, _ ->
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
