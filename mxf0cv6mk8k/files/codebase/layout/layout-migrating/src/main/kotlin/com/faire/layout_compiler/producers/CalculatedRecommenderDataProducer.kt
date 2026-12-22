package com.faire.layout_compiler.producers

import com.faire.layout_compiler.ComponentRecommenderDataDynamoProvider
import com.faire.layout_compiler.IdentifierBasedComponentRecommender
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.layout_compiler.producers.ComponentRecommenderForCalculationProducer.ComponentRecommendersForCalculation
import com.faire.layout_compiler.producers.FetchedRecommenderDataFromDbProducer.FetchedRecommenderData
import com.faire.layout_compiler.step.LayoutStepByRecommenderExecutionDurationMetric
import com.faire.layout_compiler.step.LayoutStepByRecommenderExecutionDurationMetric.Labels.DISPLAY_PAGE
import com.faire.layout_compiler.step.LayoutStepByRecommenderExecutionDurationMetric.Labels.RECOMMENDER_CLASS_NAME
import com.faire.layout_compiler.step.LayoutStepByRecommenderExecutionDurationMetric.Labels.STEP_NAME
import com.faire.producers.api.Batched
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import io.opentracing.Tracer
import jakarta.inject.Inject
import jakarta.inject.Qualifier
import jakarta.inject.Singleton

private const val RECOMMENDER_CLASS_NAMES_TRACE_TAG = "recommenders"
private const val MAX_RECOMMENDER_COUNT_TO_SET_TRACE_TAG = 5

@Singleton
class CalculatedRecommenderDataProducer @Inject internal constructor(
    private val tracer: Tracer,
) : Producer {
    @Produces
    fun produces(
        context: LayoutCalculatorContext,
        layoutCompilerContext: LayoutCompilerContext,
        fetchedRecommenderData: FetchedRecommenderData,
        @Batched(3) @ComponentRecommendersForCalculation
        identifierBasedComponentRecommenders: List<IdentifierBasedComponentRecommender<out RecommenderData, out RecommenderData>>,
    ): List<RecommenderData> {
        if (!fetchedRecommenderData.needRegeneration
            || layoutCompilerContext.identifier == ComponentRecommenderDataDynamoProvider.GLOBAL
        ) {
            return listOf()
        }

        val layoutCalculator = layoutCompilerContext.getLayoutCalculator()
        val recommendersName = identifierBasedComponentRecommenders
            .joinToString(", ", limit = MAX_RECOMMENDER_COUNT_TO_SET_TRACE_TAG) { recommender ->
                recommender.getRecommenderClassName()
            }
        tracer.activeSpan()?.setTag(RECOMMENDER_CLASS_NAMES_TRACE_TAG, recommendersName)

        return LayoutStepByRecommenderExecutionDurationMetric.trackExecutionTime(
            labels = listOf(
                STEP_NAME withValue this::class.simpleName!!,
                RECOMMENDER_CLASS_NAME withValue recommendersName,
                DISPLAY_PAGE withValue context.displayPage,
            ),
        ) {
            layoutCalculator.calculateRecommenderData(
                identifier = layoutCompilerContext.identifier!!,
                recommenders = identifierBasedComponentRecommenders,
                context = context,
            )
        }
    }

    @Qualifier
    @Target(AnnotationTarget.VALUE_PARAMETER)
    @Retention(AnnotationRetention.RUNTIME)
    annotation class CalculatedRecommenderData
}
