package com.faire.layout_compiler.producers

import com.faire.layout.LayoutSetting.LAYOUT_ELEMENT_DATA_LIMIT_220420
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.LayoutElementRecommenderDataInterface
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.RecommenderFailureIsolator
import com.faire.layout_compiler.RecommenderStep
import com.faire.layout_compiler.WithTileRecoveryKeys
import com.faire.layout_compiler.copyWithRecoveryKey
import com.faire.layout_compiler.getRecommenderByContext
import com.faire.layout_compiler.step.LayoutStepByRecommenderExecutionDurationMetric
import com.faire.layout_compiler.step.LayoutStepByRecommenderExecutionDurationMetric.Labels.DISPLAY_PAGE
import com.faire.layout_compiler.step.LayoutStepByRecommenderExecutionDurationMetric.Labels.RECOMMENDER_CLASS_NAME
import com.faire.layout_compiler.step.LayoutStepByRecommenderExecutionDurationMetric.Labels.STEP_NAME
import com.faire.producers.api.Batched
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.settings.Settings
import io.opentracing.Tracer
import jakarta.inject.Inject
import jakarta.inject.Qualifier
import jakarta.inject.Singleton

private const val RECOMMENDER_CLASS_NAMES_TRACE_TAG = "recommenders"
private const val MAX_RECOMMENDER_COUNT_TO_SET_TRACE_TAG = 5

/**
 * Runs the per-item update() step for identifier-based/global/online recommenders only — a
 * `ComponentProducerRecommender` node never reaches [initialData] since it no longer flows through
 * [RecommenderDataProducer]. [FinalUpdatedRecommenderDataProducer] merges this output with the
 * producer graph's own output afterward, so this step never blocks on producer-recommenders.
 */
@Singleton
class UpdatedRecommenderDataProducer @Inject internal constructor(
    private val tracer: Tracer,
    private val settings: Settings,
) : Producer {
    @Produces
    fun produces(
        context: LayoutCompilerContext,
        @Batched(1) initialData: List<RecommenderData>,
    ): List<RecommenderData> {
        val recommendersName = initialData
            .map { it.recommenderClassName }
            .joinToString(", ", limit = MAX_RECOMMENDER_COUNT_TO_SET_TRACE_TAG)
        tracer.activeSpan()?.setTag(RECOMMENDER_CLASS_NAMES_TRACE_TAG, recommendersName)

        val elementSizeLimit = context.defaultContainerTileLimit ?: settings.get(LAYOUT_ELEMENT_DATA_LIMIT_220420)
        return initialData.mapNotNull { data ->
            LayoutStepByRecommenderExecutionDurationMetric.trackExecutionTime(
                labels = listOf(
                    STEP_NAME withValue this::class.simpleName!!,
                    RECOMMENDER_CLASS_NAME withValue data.recommenderClassName!!,
                    DISPLAY_PAGE withValue context.displayPage,
                ),
            ) {
                val updatedRecommenderData = maybeUpdateRecommenderData(data, context)
                updatedRecommenderData?.let { applySizeLimit(it, elementSizeLimit, context) }
            }
        }
    }

    private fun maybeUpdateRecommenderData(
        recommenderData: RecommenderData,
        context: LayoutCompilerContext,
    ): RecommenderData? {
        val recommender = recommenderData.getRecommenderByContext(context)
            ?: return recommenderData

        val className = recommender.getRecommenderClassName()
        return RecommenderFailureIsolator.runOrNull(
            className,
            RecommenderStep.UPDATE,
            recommender,
        ) {
            recommender.update(context, recommenderData)?.withRecommenderClassName(className)
        }
    }

    private fun applySizeLimit(
        recommenderData: RecommenderData,
        limit: Int,
        context: LayoutCompilerContext,
    ): RecommenderData {
        if (recommenderData !is WithTileRecoveryKeys<*>) return recommenderData

        if (recommenderData.getRecommenderByContext(context)?.getMaxTileOverride() != null) {
            return recommenderData
        }

        val currentKeys = context.getEffectiveRecoveryKeys(recommenderData)
        val limitedKeys = currentKeys.take(limit)
        context.setModifiedRecoveryKeys(recommenderData, limitedKeys)

        if (recommenderData is LayoutElementRecommenderDataInterface) {
            return recommenderData.copyWithRecoveryKey(context)
        }

        return recommenderData
    }

    @Qualifier
    @Target(AnnotationTarget.VALUE_PARAMETER)
    @Retention(AnnotationRetention.RUNTIME)
    annotation class UpdatedRecommenderData
}
