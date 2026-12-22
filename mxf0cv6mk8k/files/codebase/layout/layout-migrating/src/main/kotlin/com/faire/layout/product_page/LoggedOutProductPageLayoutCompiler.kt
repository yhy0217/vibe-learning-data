package com.faire.layout.product_page

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.ResponsiveValue
import com.faire.layout_compiler.LayoutCompiler
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.page_template.PageTemplate
import com.faire.layout_compiler.page_template.pageTemplate
import com.faire.proto.data.DisplayPageType
import com.faire.proto.data.LayoutElement.DisplayPage
import com.faire.proto.data.ProductPageLayoutRequest
import com.faire.proto.data.SectionStyle
import com.faire.proto.data.Spacing
import com.faire.scope.LegacyRenderingConfig
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.PRODUCT_PAGE)
class LoggedOutProductPageLayoutCompiler @Inject internal constructor(
    private val contextResolver: ProductPageCompilerContextResolver,
) : LayoutCompiler<ProductPageLayoutRequest>(
    displayPage = DisplayPage.PRODUCT_PAGE,
    displayPageType = DisplayPageType.PRODUCT_PAGE,
    viewInstanceIdentifier = { it?.productToken },
    badgeRenderingConfig = { LegacyRenderingConfig.DISCOVER },
) {
    val layoutElementsPageTemplate: PageTemplate = pageTemplate(LoggedOutProductPageRecommenderSource) { recs, _ ->
        stackSection(
            isRequiredForInteractivity = true,
            style = SectionStyle(),
            rowSpacing = ResponsiveValue.uniform(Spacing.SPACING_NONE),
        ) {
            componentGroup(recs.explore)
        }
    }

    val legacyMiniShopPageTemplate: PageTemplate = pageTemplate(LoggedOutProductPageRecommenderSource) { recs, _ ->
        stackSection(
            isRequiredForInteractivity = true,
            style = SectionStyle(),
            rowSpacing = ResponsiveValue.uniform(Spacing.SPACING_NONE),
        ) {
            componentGroup(recs.legacyMiniShop)
        }
    }

    override fun getPageTemplate(context: LayoutCompilerContext): PageTemplate =
        context.pageTemplate ?: layoutElementsPageTemplate

    override fun setAdditionalContext(
        context: LayoutCompilerContext,
        request: ProductPageLayoutRequest?,
    ): LayoutCompilerContext = contextResolver.resolve(context, request)
}
