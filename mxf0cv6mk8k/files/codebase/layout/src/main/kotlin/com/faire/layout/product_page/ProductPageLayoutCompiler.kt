package com.faire.layout.product_page

import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.layout.OnClickEventNames.MINI_BRAND_FREQUENTLY_BOUGHT_TOGETHER
import com.faire.layout.OnClickEventNames.PDP_MORE_FROM_MAKER
import com.faire.layout.ResponsiveValue
import com.faire.layout_compiler.ComponentSpacingFiller
import com.faire.layout_compiler.LayoutCompiler
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.ShopAllButtonSpacingAdjuster
import com.faire.layout_compiler.page_template.PageTemplate
import com.faire.layout_compiler.page_template.PageTemplate.Companion.NUM_COMPONENTS_REQUIRED_FOR_INTERACTIVITY
import com.faire.layout_compiler.page_template.pageTemplate
import com.faire.proto.data.Component
import com.faire.proto.data.ContentWidth
import com.faire.proto.data.DisplayPageType
import com.faire.proto.data.LayoutElement.DisplayPage
import com.faire.proto.data.ProductPageLayoutRequest
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.SectionStyle
import com.faire.proto.data.Spacing
import com.faire.scope.LegacyRenderingConfig
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val DEFAULT_SPACING = ResponsiveSpacing(mobileAndAbove = Spacing.R, tabletAndAbove = Spacing.L)

@Singleton
internal class ProductPageLayoutCompiler @Inject constructor(
    private val settings: Settings,
    private val contextResolver: ProductPageCompilerContextResolver,
    private val sessionDataProvider: SessionDataProvider,
) : LayoutCompiler<ProductPageLayoutRequest>(
    displayPage = DisplayPage.PRODUCT_PAGE,
    displayPageType = DisplayPageType.PRODUCT_PAGE,
    viewInstanceIdentifier = { it?.productToken },
    badgeRenderingConfig = { LegacyRenderingConfig.DISCOVER },
) {
    override fun getPageTemplate(context: LayoutCompilerContext): PageTemplate {
        val existingPageTemplate = context.pageTemplate
        if (existingPageTemplate != null) return existingPageTemplate

        val source = ProductPageRecommenderSource(pdpFeedAsGrid = false)
        val contentWidth = resolveContentWidth(context.sessionData)

        return pageTemplate(source) { recs, _ ->
            stackSection(
                isRequiredForInteractivity = true,
                style = SectionStyle(contentWidth = contentWidth),
                rowSpacing = ResponsiveValue.uniform(Spacing.SPACING_NONE),
            ) {
                numComponentsRequiredForInteractivity = NUM_COMPONENTS_REQUIRED_FOR_INTERACTIVITY
                componentGroup(recs.sduiContinueYourBrandPageSearch)
                componentGroup(recs.sduiMiniShop)
                componentGroup(recs.sduiProductAttributes)
                componentGroup(recs.sduiReviews)
                componentGroup(recs.sduiStandaloneCompareFlare)
                componentGroup(recs.sduiExplorePreorders)
                componentGroup(recs.explore)
            }
        }
    }

    // The PDP-redesign xLarge grid-column / carousel-tile-per-slide bump isn't handled here:
    // those fields live in GridComponent.columnLayout and
    // CarouselComponent.style.tileWidth, outside Component.style, so they're unreachable by this
    // per-component style mechanism. It's applied per-recommender instead (see
    // ProductPageMiniShopMoreFromBrandSduiProducerRecommender,
    // ProductPageSimilarProductsSduiProducerRecommender, and
    // ProductPageMiniShopCollectionCarouselSduiProducerRecommender).
    override val componentStyleAdjustments: (List<Component>) -> Map<Int, Component.ComponentStyle?> = { components ->
        val contentWidth = resolveContentWidth(sessionDataProvider.get())
        val baseStyles = components.indices.associateWith { i -> baseStyle(components[i], contentWidth) }

        baseStyles + ShopAllButtonSpacingAdjuster.styleOverrides(components) { baseStyles.getValue(it) }
    }

    // Width the SDUI sections returned by /api/v3/layout/product-page should occupy on desktop web.
    // The PDP redesign uses a 1920px-wide layout, so set the content width to DESKTOP_XLARGE
    // when the retailer is in the redesign experiment. Mobile clients ignore contentWidth, so this
    // is a no-op there.
    private fun resolveContentWidth(sessionData: SessionData?): ContentWidth? {
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionData) ?: return null
        return if (PdpInfoHierarchyRedesignGate.isBelowTheFoldEnabled(settings, retailerSessionData)) {
            ContentWidth.DESKTOP_XLARGE
        } else {
            null
        }
    }

    private fun baseStyle(component: Component, contentWidth: ContentWidth?): Component.ComponentStyle {
        var style = ComponentSpacingFiller.fillIfUnset(component, DEFAULT_SPACING)
        if (contentWidth == null) return style

        style = style.copy(contentWidth = contentWidth)

        val componentName = component.loggingData?.componentName
        val isMoreFromBrandBodyGrid = component.gridComponent != null && componentName != null &&
            (
                componentName.endsWith(PDP_MORE_FROM_MAKER) ||
                    componentName.endsWith(MINI_BRAND_FREQUENTLY_BOUGHT_TOGETHER)
                )
        val responsiveTopSpacing = style.responsiveTopSpacing
        if (isMoreFromBrandBodyGrid && responsiveTopSpacing != null) {
            style = style.copy(
                responsiveTopSpacing = responsiveTopSpacing.copy(tabletAndAbove = Spacing.SPACING_NONE),
            )
        }
        return style
    }

    override fun setAdditionalContext(
        context: LayoutCompilerContext,
        request: ProductPageLayoutRequest?,
    ): LayoutCompilerContext {
        val validatedRequest = request?.let {
            it.copy(brandPageSearchContext = BrandPageSearchContextValidator.validate(it.brandPageSearchContext))
        }
        return contextResolver.resolve(context.setRequest(validatedRequest), validatedRequest)
    }
}
