package com.faire.layout.faire_source_checkout_interstitial

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.ResponsiveValue
import com.faire.layout_compiler.ComponentSpacingFiller
import com.faire.layout_compiler.LayoutCompiler
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.page_template.PageTemplate
import com.faire.layout_compiler.page_template.PageTemplate.Companion.NUM_COMPONENTS_REQUIRED_FOR_INTERACTIVITY
import com.faire.layout_compiler.page_template.pageTemplate
import com.faire.proto.data.Component
import com.faire.proto.data.DisplayPageType
import com.faire.proto.data.GetFaireSourceCheckoutInterstitialRequest
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.Spacing
import com.faire.scope.LegacyRenderingConfig
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val DEFAULT_SPACING = ResponsiveSpacing(mobileAndAbove = Spacing.L)

@Singleton
@TagProductArea(ProductArea.FAIRE_SOURCE)
internal class FaireSourceCheckoutInterstitialLayoutCompiler @Inject constructor() :
    LayoutCompiler<GetFaireSourceCheckoutInterstitialRequest>(
        displayPage = LayoutElement.DisplayPage.FAIRE_SOURCE_CHECKOUT_INTERSTITIAL,
        displayPageType = DisplayPageType.FAIRE_SOURCE_CHECKOUT_INTERSTITIAL,
        containerIdentifier = { DisplayPageType.FAIRE_SOURCE_CHECKOUT_INTERSTITIAL.name },
        regenerateSyncIfEmpty = false,
        badgeRenderingConfig = { _ ->
            LegacyRenderingConfig.FAIRE_SOURCE_CHECKOUT_INTERSTITIAL
        },
    ) {
    override fun getPageTemplate(context: LayoutCompilerContext): PageTemplate {
        return pageTemplate(FaireSourceCheckoutInterstitialRecommenderSource) { recs, _ ->
            stackSection(
                isRequiredForInteractivity = true,
                style = null,
                rowSpacing = ResponsiveValue.uniform(Spacing.L),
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
