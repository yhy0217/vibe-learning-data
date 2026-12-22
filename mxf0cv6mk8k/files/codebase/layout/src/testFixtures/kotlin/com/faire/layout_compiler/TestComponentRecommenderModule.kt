package com.faire.layout_compiler

import com.faire.layout.GenericServerDrivenLayoutConverter
import com.faire.layout.LayoutElementOrSduiComponent
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.proto.data.Component
import com.faire.proto.data.LayoutElement
import jakarta.inject.Inject

/**
 * Test module for layout project tests using MiskTest with TestLayoutAppModule.
 * Provides test recommenders merged with production recommenders from LayoutCompilerModule.
 *
 * Mirrors the pattern used by backend-layout's TestComponentRecommenderModule.
 */
object TestComponentRecommenderModule : LayoutRecommendersTestModule() {
    override fun configure() {
        bindRecommenderDataByName(
            "TestRecommender",
            "testRecommender",
            "TestRecommender1",
            "TestRecommender2",
            "TestBestsellersRecommender",
            "FakeRecommender",
            "YourFavoriteCategoriesForTestRecommender",
            "CategoryPageR2BPromotionLayoutGlobalRecommenderFake",
            "TestGlobalRecommender",
        )
    }
}

/**
 * Generic test recommender that can deserialize any LayoutElement-based data.
 * The TypeAdapter will convert to the appropriate specialized type based on layoutElement content.
 */
internal class GenericTestRecommender @Inject constructor(
    private val genericServerDrivenLayoutConverter: GenericServerDrivenLayoutConverter,
    private val enricher: LayoutElementEnricher,
) : LayoutElementRecommender() {
    override fun recommend(context: LayoutCalculatorContext, identifier: String?): List<LayoutElement> {
        return listOf()
    }

    override fun convert(
        context: LayoutCompilerContext,
        data: LayoutElementRecommenderDataInterface,
        batch: TileBatch,
    ): List<Component> {
        // Enrich the layout element with tile data
        val shouldEnrich = !batch.isEmpty() && data.layoutElement.tokens.isNotEmpty()
        val enrichedData = if (shouldEnrich) {
            enricher.enrich(context, data, batch)
        } else {
            data
        }

        val layoutElement = enrichedData.layoutElement

        // If caller expects LayoutElements, wrap with loggingData but skip SDUI conversion
        if (context.convertToLegacyLayoutElementComponents) {
            return listOf(
                genericServerDrivenLayoutConverter.createLayoutElementConversionInput(
                    layoutElement,
                    context.requestId,
                ).toLegacyComponent(),
            )
        }

        return genericServerDrivenLayoutConverter.convertToSduiComponents(
            layoutElementOrSduiComponents = listOf(LayoutElementOrSduiComponent(layoutElement = layoutElement)),
            requestId = context.requestId,
            retailerToken = context.retailerToken,
            navigationTree = context.navigationTree,
        )
    }
}

fun createTestRecommender(
    genericServerDrivenLayoutConverter: GenericServerDrivenLayoutConverter,
    enricher: LayoutElementEnricher,
): LayoutElementRecommender {
    return GenericTestRecommender(
        genericServerDrivenLayoutConverter = genericServerDrivenLayoutConverter,
        enricher = enricher,
    )
}
