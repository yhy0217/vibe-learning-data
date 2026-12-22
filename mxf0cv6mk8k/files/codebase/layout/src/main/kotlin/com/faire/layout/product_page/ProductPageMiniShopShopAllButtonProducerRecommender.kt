package com.faire.layout.product_page

import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.layout_compiler.ComponentProducerRecommender
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.TileBatch
import com.faire.layout_compiler.typedRequest
import com.faire.producers.api.Produces
import com.faire.proto.data.Component
import com.faire.proto.data.ProductPageLayoutRequest
import com.faire.proto.data.WebClientSize
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.PRODUCT_PAGE_MINISHOP_AND_RECOMMENDATIONS)
internal class ProductPageMiniShopShopAllButtonProducerRecommender @Inject constructor(
    private val productPageMoreFromBrandHeaderElementProvider: ProductPageMoreFromBrandHeaderElementProvider,
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
    private val settings: Settings,
    private val layoutPlanProvider: MiniShopLayoutPlanProvider,
) : ComponentProducerRecommender<ProductPageMiniShopShopAllButtonData>() {

    @Produces
    fun produces(context: LayoutCompilerContext, buyModeTreatment: BuyModePdpTreatment?): RecommenderData? {
        return produced(context) {
            val treatment = buyModeTreatment ?: BuyModePdpTreatment.Ineligible
            context.typedRequest<ProductPageLayoutRequest>() ?: return@produced null
            val brandToken = context.brand?.token?.toToken<BRAND>() ?: return@produced null
            val productToken = context.identifier?.toToken<PRODUCT>() ?: return@produced null
            val requestId = context.requestId ?: return@produced null

            val requestInformation = actionScopedRequestInformation.getIfInScope()
            val isMobileApp = requestInformation?.isMobileApp == true
            val pdpRedesignEnabled = RetailerSessionData.fromSessionData(context.sessionData)
                ?.let { PdpInfoHierarchyRedesignGate.isBelowTheFoldEnabled(settings, it) } == true

            if (!pdpRedesignEnabled) return@produced null

            ProductPageMiniShopShopAllButtonData(
                buyModeTreatment = treatment,
                recommenderClassName = getRecommenderClassName(),
                brandToken = brandToken.id,
                productToken = productToken.id,
                requestId = requestId,
                isMobileApp = isMobileApp,
            )
        }
    }

    override fun finalAdjustment(
        context: LayoutCompilerContext,
        ownData: ProductPageMiniShopShopAllButtonData,
        allRecommenderData: List<RecommenderData>,
    ): ProductPageMiniShopShopAllButtonData {
        val plan = layoutPlanProvider.get(context, allRecommenderData)
        return ownData.copy(hasGrid = plan.hasGrid)
    }

    override fun convert(
        context: LayoutCompilerContext,
        data: ProductPageMiniShopShopAllButtonData,
        batch: TileBatch,
    ): List<Component> {
        val brandToken = data.brandToken.toToken<BRAND>()
        val productToken = data.productToken.toToken<PRODUCT>()
        val component = productPageMoreFromBrandHeaderElementProvider.buildShopAllComponent(
            brandToken = brandToken,
            productToken = productToken,
            requestId = data.requestId,
            hasGrid = data.hasGrid,
        ) ?: return listOf()

        val scopedComponent = if (data.isMobileApp) {
            component
        } else {
            component.copy(viewports = listOf(WebClientSize.MOBILE))
        }
        return BuyModePdpExperimentPolicy.withExposure(listOf(scopedComponent), data.buyModeTreatment)
    }
}

internal data class ProductPageMiniShopShopAllButtonData(
    override val buyModeTreatment: BuyModePdpTreatment = BuyModePdpTreatment.Ineligible,
    override val recommenderClassName: String,
    val brandToken: String,
    val productToken: String,
    val requestId: String,
    val isMobileApp: Boolean,
    val hasGrid: Boolean = true,
) : MiniShopRecommenderData {
    override val identifier: String? = null
    override val onClickEventName: String? = null
    override val type: ComponentType? = null
}
