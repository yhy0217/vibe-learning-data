package com.faire.layout_compiler

import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.ViewLayout

interface LayoutElementsAdapter {
    fun getLayoutElements(
        context: LayoutCompilerContext,
        layoutCalculatorContext: LayoutCalculatorContext,
        identifierBasedRecommenders: List<IdentifierBasedComponentRecommender<out RecommenderData, out RecommenderData>>,
    ): List<LayoutElement>

    /**
     * Returns a ViewLayout using the ViewLayoutProducerGraph.
     */
    fun getViewLayout(
        context: LayoutCompilerContext,
        layoutCalculatorContext: LayoutCalculatorContext,
    ): ViewLayout
}
