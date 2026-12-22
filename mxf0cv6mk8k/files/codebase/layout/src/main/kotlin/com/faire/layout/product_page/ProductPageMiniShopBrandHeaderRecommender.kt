package com.faire.layout.product_page

import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.layout.LayoutServiceSetting.LAYOUT_PDP_MINI_SHOP_BRAND_HEADER_USE_COMPONENT_RECOMMENDER_260714
import com.faire.layout.OnClickEventNames
import com.faire.layout.server_driven_ui_converters.LayoutElementConversionInput
import com.faire.layout.server_driven_ui_converters.SDUICustomConvertibleRecommender
import com.faire.layout.server_driven_ui_converters.utils.SDUITextSiblingDualWriter
import com.faire.layout.server_driven_ui_converters.utils.ifEnabled
import com.faire.layout.server_driven_ui_converters.utils.toSDUITextSibling
import com.faire.layout_compiler.GlobalLayoutRecommender
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderConfig
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.layout_compiler.typedRequest
import com.faire.proto.data.Component
import com.faire.proto.data.HeaderComponent
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.ProductPageLayoutRequest
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.Spacing
import com.faire.proto.data.TextAccessibilityAttribute.TEXT_ACCESSIBILITY_ATTRIBUTE_H1
import com.faire.proto.data.TextAccessibilityAttribute.TEXT_ACCESSIBILITY_ATTRIBUTE_P
import com.faire.proto.data.TextStyleType
import com.faire.proto.data.WebClientSize
import com.faire.proto.layout.LayoutBrand
import com.faire.settings.Settings
import com.squareup.wire.Message
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped
import kotlin.reflect.KClass

/**
 * Being migrated to [ProductPageMiniShopBrandHeaderSduiProducerRecommender], gated by
 * [LAYOUT_PDP_MINI_SHOP_BRAND_HEADER_USE_COMPONENT_RECOMMENDER_260714]; this legacy recommender
 * yields (returns null) when the gate is on so exactly one contributes per request. Delete this
 * class (and the setting) once the migration is fully rolled out.
 */
@Singleton
@TagProductArea(ProductArea.PRODUCT_PAGE_MINISHOP_AND_RECOMMENDATIONS)
internal class ProductPageMiniShopBrandHeaderRecommender @Inject constructor(
    private val layoutCompilerContextProvider: ActionScoped<LayoutCompilerContext>,
    private val productPageMoreFromBrandHeaderElementProvider: ProductPageMoreFromBrandHeaderElementProvider,
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
    private val settings: Settings,
    private val sduiTextSiblingDualWriter: SDUITextSiblingDualWriter,
) : GlobalLayoutRecommender(), SDUICustomConvertibleRecommender {
    override val config = RecommenderConfig(shuffleTokens = true)

    override fun recommend(context: LayoutCalculatorContext): List<LayoutElement> {
        return listOf(
            LayoutElement(
                type = LayoutElement.Type.PRODUCT_PAGE_MINI_SHOP_HEADER,
                onClickEventName = OnClickEventNames.PDP_MINI_SHOP_BRAND_HEADER,
            ),
        )
    }

    override fun updateOrRemoveElement(context: LayoutCompilerContext, layoutElement: LayoutElement): LayoutElement? {
        val request = context.typedRequest<ProductPageLayoutRequest>() ?: return null
        if (request.isSDUI != true) return null

        val retailerSessionData = RetailerSessionData.fromSessionData(context.sessionData)
        if (retailerSessionData != null &&
            settings.get(retailerSessionData, LAYOUT_PDP_MINI_SHOP_BRAND_HEADER_USE_COMPONENT_RECOMMENDER_260714)
        ) {
            return null
        }

        return layoutElement
    }

    override fun getConvertedSDUIComponentClasses(
        layoutElement: LayoutElement,
    ): List<KClass<out Message<*, Nothing>>> = listOf(HeaderComponent::class)

    override fun finalizeSDUIComponents(
        conversionInput: LayoutElementConversionInput,
        baseComponents: List<Component>,
    ): List<Component> {
        val context = layoutCompilerContextProvider.get()
        val brand = context.brand ?: return listOf()
        val brandToken = brand.token?.toToken<BRAND>() ?: return listOf()
        val productToken = context.identifier?.toToken<PRODUCT>() ?: return listOf()
        val requestId = context.requestId ?: return listOf()

        val component = productPageMoreFromBrandHeaderElementProvider.getBrandMiniShopHeader(
            brandToken,
            productToken,
            requestId,
        ) ?: return listOf()

        val requestInformation = actionScopedRequestInformation.getIfInScope()
        val isMobileApp = requestInformation?.isMobileApp == true

        val pdpRedesignEnabled = RetailerSessionData.fromSessionData(context.sessionData)
            ?.let { PdpInfoHierarchyRedesignGate.isBelowTheFoldEnabled(settings, it) } == true

        if (!pdpRedesignEnabled) {
            return listOf(applyDefaultStyling(component, isMobileApp))
        }

        if (isMobileApp) {
            return listOf(buildMobileInfoHierarchyComponent(component, brand))
        }

        return listOf(
            buildMobileInfoHierarchyComponent(component, brand)
                .copy(viewports = listOf(WebClientSize.MOBILE)),
            buildRedesignComponent(component, brand),
        )
    }

    private fun buildMobileInfoHierarchyComponent(
        component: Component,
        brand: LayoutBrand,
    ): Component {
        return productPageMoreFromBrandHeaderElementProvider
            .buildMobileInfoHierarchyHeader(component, brand)
            .copy(
                style = Component.ComponentStyle(
                    topSpacing = Spacing.SPACING_NONE,
                    bottomSpacing = Spacing.SPACING_NONE,
                    horizontalSpacing = Spacing.R,
                ),
            )
    }

    private fun applyDefaultStyling(component: Component, isMobileApp: Boolean): Component {
        val headerComponent = component.headerComponent
        // Adjust title style for desktop and apply responsive spacing for product pages
        val title = headerComponent?.title?.let { title ->
            if (isMobileApp) title else title.copy(style = title.style!!.copy(type = TextStyleType.SUBHEADING))
        }
        val taglineElement = sduiTextSiblingDualWriter.ifEnabled {
            headerComponent?.tagline.toSDUITextSibling(TEXT_ACCESSIBILITY_ATTRIBUTE_P)
        }
        val titleElement = sduiTextSiblingDualWriter.ifEnabled {
            title.toSDUITextSibling(TEXT_ACCESSIBILITY_ATTRIBUTE_H1)
        }
        val subTitleElement = sduiTextSiblingDualWriter.ifEnabled {
            headerComponent?.subTitle.toSDUITextSibling(TEXT_ACCESSIBILITY_ATTRIBUTE_P)
        }

        // Apply responsive horizontal spacing for desktop product pages
        val updatedStyle = if (!isMobileApp) {
            Component.ComponentStyle(
                horizontalSpacing = null,
                responsiveHorizontalSpacing = ResponsiveSpacing(
                    desktopAndAbove = Spacing.SPACING_NONE,
                    mobileAndAbove = Spacing.R,
                ),
            )
        } else {
            Component.ComponentStyle(horizontalSpacing = Spacing.R)
        }

        return component.copy(
            headerComponent = headerComponent?.copy(
                // TODO: Remove the legacy tagline, title and subTitle at SDUIText dual-write cleanup.
                title = title,
                taglineElement = taglineElement,
                titleElement = titleElement,
                subTitleElement = subTitleElement,
            ),
            style = updatedStyle,
        )
    }

    private fun buildRedesignComponent(component: Component, brand: LayoutBrand): Component {
        val redesignComponent = productPageMoreFromBrandHeaderElementProvider.buildRedesignComponent(component, brand)
        return redesignComponent.copy(
            viewports = listOf(WebClientSize.TABLET, WebClientSize.DESKTOP, WebClientSize.XLARGE_DESKTOP),
            style = Component.ComponentStyle(
                horizontalSpacing = null,
                responsiveHorizontalSpacing = ResponsiveSpacing(
                    desktopAndAbove = Spacing.SPACING_NONE,
                    mobileAndAbove = Spacing.R,
                ),
                // 16px (--slate-dimensions-4) gap between the header row and the grid below it,
                // matching the "You might also like" section.
                bottomSpacing = Spacing.R,
            ),
        )
    }
}
