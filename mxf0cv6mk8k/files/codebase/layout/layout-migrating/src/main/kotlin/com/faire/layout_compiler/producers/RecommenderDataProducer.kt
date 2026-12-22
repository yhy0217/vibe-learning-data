package com.faire.layout_compiler.producers

import com.faire.layout_compiler.IdentifierBasedComponentRecommender
import com.faire.layout_compiler.LayoutCompilerAsyncExecutor
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.RecommenderDataWithPlatform
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.layout_compiler.producers.CalculatedRecommenderDataProducer.CalculatedRecommenderData
import com.faire.layout_compiler.producers.ComponentRecommenderForCalculationProducer.ComponentRecommendersForCalculation
import com.faire.layout_compiler.producers.FetchedRecommenderDataFromDbProducer.FetchedRecommenderData
import com.faire.layout_compiler.toComponentPlatform
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Merges fetched (offline) and calculated (offline) recommender data. Deliberately excludes every
 * `ComponentProducerRecommender` node's output — that's merged in downstream by
 * [FinalUpdatedRecommenderDataProducer] instead, so the per-item update() step below
 * ([UpdatedRecommenderDataProducer]) never blocks on producer-recommenders finishing.
 */
@RunOnRequestThread
@Singleton
class RecommenderDataProducer @Inject internal constructor(
    private val layoutCompilerAsyncExecutor: LayoutCompilerAsyncExecutor,
) : Producer {
    @Produces
    fun produces(
        context: LayoutCompilerContext,
        layoutCalculatorContext: LayoutCalculatorContext,
        fetchedRecommenderData: FetchedRecommenderData,
        @CalculatedRecommenderData calculatedRecommenderData: List<RecommenderData>,
        @ComponentRecommendersForCalculation
        identifierBasedRecommenders: List<IdentifierBasedComponentRecommender<out RecommenderData, out RecommenderData>>,
    ): List<RecommenderData> {
        // TODO(alirezatag): we need to find a better way to do this but we need this
        //  to use the correct layout translator in recommenders for now
        layoutCalculatorContext.setIsRunningCalculator(false)

        val platformFilteredCalculated = calculatedRecommenderData.filter {
            it !is RecommenderDataWithPlatform || it.platform in setOf(null, context.platform?.toComponentPlatform())
        }

        val recommenderData = buildList {
            addAll(fetchedRecommenderData.recommenderData)
            addAll(platformFilteredCalculated)
        }

        layoutCompilerAsyncExecutor.execute {
            // Only offline (calculated) recommender data is persisted to Dynamo.
            if (identifierBasedRecommenders.isNotEmpty()) {
                val layoutCalculator = context.getLayoutCalculator()

                val recommenderDataByRecommender: Map<String, List<RecommenderData>> =
                    calculatedRecommenderData.groupBy { it.recommenderClassName.toString() }

                if (recommenderDataByRecommender.isNotEmpty()) {
                    layoutCalculator.storeComponentDataToDb(
                        identifier = context.identifier!!,
                        componentData = recommenderDataByRecommender,
                    )
                }
            }
        }

        return recommenderData
    }
}
