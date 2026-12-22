package com.faire.layout_compiler.producers

import com.faire.events.ImpressionsRecorder
import com.faire.layout.ProductForEnrichment
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.LayoutElementCounterMetric
import com.faire.layout_compiler.LayoutElementCounterMetric.Labels.DISPLAY_PAGE
import com.faire.layout_compiler.LayoutElementCounterMetric.Labels.ON_CLICK_EVENT_NAME
import com.faire.layout_compiler.LayoutElementRecommenderDataInterface
import com.faire.layout_compiler.NullOnClickEventNameMetric
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.RecommenderDataWithProductTiles
import com.faire.layout_compiler.RecommenderFailureIsolator
import com.faire.layout_compiler.RecommenderStep
import com.faire.layout_compiler.copyWithRecoveryKey
import com.faire.layout_compiler.getRecommenderByContext
import com.faire.layout_compiler.producers.FilteredRecommenderDataProducer.FilteredRecommenderData
import com.faire.layout_compiler.toLayoutElementRecommenderData
import com.faire.layout_compiler.withProducts
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Qualifier
import jakarta.inject.Singleton

@Singleton
class AdjustedRecommenderDataProducer @Inject internal constructor(
    private val impressionsRecorder: ImpressionsRecorder,
) : Producer {

    @Produces
    fun produces(
        @FilteredRecommenderData filteredRecommenderData: List<RecommenderData>,
        context: LayoutCompilerContext,
    ): List<RecommenderData> {
        // TODO(alirezatag): removed updating the priority field here, make sure it's not needed anymore

        val adjustedRecommenderData = getAdjustedRecommenderData(filteredRecommenderData, context)
            .map { ensureProductCandidateIds(it, context) }

        // This should be the finalized list of recommender data
        for (recommenderData in adjustedRecommenderData) {
            LayoutElementCounterMetric.increment(
                DISPLAY_PAGE withValue context.displayPage,
                ON_CLICK_EVENT_NAME withValue recommenderData.onClickEventName,
            )
        }

        // Track null onClickEventName once per distinct (displayPage, recommenderClassName) key so
        // repeated elements from the same recommender don't inflate the count.
        adjustedRecommenderData
            .filter { it.onClickEventName == null }
            .distinctBy { it.recommenderClassName }
            .forEach { recommenderData ->
                NullOnClickEventNameMetric.increment(
                    NullOnClickEventNameMetric.Labels.DISPLAY_PAGE withValue context.displayPage,
                    NullOnClickEventNameMetric.Labels.RECOMMENDER_CLASS_NAME withValue recommenderData.recommenderClassName,
                )
            }

        return adjustedRecommenderData
    }

    private fun getAdjustedRecommenderData(
        recommenderData: List<RecommenderData>,
        context: LayoutCompilerContext,
    ): List<RecommenderData> {
        val finalAdjustedData = recommenderData.mapNotNull { data ->
            val recommender = data.getRecommenderByContext(context)
            // When no recommender is found for this data, keep it unchanged.
            // When a recommender is found, honour its return value: null means remove this item.
            // Isolate per-recommender failures: a single recommender throwing during final
            // adjustment must not fail the whole page. Drop only its data for this request.
            if (recommender == null) {
                data
            } else {
                RecommenderFailureIsolator.runOrNull(
                    data.recommenderClassName,
                    RecommenderStep.FINAL_ADJUSTMENT,
                    recommender,
                ) {
                    recommender.finalAdjustment(context, data, recommenderData)
                }
            }
        }

        if (finalAdjustedData.all { it is LayoutElementRecommenderDataInterface }) {
            return finalAdjustedData.map {
                (it as LayoutElementRecommenderDataInterface).layoutElement.toLayoutElementRecommenderData()
            }
        }

        return finalAdjustedData
    }

    /**
     * Ensures that recoveryKeys have an impression id populated for all product tile recommender data.
     */
    private fun ensureProductCandidateIds(
        recommenderData: RecommenderData,
        context: LayoutCompilerContext,
    ): RecommenderData {
        return when (recommenderData) {
            is RecommenderDataWithProductTiles -> ensureImpressionIds(recommenderData, context)
            else -> recommenderData
        }
    }

    private fun ensureImpressionIds(
        recommenderData: RecommenderDataWithProductTiles,
        context: LayoutCompilerContext,
    ): RecommenderData {
        val adaptedProducts = context.getEffectiveRecoveryKeys(recommenderData).map { product ->
            if (product.impressionId.isNullOrEmpty()) {
                product.copy(impressionId = impressionsRecorder.generateImpressionId())
            } else {
                product
            }
        }
        val result = applyLayoutElementUpdates(recommenderData, adaptedProducts)
        context.setModifiedRecoveryKeys(result, adaptedProducts)

        if (result is LayoutElementRecommenderDataInterface) {
            return result.copyWithRecoveryKey(context)
        }

        return result
    }

    /**
     * For LayoutElement-based recommender data, sync the rpcProducts field with the adapted products.
     * This maintains consistency for any code that reads layoutElement.rpcProducts directly.
     */
    private fun applyLayoutElementUpdates(
        recommenderData: RecommenderData,
        adaptedProducts: List<ProductForEnrichment>,
    ): RecommenderData {
        if (recommenderData !is LayoutElementRecommenderDataInterface) return recommenderData

        return recommenderData.layoutElement.withProducts(adaptedProducts).toLayoutElementRecommenderData()
    }

    @Qualifier
    @Target(AnnotationTarget.VALUE_PARAMETER)
    @Retention(AnnotationRetention.RUNTIME)
    annotation class AdjustedRecommenderData
}
