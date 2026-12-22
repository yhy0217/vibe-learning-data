package com.faire.layout_compiler.producers

import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.RecommenderFailureIsolator
import com.faire.layout_compiler.RecommenderStep
import com.faire.layout_compiler.producers.UpdatedRecommenderDataProducer.UpdatedRecommenderData
import com.faire.producers.api.Collector
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import jakarta.inject.Inject
import jakarta.inject.Qualifier
import jakarta.inject.Singleton

/**
 * Final assembly of the page's recommender data: merges [UpdatedRecommenderDataProducer]'s
 * per-item update() results with every `ComponentProducerRecommender` node's own output (produced,
 * in parallel, directly on the graph), then orders the combined set by the page template's
 * section usage order.
 */
@RunOnRequestThread
@Singleton
class FinalUpdatedRecommenderDataProducer @Inject internal constructor() : Producer {
    @Produces
    fun produces(
        context: LayoutCompilerContext,
        @UpdatedRecommenderData updatedRecommenderData: List<RecommenderData>,
        @Collector(acceptsNonNullable = true) producedRecommenderData: List<Result<RecommenderData?>>,
    ): List<RecommenderData> {
        // The collector merges every ComponentProducerRecommender node's outcome with no per-node
        // identity, so a failure here can't be attributed to a class name (though the exception's
        // own message may still name it, e.g. RunnableNodeTimeoutException). This only catches
        // failures that escape a recommender's own produced { } isolation.
        val producedData = producedRecommenderData.mapNotNull { result ->
            RecommenderFailureIsolator.runOrNull(
                recommenderClassName = null,
                step = RecommenderStep.PRODUCER_COLLECTOR,
            ) {
                result.getOrThrow()
            }
        }

        return computeLayoutByTemplateAndSkipNoop(updatedRecommenderData + producedData, context)
    }

    private fun computeLayoutByTemplateAndSkipNoop(
        elements: List<RecommenderData>,
        context: LayoutCompilerContext,
    ): List<RecommenderData> {
        val pageTemplate = context.layoutCompiler?.getPageTemplate(context) ?: return elements
        val orderedNames = pageTemplate.orderedRecommenderClassNames(context.recommenderByClassName)
        val elementsByName = elements.groupBy { it.recommenderClassName }
        return orderedNames.flatMap { elementsByName[it].orEmpty() }
    }

    @Qualifier
    @Target(AnnotationTarget.VALUE_PARAMETER)
    @Retention(AnnotationRetention.RUNTIME)
    annotation class FinalUpdatedRecommenderData
}
