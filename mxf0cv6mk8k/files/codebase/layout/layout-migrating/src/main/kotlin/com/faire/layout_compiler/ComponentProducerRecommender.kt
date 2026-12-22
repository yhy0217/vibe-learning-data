package com.faire.layout_compiler

import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.producers.api.Producer

/**
 * Base type for recommenders that declare their own node in the `LayoutCompiler` producer graph
 * instead of running through the legacy per-element [update] pipeline. A class, not an interface,
 * so [generate] and [update] can be sealed with `final` — implementations must not resurrect the
 * legacy per-element pipeline this type opts out of.
 *
 * Never participates in offline generation: [generate] is unused and always returns null.
 * Implementations declare a `@Produces` method on the same class and call [produced] from within
 * it instead of overriding [update], which is unused for this recommender type.
 */
abstract class ComponentProducerRecommender<UPDATED : RecommenderData> :
    ComponentRecommender<RecommenderSeed, UPDATED>,
    Producer {
    final override fun generate(context: LayoutCalculatorContext, identifier: String): List<RecommenderSeed>? = null

    final override fun update(context: LayoutCompilerContext, data: RecommenderSeed): UPDATED? {
        error(
            "${getRecommenderClassName()} is a ComponentProducerRecommender; update() is unused — " +
                "produce data from its own @Produces method via produced { } instead",
        )
    }

    /**
     * Runs [block] under the same per-recommender failure isolation [update] uses today, tagging a
     * non-null result with this recommender's class name. Call this from the recommender's own
     * `@Produces` method.
     *
     * Short-circuits to `null` without invoking [block] when [context]'s page template is
     * configured and doesn't include this recommender's class name
     */
    fun produced(context: LayoutCompilerContext, block: () -> RecommenderData?): RecommenderData? {
        val className = getRecommenderClassName()
        val orderedRecommenderClassNames = context.layoutCompiler?.getPageTemplate(context)
            ?.orderedRecommenderClassNames(context.recommenderByClassName)
        if (orderedRecommenderClassNames != null && className !in orderedRecommenderClassNames) {
            return null
        }

        return RecommenderFailureIsolator.runOrNull(
            className,
            RecommenderStep.UPDATE,
            this,
        ) {
            block()?.withRecommenderClassName(className)
        }
    }
}
