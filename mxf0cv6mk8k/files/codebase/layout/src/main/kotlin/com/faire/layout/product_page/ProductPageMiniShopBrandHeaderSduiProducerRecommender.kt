package com.faire.layout.product_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.layout.LayoutServiceSetting.LAYOUT_PDP_MINI_SHOP_BRAND_HEADER_USE_COMPONENT_RECOMMENDER_260714
import com.faire.layout.general_components.BrandDetailsComponentResolver
import com.faire.layout.recommendations.sdui.RecommendationSubtitle
import com.faire.layout.recommendations.sdui.RecommendationSubtitleResolver
import com.faire.layout_compiler.ComponentProducerRecommender
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.TileBatch
import com.faire.layout_compiler.typedRequest
import com.faire.localization.StringTranslator
import com.faire.producers.api.Produces
import com.faire.proto.data.Component
import com.faire.proto.data.ProductPageLayoutRequest
import com.faire.proto.data.Spacing
import com.faire.proto.data.WebClientSize
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val EXPLANATION_KEY = "layout.api.product.more-from-brand.explanation"

private val MOBILE_INFO_HIERARCHY_STYLE = Component.ComponentStyle(
    topSpacing = Spacing.SPACING_NONE,
    bottomSpacing = Spacing.SPACING_NONE,
    horizontalSpacing = Spacing.R,
)

/**
 * Modernized variant of [ProductPageMiniShopBrandHeaderRecommender] that emits the SDUI
 * [HeaderComponent][com.faire.proto.data.HeaderComponent] directly without the `LayoutElement`
 * intermediate. Gated by [LAYOUT_PDP_MINI_SHOP_BRAND_HEADER_USE_COMPONENT_RECOMMENDER_260714]; only
 * one of the two recommenders contributes per request so the rendered header is functionally
 * identical. Builds components via the migration-path-only
 * [ProductPageMoreFromBrandHeaderElementProvider.getSDUIBrandMiniShopHeader] and
 * [ProductPageMoreFromBrandHeaderElementProvider.buildSDUIRedesignComponent], so the legacy
 * recommender's code path stays untouched. Delete this class and the setting once fully rolled out.
 */
@Singleton
@TagProductArea(ProductArea.PRODUCT_PAGE_MINISHOP_AND_RECOMMENDATIONS)
internal class ProductPageMiniShopBrandHeaderSduiProducerRecommender @Inject constructor(
    private val productPageMoreFromBrandHeaderElementProvider: ProductPageMoreFromBrandHeaderElementProvider,
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
    private val settings: Settings,
    private val recommendationSubtitleResolver: RecommendationSubtitleResolver,
    private val stringTranslator: StringTranslator,
    private val layoutPlanProvider: MiniShopLayoutPlanProvider,
    private val gridSubtitleStyleResolver: ProductPageGridSubtitleStyleResolver,
    private val brandDetailsComponentResolver: BrandDetailsComponentResolver,
) : ComponentProducerRecommender<ProductPageMiniShopBrandHeaderSduiData>() {

    @Produces
    fun produces(context: LayoutCompilerContext, buyModeTreatment: BuyModePdpTreatment?): RecommenderData? {
        return produced(context) {
            val retailerSessionData = RetailerSessionData.fromSessionData(context.sessionData)
            if (retailerSessionData == null ||
                !settings.get(retailerSessionData, LAYOUT_PDP_MINI_SHOP_BRAND_HEADER_USE_COMPONENT_RECOMMENDER_260714)
            ) {
                return@produced null
            }

            context.typedRequest<ProductPageLayoutRequest>() ?: return@produced null
            val brandToken = context.brand?.token?.toToken<BRAND>() ?: return@produced null
            val productToken = context.identifier?.toToken<PRODUCT>() ?: return@produced null
            val requestId = context.requestId ?: return@produced null

            val requestInformation = actionScopedRequestInformation.getIfInScope()
            val isMobileApp = requestInformation?.isMobileApp == true

            val pdpRedesignEnabled = PdpInfoHierarchyRedesignGate.isBelowTheFoldEnabled(settings, retailerSessionData)

            ProductPageMiniShopBrandHeaderSduiData(
                buyModeTreatment = buyModeTreatment ?: BuyModePdpTreatment.Ineligible,
                brandToken = brandToken,
                productToken = productToken,
                requestId = requestId,
                isMobileApp = isMobileApp,
                pdpRedesignEnabled = pdpRedesignEnabled,
            )
        }
    }

    override fun finalAdjustment(
        context: LayoutCompilerContext,
        ownData: ProductPageMiniShopBrandHeaderSduiData,
        allRecommenderData: List<RecommenderData>,
    ): ProductPageMiniShopBrandHeaderSduiData? {
        val plan = layoutPlanProvider.get(context, allRecommenderData)
        if (!plan.showBrandHeader) return null
        return ownData.copy(hasGrid = plan.hasGrid)
    }

    override fun convert(
        context: LayoutCompilerContext,
        data: ProductPageMiniShopBrandHeaderSduiData,
        batch: TileBatch,
    ): List<Component> {
        val brand = context.brand ?: return listOf()

        if (!data.pdpRedesignEnabled) {
            val component = productPageMoreFromBrandHeaderElementProvider.getSDUIBrandMiniShopHeader(
                brandToken = data.brandToken,
                productToken = data.productToken,
                requestId = data.requestId,
                isMobileApp = data.isMobileApp,
            ) ?: return listOf()
            return listOf(component)
        }

        val explanation = if (data.hasGrid) {
            recommendationSubtitleResolver.resolve(context) { stringTranslator.get(EXPLANATION_KEY) }
        } else {
            RecommendationSubtitle(text = null, onView = listOf())
        }
        val explanationStyle = explanation.text?.let { gridSubtitleStyleResolver.resolve(context) }

        if (data.isMobileApp) {
            val component = productPageMoreFromBrandHeaderElementProvider.getSDUIBrandMiniShopHeader(
                brandToken = data.brandToken,
                productToken = data.productToken,
                requestId = data.requestId,
                isMobileApp = true,
            ) ?: return listOf()
            val brandDetailsHeader = if (shouldUseBrandDetailsHeader(context)) {
                productPageMoreFromBrandHeaderElementProvider
                    .buildMobileBrandDetailsHeader(component, brand, explanation.text, explanationStyle)
            } else {
                null
            }
            val header = brandDetailsHeader ?: productPageMoreFromBrandHeaderElementProvider
                .buildMobileInfoHierarchyHeader(component, brand, explanation.text, explanationStyle)
            return listOf(
                header
                    .withExplanationOnView(explanation)
                    .copy(style = MOBILE_INFO_HIERARCHY_STYLE),
            )
        }

        val baseComponent = productPageMoreFromBrandHeaderElementProvider.getSDUIBrandMiniShopHeader(
            brandToken = data.brandToken,
            productToken = data.productToken,
            requestId = data.requestId,
            isMobileApp = false,
            viewports = listOf(WebClientSize.MOBILE),
        ) ?: return listOf()

        val mobileComponent = productPageMoreFromBrandHeaderElementProvider
            .buildMobileInfoHierarchyHeader(baseComponent, brand, explanation.text, explanationStyle)
            .withExplanationOnView(explanation)
            .copy(
                viewports = listOf(WebClientSize.MOBILE),
                style = MOBILE_INFO_HIERARCHY_STYLE,
            )

        val redesignComponent = productPageMoreFromBrandHeaderElementProvider.buildSDUIRedesignComponent(
            originalComponent = baseComponent,
            brand = brand,
            explanation = explanation.text,
            explanationStyle = explanationStyle,
        ).withExplanationOnView(explanation)

        return listOf(mobileComponent, redesignComponent)
    }

    private fun shouldUseBrandDetailsHeader(context: LayoutCompilerContext): Boolean {
        return brandDetailsComponentResolver.shouldUseBrandDetailsComponent(
            sessionData = context.sessionData,
            requestInformation = actionScopedRequestInformation.getIfInScope(),
        ) &&
            productPageMoreFromBrandHeaderElementProvider.isMessageEntrypointInTopNav()
    }

    private fun Component.withExplanationOnView(explanation: RecommendationSubtitle): Component =
        copy(onView = onView + explanation.onView)
}

internal data class ProductPageMiniShopBrandHeaderSduiData(
    override val buyModeTreatment: BuyModePdpTreatment = BuyModePdpTreatment.Ineligible,
    override val recommenderClassName: String? = null,
    override val onClickEventName: String? = null,
    val brandToken: Token<BRAND>,
    val productToken: Token<PRODUCT>,
    val requestId: String,
    val isMobileApp: Boolean,
    val pdpRedesignEnabled: Boolean,
    val hasGrid: Boolean = true,
) : MiniShopRecommenderData {
    override val identifier: String? = null
    override val type: ComponentType? = null
}
