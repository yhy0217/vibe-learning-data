package com.faire.layout_compiler

import com.faire.common.RetailerToken
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.core.inject.ActionScopedOptional
import com.faire.layout.GenericServerDrivenLayoutConverter
import com.faire.layout.LayoutElementOrSduiComponent
import com.faire.layout.fillComponentIdentifiers
import com.faire.proto.data.Component
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped

@Singleton
class LayoutElementConverter @Inject internal constructor(
    private val retailerTokenProvider: ActionScopedOptional<RetailerToken>,
    private val genericServerDrivenLayoutConverter: GenericServerDrivenLayoutConverter,
    private val contextProvider: ActionScoped<LayoutCompilerContext>,
) {
    fun getConvertedComponents(
        layoutElementOrSduiComponents: List<LayoutElementOrSduiComponent>,
        requestId: String,
    ): List<Component> {
        val retailerToken = retailerTokenProvider.getIfInScope()?.token
        val context = contextProvider.get()

        return layoutElementOrSduiComponents
            .flatMap { convertSingleLayoutElementOrSduiComponent(it, context, retailerToken, requestId) }
            .fillComponentIdentifiers()
    }

    fun getFirstOrNullConvertedComponents(
        layoutElementOrSduiComponents: List<LayoutElementOrSduiComponent>,
        requestId: String,
    ): Component? {
        return getConvertedComponents(layoutElementOrSduiComponents, requestId).firstOrNull()
    }

    private fun convertSingleLayoutElementOrSduiComponent(
        layoutElementOrSduiComponent: LayoutElementOrSduiComponent,
        context: LayoutCompilerContext,
        retailerToken: Token<TokenType.RETAILER>?,
        requestId: String,
    ): List<Component> {
        val layoutElement = layoutElementOrSduiComponent.layoutElement
        val sduiComponent = layoutElementOrSduiComponent.sduiComponent

        // If we have a layout element, try to convert it using a recommender
        if (layoutElement != null && sduiComponent == null) {
            val recommenderData = layoutElement.toLayoutElementRecommenderData()
            val recommender = recommenderData.getRecommenderByContext(context) as? LayoutElementRecommender
            if (recommender != null) {
                // Isolate per-recommender failures: a single recommender throwing during
                // conversion must not fail the whole page. Drop only its component for this request.
                // Data is already enriched in this legacy path, so skip enrichment
                val components = RecommenderFailureIsolator.runOrNull(
                    recommenderData.recommenderClassName,
                    RecommenderStep.CONVERT,
                    recommender,
                ) {
                    recommender.convertToComponent(context, recommenderData)
                }
                return components ?: listOf()
            }
        }

        return genericServerDrivenLayoutConverter.convertToSduiComponents(
            layoutElementOrSduiComponents = listOf(layoutElementOrSduiComponent),
            requestId = requestId,
            retailerToken = retailerToken,
            navigationTree = context.navigationTree,
        )
    }
}
