package com.faire.layout_compiler

import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.proto.data.LayoutElement

/**
 * Recommends global layout elements for a given display page.
 * This recommender is global and the elements provided will be recommended for all identifiers
 */
abstract class GlobalLayoutRecommender :
    LayoutElementRecommender(),
    GlobalComponentRecommender<
        LayoutElementRecommenderDataInterface,
        LayoutElementRecommenderDataInterface,
        > {

    abstract fun recommend(context: LayoutCalculatorContext): List<LayoutElement>
    override fun generate(context: LayoutCalculatorContext): List<LayoutElementRecommenderDataInterface>? {
        val layoutElements = recommend(context)
        return layoutElements.map { layoutElement ->
            val updatedLayoutElement = layoutElement.copy(
                displayPage = context.displayPage,
                identifier = ComponentRecommenderDataDynamoProvider.GLOBAL,
            )
            updatedLayoutElement.toLayoutElementRecommenderData()
        }
    }

    override fun recommend(context: LayoutCalculatorContext, identifier: String?): List<LayoutElement> {
        return recommend(context)
    }

    override fun generate(context: LayoutCalculatorContext, identifier: String): List<LayoutElementRecommenderDataInterface>? {
        return generate(context)
    }
}
