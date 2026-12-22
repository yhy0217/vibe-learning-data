package com.faire.layout_compiler.layout_enrichment

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.LayoutElementTokenType
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.getRecommenderByContext
import com.faire.layout_compiler.getTokenType
import com.faire.proto.data.LayoutElement
import com.faire.scope.LegacyRenderingConfig
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped

private val logger = Logger.getLogger(ProductArea.RETAILER_LAYOUT_ELEMENTS)

/** Converts unique token identifiers into layout element data. */
@Singleton
@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
@Deprecated("We shouldn't use this class as we are going away from LayoutElement. Instead, use one of enrichment graphs.")
class LayoutElementDataConverter @Inject internal constructor(
    private val layoutElementDataPopulators: Map<LayoutElementTokenType, LayoutElementDataPopulator>,
    private val layoutCompilerContextProvider: ActionScoped<LayoutCompilerContext>,
) {
    /**
     * For a list of LayoutElements, populate LayoutElementData based on tokens
     * All tokens of recognized types should be converted to LayoutElementData.
     * Any filtering logic that might reduce the number of LayoutElements should be added to
     * [RecommenderDataFilter.filterOrRemoveLayoutElement]
     */
    fun populateTokenBasedLayoutElement(
        layoutElement: LayoutElement,
        retailerToken: Token<RETAILER>?,
        renderingConfig: LegacyRenderingConfig,
        requestId: String,
    ): LayoutElement {
        val context = layoutCompilerContextProvider.get()
            .setRequestId(requestId)
        return populateTokenBasedLayoutElement(
            element = layoutElement,
            retailerToken = retailerToken,
            renderingConfig = renderingConfig,
            requestId = requestId,
            context = context,
        )
    }

    /**
     * For each LayoutElement, populate LayoutElementData based on tokens
     * All tokens of recognized types should be converted to LayoutElementData.
     * Any filtering logic that might delete this LayoutElement should be added to
     * [RecommenderDataFilter.filterOrRemoveLayoutElement]
     */
    fun populateTokenBasedLayoutElement(
        element: LayoutElement,
        retailerToken: Token<RETAILER>?,
        renderingConfig: LegacyRenderingConfig,
        requestId: String,
        context: LayoutCompilerContext,
    ): LayoutElement {
        if (!shouldPopulateLayoutElementData(element, context)) return element

        val tokenType = element.getTokenType() ?: return element

        val populator = layoutElementDataPopulators[tokenType]

        if (populator == null) {
            logger.error("No layoutElementDataPopulator for $tokenType")
            return element
        }

        // Convert tokens to LayoutElementData
        val layoutElementData = populator.populate(element, retailerToken, renderingConfig, requestId, context)

        return element.copy(
            layoutElementData = element.layoutElementData + layoutElementData,
        )
    }

    private fun shouldPopulateLayoutElementData(layoutElement: LayoutElement, context: LayoutCompilerContext): Boolean {
        return layoutElement.getRecommenderByContext(context)?.populateTokenBasedLayoutData() != false &&
            layoutElement.tokens.isNotEmpty()
    }
}
