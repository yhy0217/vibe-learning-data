package com.faire.layout_compiler

import com.faire.layout.server_driven_ui_page_composers.renderedComponents
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.layout_compiler.producers.ViewLayoutProducerGraph
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.ViewLayout
import jakarta.inject.Inject
import jakarta.inject.Singleton
import kotlin.reflect.KClass

@Singleton
internal class RealLayoutElementsAdapter @Inject constructor(
    private val sharedViewLayoutProducerGraph: ViewLayoutProducerGraph,
    private val graphsByCompiler: Map<KClass<out LayoutCompiler<*>>, ViewLayoutProducerGraph>,
) : LayoutElementsAdapter {
    override fun getLayoutElements(
        context: LayoutCompilerContext,
        layoutCalculatorContext: LayoutCalculatorContext,
        identifierBasedRecommenders: List<IdentifierBasedComponentRecommender<out RecommenderData, out RecommenderData>>,
    ): List<LayoutElement> {
        return getViewLayout(
            context.setConvertToLegacyLayoutElementComponents(true),
            layoutCalculatorContext,
        ).renderedComponents()
            .mapNotNull { it.layoutElement }
    }

    override fun getViewLayout(
        context: LayoutCompilerContext,
        layoutCalculatorContext: LayoutCalculatorContext,
    ): ViewLayout {
        val viewLayoutProducerGraph = graphsByCompiler[context.layoutCompiler!!::class] ?: sharedViewLayoutProducerGraph
        return viewLayoutProducerGraph.produce(
            context = context,
            layoutCalculatorContext = layoutCalculatorContext,
            retrievalAndRankingDebugInfo = null,
            shouldComputeBrandRatings = true,
        )
    }
}
