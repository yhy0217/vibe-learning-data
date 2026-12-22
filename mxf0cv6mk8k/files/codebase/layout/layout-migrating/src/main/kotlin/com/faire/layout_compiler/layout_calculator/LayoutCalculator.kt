package com.faire.layout_compiler.layout_calculator

import com.faire.cluster.lock.GlobalLock
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.RETAILER
import com.faire.common.isValidTokenOf
import com.faire.common.toToken
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.layout_compiler.ComponentRecommender
import com.faire.layout_compiler.ComponentRecommenderDataDynamoProvider
import com.faire.layout_compiler.GlobalComponentRecommender
import com.faire.layout_compiler.IdentifierBasedComponentRecommender
import com.faire.layout_compiler.LayoutElementRefreshTracker
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.RecommenderFailureIsolator
import com.faire.layout_compiler.RecommenderStep
import com.faire.layout_compiler.toComponentDisplayPage
import com.faire.proto.data.LayoutElement
import com.google.inject.assistedinject.Assisted
import com.google.inject.assistedinject.AssistedInject
import jakarta.inject.Inject
import misk.scope.ActionScoped
import java.time.Duration

private val logger = Logger.getLogger(ProductArea.RETAILER_LAYOUT_ELEMENTS)
private const val LAYOUT_GENERATION_LOCK_NAME_PREFIX = "layout_generation_"

/**
 * Generates layout elements for a given display page.
 */
class LayoutCalculator @AssistedInject constructor(
    @Assisted private val displayPage: LayoutElement.DisplayPage,
    @Assisted private val identifierBasedRecommenders: List<IdentifierBasedComponentRecommender<out RecommenderData, out RecommenderData>>,
    @Assisted private val globalRecommenders: List<GlobalComponentRecommender<out RecommenderData, out RecommenderData>>,
) {
    @Inject
    private lateinit var actionScopedLayoutCalculatorContext: ActionScoped<LayoutCalculatorContext>

    @Inject
    private lateinit var dynamoComponentDataProvider: ComponentRecommenderDataDynamoProvider

    @Inject
    private lateinit var globalLock: GlobalLock

    @Inject
    private lateinit var layoutElementRefreshTracker: LayoutElementRefreshTracker

    fun generateLayoutElements(
        identifier: String,
        retailerToken: Token<RETAILER>? = null,
        recommendersToRefresh: List<ComponentRecommender<out RecommenderData, out RecommenderData>>? = null,
        isAsyncGeneration: Boolean = true,
    ) {
        val retailerToken = if (retailerToken != null) {
            retailerToken
        } else if (identifier.isValidTokenOf(TokenType.RETAILER)) {
            identifier.toToken<RETAILER>()
        } else {
            null
        }
        val context = actionScopedLayoutCalculatorContext.get()
            .setRetailerToken(retailerToken)
            .setDisplayPage(displayPage)
            .setAsyncGeneration(isAsyncGeneration)

        val recommenders = if (recommendersToRefresh != null) {
            // Filter recommendersToRefresh to only include valid recommenders for this identifier
            val validRecommenders = if (identifier == ComponentRecommenderDataDynamoProvider.GLOBAL) {
                globalRecommenders.toSet()
            } else {
                identifierBasedRecommenders.toSet()
            }
            recommendersToRefresh.filter { it in validRecommenders }
        } else if (identifier == ComponentRecommenderDataDynamoProvider.GLOBAL) {
            globalRecommenders
        } else {
            identifierBasedRecommenders
        }

        context.runCalculator {
            val calculatedRecommenderData = calculateRecommenderData(
                identifier = identifier,
                recommenders = recommenders,
                context = context,
            )
            val recommenderDataByRecommender = calculatedRecommenderData.groupBy { it.recommenderClassName!! }

            storeComponentDataToDb(
                identifier = identifier,
                componentData = recommenderDataByRecommender,
                partialRefresh = recommendersToRefresh != null,
            )
        }
    }

    fun calculateRecommenderData(
        identifier: String,
        recommenders: List<ComponentRecommender<out RecommenderData, out RecommenderData>>,
        context: LayoutCalculatorContext,
    ): List<RecommenderData> {
        return recommenders.flatMap { recommender ->
            val className = recommender.getRecommenderClassName()
            // Isolate per-recommender failures: a single recommender throwing during generation
            // must not fail generation for every other recommender on the page.
            val generatedData = RecommenderFailureIsolator.runOrNull(
                className,
                RecommenderStep.GENERATE,
                recommender,
            ) {
                recommender.generate(context, identifier)
            }
            (generatedData ?: listOf()).map { it.withRecommenderClassName(className) }
        }
    }

    fun <DATA : RecommenderData> storeComponentDataToDb(
        identifier: String,
        componentData: Map<String, List<DATA>>,
        partialRefresh: Boolean = false,
    ) {
        maybeAcquireLockForLayoutGeneration(
            identifier = identifier,
            displayPage = displayPage,
        ) {
            if (!partialRefresh) {
                dynamoComponentDataProvider.store(
                    identifier = identifier,
                    displayPage = displayPage.toComponentDisplayPage(),
                    dataByRecommender = componentData,
                )
                layoutElementRefreshTracker.storeRefreshDate(identifier, displayPage)
            } else {
                dynamoComponentDataProvider.merge(
                    identifier = identifier,
                    displayPage = displayPage.toComponentDisplayPage(),
                    dataByRecommender = componentData,
                )
            }
        }
    }

    private fun maybeAcquireLockForLayoutGeneration(
        identifier: String,
        displayPage: LayoutElement.DisplayPage,
        layoutRefreshSteps: () -> Unit,
    ) {
        val result = globalLock.tryRunWithLock(
            lockName = "$LAYOUT_GENERATION_LOCK_NAME_PREFIX${identifier}_$displayPage",
            lockDurationMillis = Duration.ofSeconds(30).toMillis(),
        ) {
            layoutRefreshSteps()
        }
        if (!result.lockAcquired) {
            logger.warn("Failed to acquire lock for layout generation for identifier $identifier in $displayPage")
        }
    }

    /**
     * Factory for creating [LayoutCalculator] instances.
     */
    interface Factory {
        fun create(
            displayPage: LayoutElement.DisplayPage,
            identifierBasedRecommenders: List<IdentifierBasedComponentRecommender<out RecommenderData, out RecommenderData>>,
            globalRecommenders: List<GlobalComponentRecommender<out RecommenderData, out RecommenderData>>,
        ): LayoutCalculator
    }
}
