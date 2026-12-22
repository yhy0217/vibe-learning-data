package com.faire.layout.brand_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.layout.brand_page.metrics.BrandPageElementGenerationDistributionMetric
import com.faire.layout.brand_page.metrics.BrandPageElementGenerationDistributionMetric.Labels.RECOMMENDER_CLASS
import com.faire.layout_compiler.GlobalLayoutRecommender
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.proto.data.LayoutElement
import jakarta.inject.Inject
import org.jetbrains.annotations.VisibleForTesting

private val logger = Logger.getLogger(ProductArea.BRAND_PAGE)

/**
 * The brand whose page is being compiled, read off the request's [LayoutCompilerContext.identifier].
 * Shared by the brand-page recommenders (legacy `LayoutElement` and modern SDUI) so they resolve the
 * same brand from a brand-page request.
 */
internal val LayoutCompilerContext.brandPageToken: Token<BRAND>
    get() {
        require(displayPage == LayoutElement.DisplayPage.BRAND_PAGE) {
            "Expected display page to be BRAND_PAGE, but was ${this.displayPage}"
        }
        return identifier!!.toToken()
    }

@TagProductArea(ProductArea.BRAND_PAGE)
abstract class BrandPageLayoutElementRecommender : GlobalLayoutRecommender(), BrandPageRecommender {

    @Inject
    private lateinit var actionScopedRequestInformation: ActionScopedOptional<RequestInformation>

    protected fun getPlatformId(): String {
        return actionScopedRequestInformation.getOrThrow().platformId
    }

    @VisibleForTesting
    abstract fun getUnpopulatedElement(): LayoutElement?

    @VisibleForTesting
    abstract fun updateOrRemoveElementUnsafe(
        context: LayoutCompilerContext,
        layoutElement: LayoutElement,
    ): LayoutElement?

    fun getElementSafely(context: LayoutCompilerContext): LayoutElement? {
        val labels = listOf(
            RECOMMENDER_CLASS withValue (this::class.simpleName ?: "unknown"),
        )

        return try {
            BrandPageElementGenerationDistributionMetric.trackExecutionTime(labels) {
                getElement(context)
            }
        } catch (e: Exception) {
            logger.warn(e) { "[LayoutElement] Unexpected error while updating element: ${e.message}" }
            null
        }
    }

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

    private fun getElement(context: LayoutCompilerContext): LayoutElement? {
        val baseElement = getUnpopulatedElement() ?: return null
        return updateOrRemoveElementUnsafe(context, baseElement)
    }
}
