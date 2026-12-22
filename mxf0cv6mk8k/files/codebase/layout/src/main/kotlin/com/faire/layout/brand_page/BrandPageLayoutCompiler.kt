package com.faire.layout.brand_page

import com.faire.common.TokenType
import com.faire.common.toToken
import com.faire.layout.LayoutEntitiesProvider
import com.faire.layout.ResponsiveValue
import com.faire.layout_compiler.BaseSDUIPageComposer.Companion.DEFAULT_NUM_COMPONENTS_REQUIRED_FOR_INTERACT
import com.faire.layout_compiler.ComponentSpacingFiller
import com.faire.layout_compiler.LayoutCompiler
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.page_template.PageTemplate
import com.faire.layout_compiler.page_template.pageTemplate
import com.faire.proto.data.BrandPageLayoutRequest
import com.faire.proto.data.BrandPageLayoutRequest.CarouselsToReturn.NOT_BOTTOM_CAROUSELS
import com.faire.proto.data.Component
import com.faire.proto.data.DisplayPageType
import com.faire.proto.data.LayoutElement.DisplayPage
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.Spacing
import com.faire.scope.LegacyRenderingConfig
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped

private val DEFAULT_SPACING = ResponsiveSpacing(mobileAndAbove = Spacing.R, tabletAndAbove = Spacing.L)

@Singleton
class BrandPageLayoutCompiler @Inject internal constructor(
    private val layoutEntitiesProvider: LayoutEntitiesProvider,
    private val layoutCompilerContextProvider: ActionScoped<LayoutCompilerContext>,
) : LayoutCompiler<BrandPageLayoutRequest>(
    displayPage = DisplayPage.BRAND_PAGE,
    displayPageType = DisplayPageType.BRAND_DETAILS_PAGE,
    viewInstanceIdentifier = { it?.brandToken },
    badgeRenderingConfig = { LegacyRenderingConfig.DISCOVER },
) {
    override fun setAdditionalContext(
        context: LayoutCompilerContext,
        request: BrandPageLayoutRequest?,
    ): LayoutCompilerContext {
        val brandToken = context.identifier!!.toToken<TokenType.BRAND>()
        val brand = layoutEntitiesProvider.getLayoutBrands(listOf(brandToken)).firstOrNull()

        requireNotNull(brand) { "No Brand found with token of $brandToken" }

        return context.setLayoutBrand(brand)
    }

    override fun getPageTemplate(context: LayoutCompilerContext): PageTemplate {
        val request = context.request as? BrandPageLayoutRequest
        val source = BrandPageRecommenderSource(request)
        // Above the fold so should be included in UPLT measurement.
        val isTopSectionRequiredForInteractivity = request?.carouselsToReturn == NOT_BOTTOM_CAROUSELS

        return pageTemplate(source) { recs, _ ->
            stackSection(
                isRequiredForInteractivity = isTopSectionRequiredForInteractivity,
                style = null,
                rowSpacing = ResponsiveValue.uniform(Spacing.SPACING_NONE),
            ) {
                numComponentsRequiredForInteractivity =
                    DEFAULT_NUM_COMPONENTS_REQUIRED_FOR_INTERACT.takeIf { isTopSectionRequiredForInteractivity }
                componentGroup(recs.all)
            }
        }
    }

    override val componentStyleAdjustments: (List<Component>) -> Map<Int, Component.ComponentStyle?> = { components ->
        val request = layoutCompilerContextProvider.get().request as? BrandPageLayoutRequest
        val isAboveTheFold = request?.carouselsToReturn == NOT_BOTTOM_CAROUSELS

        components.indices.associateWith { i ->
            val filled = ComponentSpacingFiller.fillIfUnset(components[i], DEFAULT_SPACING)
            if (isAboveTheFold) {
                // Top carousels are nested within the brand page tabs, so get horizontal spacing for
                // free from the parent container. Adding additional horizontal spacing would nest the
                // carousels further from the edges relative to the grid, which looks wonky. This should
                // be removed when we move to full-page SDUI brand page (and the grid + carousel spacing
                // is all server-defined).
                filled.copy(
                    responsiveHorizontalSpacing = null,
                    horizontalSpacing = null,
                    responsiveTopSpacing = null,
                    topSpacing = null,
                    responsiveBottomSpacing = null,
                    bottomSpacing = null,
                )
            } else {
                filled
            }
        }
    }
}
