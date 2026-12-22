package com.faire.layout.discover_page

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.ResponsiveValue
import com.faire.layout_compiler.LayoutCompiler
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.page_template.PageTemplate
import com.faire.layout_compiler.page_template.pageTemplate
import com.faire.proto.data.DiscoverPageLayoutRequest
import com.faire.proto.data.DisplayPageType
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.SectionStyle
import com.faire.proto.data.Spacing
import com.faire.scope.LegacyRenderingConfig
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.SEO)
internal class DiscoverPageLayoutCompiler @Inject constructor() : LayoutCompiler<DiscoverPageLayoutRequest>(
    displayPage = LayoutElement.DisplayPage.DISCOVER_PAGE,
    displayPageType = DisplayPageType.SEO_DISCOVER_PAGE,
    viewInstanceIdentifier = { it?.query + it?.featuredProductToken },
    regenerateSyncIfEmpty = false,
    badgeRenderingConfig = { _ ->
        LegacyRenderingConfig.DISCOVER
    },
) {
    override fun getPageTemplate(context: LayoutCompilerContext): PageTemplate {
        return pageTemplate(DiscoverPageRecommenderSource) { recs, _ ->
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
