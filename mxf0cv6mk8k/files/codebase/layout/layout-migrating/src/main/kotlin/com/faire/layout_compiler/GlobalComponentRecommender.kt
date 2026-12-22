package com.faire.layout_compiler

import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext

/**
 * Recommends global components for a given display page.
 * This recommender is global and the components provided will be recommended for all identifiers.
 */
interface GlobalComponentRecommender<
    DATA : RecommenderData,
    UPDATED : RecommenderData,
    > : ComponentRecommender<DATA, UPDATED> {

    fun generate(context: LayoutCalculatorContext): List<DATA>?

    override fun generate(context: LayoutCalculatorContext, identifier: String): List<DATA>? {
        return generate(context)
    }
}
