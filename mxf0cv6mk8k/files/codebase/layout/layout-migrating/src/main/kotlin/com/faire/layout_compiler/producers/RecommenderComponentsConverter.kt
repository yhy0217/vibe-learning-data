package com.faire.layout_compiler.producers

import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.events.toBadgesForProductImpressions
import com.faire.layout.GenericServerDrivenLayoutConverter
import com.faire.layout.LayoutElementOrSduiComponent
import com.faire.layout.ProductForEnrichment
import com.faire.layout.product_tiles.presentation.toProto
import com.faire.layout_compiler.ComponentRecommender
import com.faire.layout_compiler.EnrichedProductTile
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.LayoutElementEnricher
import com.faire.layout_compiler.LayoutElementRecommenderDataInterface
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.RecommenderDataWithProducts
import com.faire.layout_compiler.RecommenderFailureIsolator
import com.faire.layout_compiler.RecommenderStep
import com.faire.layout_compiler.TileBatch
import com.faire.layout_compiler.events.ProductImpressionBadges
import com.faire.proto.data.Component
import jakarta.inject.Inject
import jakarta.inject.Singleton
import kotlin.reflect.KClass

private val logger = Logger.getLogger(ProductArea.RETAILER_LAYOUT_ELEMENTS)

@Singleton
class RecommenderComponentsConverter @Inject internal constructor(
    private val genericServerDrivenLayoutConverter: GenericServerDrivenLayoutConverter,
    private val enricher: LayoutElementEnricher,
) {
    fun convert(
        context: LayoutCompilerContext,
        batchByRecommenderData: List<Pair<RecommenderData, TileBatch>>,
    ): RecommenderComponents {
        val componentsByRecommenderClass = mutableMapOf<KClass<out ComponentRecommender<*, *>>, MutableList<Component>>()

        val productImpressionBadgesByImpressionId = batchByRecommenderData
            .flatMap { (_, batch) -> batch.enrichedProductTilesByImpressionId.entries }
            .associate { (impressionId, tile) -> impressionId to tile.toProductImpressionBadges() }

        val products = batchByRecommenderData.flatMap { (data, _) ->
            (data as? RecommenderDataWithProducts)?.effectiveProducts(context).orEmpty()
        }

        // Convert each recommender data to components.
        val allComponents = batchByRecommenderData
            .flatMap { (data, batch) ->
                val recommenderClassName = data.recommenderClassName
                val recommender = context.recommenderByClassName[recommenderClassName]

                // If we have a valid recommender, use it
                if (recommender != null) {
                    val components = RecommenderFailureIsolator.runOrNull(
                        recommenderClassName,
                        RecommenderStep.CONVERT,
                        recommender,
                    ) {
                        @Suppress("UNCHECKED_CAST")
                        (recommender as ComponentRecommender<RecommenderData, RecommenderData>)
                            .convert(context, data, batch)
                    } ?: listOf()

                    componentsByRecommenderClass.getOrPut(recommender::class) { mutableListOf() }.addAll(components)

                    return@flatMap components
                }

                // Fallback for LayoutElementRecommenderDataInterface without a resolved recommender
                if (data is LayoutElementRecommenderDataInterface) {
                    return@flatMap convertLayoutElementFallback(context, data, batch)
                }

                // No recommender and not a LayoutElement - log and skip
                logger.error("Skipping $data, Recommender not found in recommenderByClassName map: $recommenderClassName.")

                listOf()
            }

        return RecommenderComponents(
            orderedComponents = allComponents,
            componentsByRecommenderClass = componentsByRecommenderClass,
            productImpressionBadgesByImpressionId = productImpressionBadgesByImpressionId,
            postSlottingCandidateSetIdByImpressionId = products.associateByImpressionId { it.postSlottingCandidateSetId },
            cachedRequestIdByImpressionId = products.associateByImpressionId { it.cachedRequestId },
        )
    }

    /**
     * Fallback conversion for LayoutElementRecommenderDataInterface when no recommender is resolved.
     * This handles cases like HOME_FEED M1.1 where LayoutElements are synthesized without a real recommender.
     */
    private fun convertLayoutElementFallback(
        context: LayoutCompilerContext,
        data: LayoutElementRecommenderDataInterface,
        batch: TileBatch,
    ): List<Component> {
        val shouldEnrich = !batch.isEmpty() && data.layoutElement.tokens.isNotEmpty()

        val enrichedData = if (shouldEnrich) {
            enricher.enrich(context, data, batch)
        } else {
            data
        }

        if (context.convertToLegacyLayoutElementComponents) {
            return listOf(
                genericServerDrivenLayoutConverter.createLayoutElementConversionInput(
                    enrichedData.layoutElement,
                    context.requestId,
                ).toLegacyComponent(),
            )
        }

        // Convert to SDUI components using the generic converter
        val layoutElement = enrichedData.layoutElement
        return genericServerDrivenLayoutConverter.convertToSduiComponents(
            layoutElementOrSduiComponents = listOf(LayoutElementOrSduiComponent(layoutElement = layoutElement)),
            requestId = context.requestId,
            retailerToken = context.retailerToken,
            navigationTree = context.navigationTree,
        )
    }
}

private fun EnrichedProductTile.toProductImpressionBadges(): ProductImpressionBadges = ProductImpressionBadges(
    badges = productTile.badgeList?.badges.orEmpty().map { it.toProto() },
    brandBadges = brand.toBadgesForProductImpressions(),
)

private fun List<ProductForEnrichment>.associateByImpressionId(
    valueSelector: (ProductForEnrichment) -> String?,
): Map<String, String> = mapNotNull { product ->
    val impressionId = product.impressionId ?: return@mapNotNull null
    valueSelector(product)?.let { impressionId to it }
}.toMap()
