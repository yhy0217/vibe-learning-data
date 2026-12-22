package com.faire.layout.product_page

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.layout_compiler.GlobalLayoutRecommender
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderConfig
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.proto.data.LayoutElement
import jakarta.inject.Inject

private val logger = Logger.getLogger(ProductArea.PRODUCT_PAGE)
private const val DEFAULT_PDP_CAROUSEL_MIN_TILES = 1

@TagProductArea(ProductArea.PRODUCT_PAGE)
abstract class ProductPageLayoutElementRecommender : GlobalLayoutRecommender() {
    @Inject
    private lateinit var actionScopedRequestInformation: ActionScopedOptional<RequestInformation>

    override val config = RecommenderConfig(
        shuffleTokens = true,
        minTileOverride = DEFAULT_PDP_CAROUSEL_MIN_TILES,
    )

    protected fun getPlatformId(): String {
        return actionScopedRequestInformation.getOrThrow().platformId
    }

    protected fun isMobileApp(): Boolean {
        return actionScopedRequestInformation.getIfInScope()?.isMobileApp == true
    }

    protected abstract fun getUnpopulatedElement(): LayoutElement?

    protected abstract fun updateOrRemoveElementUnsafe(
        context: LayoutCompilerContext,
        layoutElement: LayoutElement,
    ): LayoutElement?

    override fun recommend(context: LayoutCalculatorContext): List<LayoutElement> {
        return listOfNotNull(getUnpopulatedElement())
    }

    final override fun updateOrRemoveElement(
        context: LayoutCompilerContext,
        layoutElement: LayoutElement,
    ): LayoutElement? {
        return try {
            updateOrRemoveElementUnsafe(context, layoutElement)
        } catch (e: Exception) {
            logger.warn(e) { "[LayoutElement] Unexpected error while updating element: ${e.message}" }
            null
        }
    }

    protected val LayoutCompilerContext.productToken: Token<PRODUCT>?
        get() = this.identifier?.toToken()
}
